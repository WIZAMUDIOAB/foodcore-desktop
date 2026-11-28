package com.foodcore.util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.Enumeration;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Gestor de verificación y auto-renovación de {@code keystore.jks} y {@code foodcore.cer}.
 * Regenera automáticamente el certificado si falta, la contraseña no coincide, expiró o cambió la IP LAN activa.
 */
public final class TlsKeystoreManager {

    private static final Logger LOGGER = Logger.getLogger(TlsKeystoreManager.class.getName());
    private static final int SAN_IP_ADDRESS_TYPE = 7;
    private static final int DEFAULT_VALIDITY_DAYS = 825;

    private TlsKeystoreManager() {
    }

    /**
     * Verifica la validez del keystore para la contraseña e IP LAN actual; si falla o cambió la IP,
     * regenera {@code keystore.jks} y {@code foodcore.cer} antes de iniciar Javalin.
     */
    public static KeyStore ensureKeystoreReady(
            Path keystorePath,
            Path certPath,
            char[] passwordChars,
            String activeLanIp) throws IOException, GeneralSecurityException {
        if (keystorePath == null || certPath == null) {
            throw new IllegalArgumentException("Rutas de keystore y certificado obligatorias.");
        }
        if (passwordChars == null || passwordChars.length < 8) {
            throw new IllegalArgumentException("Contraseña de keystore inválida (mínimo 8 caracteres).");
        }

        String motivoRenovacion = evaluarNecesidadRenovacion(keystorePath, certPath, passwordChars, activeLanIp);
        if (motivoRenovacion == null) {
            return KeyStore.getInstance(keystorePath.toFile(), passwordChars);
        }

        LOGGER.info("Auto-renovando certificado TLS (" + motivoRenovacion + ") en " + keystorePath);
        SelfSignedCertGenerator.generatePkcs12AndCert(
                keystorePath,
                certPath,
                passwordChars,
                resolveSafeHostName(),
                activeLanIp,
                DEFAULT_VALIDITY_DAYS
        );
        return KeyStore.getInstance(keystorePath.toFile(), passwordChars);
    }

    static String evaluarNecesidadRenovacion(
            Path keystorePath,
            Path certPath,
            char[] passwordChars,
            String activeLanIp) {
        if (!Files.isRegularFile(keystorePath)) {
            return "keystore inexistente";
        }
        if (!Files.isRegularFile(certPath)) {
            return "certificado público foodcore.cer inexistente";
        }
        try {
            KeyStore ks = KeyStore.getInstance(keystorePath.toFile(), passwordChars);
            X509Certificate cert = extraerPrimerCertificadoX509(ks);
            if (cert == null) {
                return "keystore sin certificado X.509";
            }
            cert.checkValidity();
            if (!certificadoIncluyeIpSan(cert, "127.0.0.1")) {
                return "SAN sin 127.0.0.1";
            }
            if (activeLanIp != null && !activeLanIp.isBlank() && !"127.0.0.1".equals(activeLanIp.trim())
                    && !certificadoIncluyeIpSan(cert, activeLanIp.trim())) {
                return "IP LAN cambiada a " + activeLanIp.trim();
            }
            return null;
        } catch (GeneralSecurityException | IOException ex) {
            return "keystore inválido, expirado o contraseña distinta (" + ex.getMessage() + ")";
        }
    }

    /**
     * Comprueba si el certificado X.509 incluye exactamente la IP indicada en su extensión SAN.
     */
    public static boolean certificadoIncluyeIpSan(X509Certificate cert, String ip) {
        if (cert == null || ip == null || ip.isBlank()) {
            return false;
        }
        String target = ip.trim();
        try {
            Collection<List<?>> sans = cert.getSubjectAlternativeNames();
            if (sans == null) {
                return false;
            }
            for (List<?> entry : sans) {
                if (entry != null && entry.size() >= 2
                        && entry.get(0) instanceof Integer type
                        && type == SAN_IP_ADDRESS_TYPE
                        && target.equals(String.valueOf(entry.get(1)))) {
                    return true;
                }
            }
        } catch (CertificateParsingException ex) {
            LOGGER.log(Level.FINE, "No se pudieron leer SANs del certificado", ex);
        }
        return false;
    }

    private static X509Certificate extraerPrimerCertificadoX509(KeyStore ks) throws GeneralSecurityException {
        Enumeration<String> aliases = ks.aliases();
        while (aliases.hasMoreElements()) {
            String alias = aliases.nextElement();
            if (ks.isKeyEntry(alias)) {
                Certificate cert = ks.getCertificate(alias);
                if (cert instanceof X509Certificate x509) {
                    return x509;
                }
            }
        }
        return null;
    }

    private static String resolveSafeHostName() {
        try {
            String host = InetAddress.getLocalHost().getHostName();
            if (host != null && !host.isBlank()) {
                return host.trim();
            }
        } catch (UnknownHostException ex) {
            LOGGER.log(Level.FINE, "No se pudo resolver hostname local; usando foodcore-server", ex);
        }
        return "foodcore-server";
    }
}
