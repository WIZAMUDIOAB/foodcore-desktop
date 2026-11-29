package com.foodcore.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Generador autónomo en Java puro de certificados X.509 v3 autofirmados con SAN (DNS + IP LAN)
 * y almacenamiento PKCS12 ({@code keystore.jks} + {@code foodcore.cer}) sin depender de {@code keytool.exe}.
 */
public final class SelfSignedCertGenerator {

    private static final Logger LOGGER = Logger.getLogger(SelfSignedCertGenerator.class.getName());
    private static final String KEY_ALIAS = "foodcore";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final DateTimeFormatter UTC_TIME_FMT =
            DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter GEN_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'").withZone(ZoneOffset.UTC);

    private static final byte[] OID_SHA256_WITH_RSA = oidBytes(1, 2, 840, 113549, 1, 1, 11);
    private static final byte[] OID_COMMON_NAME = oidBytes(2, 5, 4, 3);
    private static final byte[] OID_COUNTRY = oidBytes(2, 5, 4, 6);
    private static final byte[] OID_LOCALITY = oidBytes(2, 5, 4, 7);
    private static final byte[] OID_ORG = oidBytes(2, 5, 4, 10);
    private static final byte[] OID_ORG_UNIT = oidBytes(2, 5, 4, 11);
    private static final byte[] OID_KEY_USAGE = oidBytes(2, 5, 29, 15);
    private static final byte[] OID_SUBJECT_ALT_NAME = oidBytes(2, 5, 29, 17);
    private static final byte[] OID_BASIC_CONSTRAINTS = oidBytes(2, 5, 29, 19);
    private static final byte[] OID_EXT_KEY_USAGE = oidBytes(2, 5, 29, 37);
    private static final byte[] OID_SERVER_AUTH = oidBytes(1, 3, 6, 1, 5, 5, 7, 3, 1);

    private SelfSignedCertGenerator() {
    }

    /**
     * Genera un par RSA-2048, un certificado X.509 v3 autofirmado con SAN para {@code localhost},
     * {@code hostName}, {@code 127.0.0.1} y {@code lanIp} (si aplica), y persiste
     * {@code keystore.jks} (PKCS12) y {@code foodcore.cer} (DER).
     */
    public static X509Certificate generatePkcs12AndCert(
            Path keystorePath,
            Path certPath,
            char[] passwordChars,
            String hostName,
            String lanIp,
            int validityDays) throws IOException, GeneralSecurityException {
        if (keystorePath == null || certPath == null) {
            throw new IllegalArgumentException("Rutas de keystore y certificado obligatorias.");
        }
        if (passwordChars == null || passwordChars.length < 8) {
            throw new IllegalArgumentException("Contraseña de keystore inválida.");
        }

        String safeHost = sanitizarHostName(hostName);
        int days = Math.max(1, Math.min(3650, validityDays));

        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(2048, SECURE_RANDOM);
        KeyPair keyPair = keyGen.generateKeyPair();

        byte[] tbs = buildTbsCertificate(keyPair, safeHost, lanIp, days);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keyPair.getPrivate(), SECURE_RANDOM);
        signer.update(tbs);
        byte[] sig = signer.sign();

        byte[] algId = derSequence(concat(derTag(0x06, OID_SHA256_WITH_RSA), new byte[]{0x05, 0x00}));
        byte[] certDer = derSequence(concat(tbs, algId, derBitString(0, sig)));

        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(certDer));
        cert.verify(keyPair.getPublic());

        Path ksParent = keystorePath.getParent();
        if (ksParent != null) {
            Files.createDirectories(ksParent);
        }
        Path certParent = certPath.getParent();
        if (certParent != null) {
            Files.createDirectories(certParent);
        }

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry(KEY_ALIAS, keyPair.getPrivate(), passwordChars, new Certificate[]{cert});
        try (OutputStream out = Files.newOutputStream(keystorePath)) {
            ks.store(out, passwordChars);
        }
        FoodCorePaths.restrictOwnerOnlyPermissions(keystorePath);

        Files.write(certPath, cert.getEncoded());
        return cert;
    }

    private static byte[] buildTbsCertificate(KeyPair keyPair, String hostName, String lanIp, int days)
            throws IOException {
        Instant now = Instant.now();
        Instant notBefore = now.minusSeconds(86_400L);
        Instant notAfter = now.plusSeconds(days * 86_400L);

        byte[] serialBytes = new byte[15];
        SECURE_RANDOM.nextBytes(serialBytes);
        BigInteger serial = new BigInteger(1, serialBytes).add(BigInteger.ONE);

        byte[] version = derTag(0xA0, derInteger(BigInteger.valueOf(2)));
        byte[] serialDer = derInteger(serial);
        byte[] sigAlg = derSequence(concat(derTag(0x06, OID_SHA256_WITH_RSA), new byte[]{0x05, 0x00}));
        byte[] name = buildDistinguishedName(hostName);
        byte[] validity = derSequence(concat(encodeAsn1Time(notBefore), encodeAsn1Time(notAfter)));
        byte[] spki = keyPair.getPublic().getEncoded();
        byte[] extensions = derTag(0xA3, buildExtensions(hostName, lanIp));

        return derSequence(concat(version, serialDer, sigAlg, name, validity, name, spki, extensions));
    }

    private static byte[] buildDistinguishedName(String commonName) throws IOException {
        List<byte[]> rdns = List.of(
                buildRdn(OID_COUNTRY, 0x13, "PE"),
                buildRdn(OID_LOCALITY, 0x0C, "Lima"),
                buildRdn(OID_ORG, 0x0C, "Fast Food S.A.C."),
                buildRdn(OID_ORG_UNIT, 0x0C, "POS-LAN"),
                buildRdn(OID_COMMON_NAME, 0x0C, commonName)
        );
        return derSequence(concatAll(rdns));
    }

    private static byte[] buildRdn(byte[] oid, int valueTag, String value) throws IOException {
        byte[] atv = derSequence(concat(derTag(0x06, oid), derTag(valueTag, value.getBytes(StandardCharsets.UTF_8))));
        return derTag(0x31, atv);
    }

    private static byte[] buildExtensions(String hostName, String lanIp) throws IOException {
        List<byte[]> exts = new ArrayList<>();
        exts.add(buildExtension(OID_BASIC_CONSTRAINTS, true, derSequence(new byte[0])));
        exts.add(buildExtension(OID_KEY_USAGE, true, derBitString(5, new byte[]{(byte) 0xA0})));
        exts.add(buildExtension(OID_EXT_KEY_USAGE, false, derSequence(derTag(0x06, OID_SERVER_AUTH))));
        exts.add(buildExtension(OID_SUBJECT_ALT_NAME, false, buildSanSequence(hostName, lanIp)));
        return derSequence(concatAll(exts));
    }

    private static byte[] buildExtension(byte[] oid, boolean critical, byte[] valueDer) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(derTag(0x06, oid));
        if (critical) {
            out.write(new byte[]{0x01, 0x01, (byte) 0xFF});
        }
        out.write(derTag(0x04, valueDer));
        return derSequence(out.toByteArray());
    }

    private static byte[] buildSanSequence(String hostName, String lanIp) throws IOException {
        List<byte[]> entries = new ArrayList<>();
        Set<String> dnsNames = new LinkedHashSet<>();
        dnsNames.add("localhost");
        if (hostName != null && !hostName.isBlank()) {
            dnsNames.add(hostName);
        }
        for (String dns : dnsNames) {
            entries.add(derTag(0x82, dns.getBytes(StandardCharsets.US_ASCII)));
        }

        Set<String> ips = new LinkedHashSet<>();
        ips.add("127.0.0.1");
        if (lanIp != null && !lanIp.isBlank() && !"127.0.0.1".equals(lanIp.trim())) {
            ips.add(lanIp.trim());
        }
        for (String ip : ips) {
            try {
                byte[] addrBytes = InetAddress.getByName(ip).getAddress();
                if (addrBytes.length == 4) {
                    entries.add(derTag(0x87, addrBytes));
                }
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "IP inválida omitida al construir SAN", ex);
            }
        }
        return derSequence(concatAll(entries));
    }

    private static byte[] encodeAsn1Time(Instant instant) {
        ZonedDateTime zdt = instant.atZone(ZoneOffset.UTC);
        if (zdt.getYear() >= 2050 || zdt.getYear() < 1950) {
            return derTag(0x18, GEN_TIME_FMT.format(zdt).getBytes(StandardCharsets.US_ASCII));
        }
        return derTag(0x17, UTC_TIME_FMT.format(zdt).getBytes(StandardCharsets.US_ASCII));
    }

    private static String sanitizarHostName(String hostName) {
        if (hostName == null || hostName.isBlank()) {
            return "foodcore-server";
        }
        String cleaned = hostName.trim().replaceAll("[^A-Za-z0-9.-]", "");
        return cleaned.isEmpty() ? "foodcore-server" : cleaned;
    }

    private static byte[] derInteger(BigInteger value) {
        return derTag(0x02, value.toByteArray());
    }

    private static byte[] derBitString(int unusedBits, byte[] content) {
        byte[] payload = new byte[content.length + 1];
        payload[0] = (byte) unusedBits;
        System.arraycopy(content, 0, payload, 1, content.length);
        return derTag(0x03, payload);
    }

    private static byte[] derSequence(byte[] content) {
        return derTag(0x30, content);
    }

    private static byte[] derTag(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(content.length + 6);
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else if (len < 65536) {
            out.write(0x82);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(0x83);
            out.write((len >> 16) & 0xFF);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static byte[] oidBytes(int... arcs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int val = arcs[i];
            if (val < 128) {
                out.write(val);
            } else {
                byte[] buf = new byte[5];
                int idx = buf.length;
                buf[--idx] = (byte) (val & 0x7F);
                while ((val >>>= 7) > 0) {
                    buf[--idx] = (byte) ((val & 0x7F) | 0x80);
                }
                out.write(buf, idx, buf.length - idx);
            }
        }
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p);
        }
        return out.toByteArray();
    }

    private static byte[] concatAll(List<byte[]> parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p);
        }
        return out.toByteArray();
    }
}
