package com.foodcore.security;

import com.foodcore.dao.TerminalDAO;
import com.foodcore.exception.TerminalNoAutorizadaException;
import com.foodcore.model.dto.TerminalCredencialDTO;
import com.foodcore.util.ConexionBD;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Servicio de autenticación mutua de terminales LAN (KDS/POS) mediante handshake
 * {@code HELLO / WELCOME / RENEW} contra {@code terminal.secreto_hash} (BCrypt costo 12)
 * según SPEC-FOODCORE-v1.0 (§10.4, §11; REMEDIATION R-14, R-02.7).
 */
public class TerminalAuthService {

    public static final String ACCION_AUTH_TERMINAL = "AUTH_TERMINAL";
    public static final long TTL_SEGUNDOS = 8L * 3600L; // 8 horas
    public static final int MAX_FRAME_BYTES = 1048576; // 1 MB
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final EncriptadorPassword encriptador;
    private final Supplier<LocalDateTime> reloj;
    private final TerminalDAO terminalDAO;
    private volatile TerminalDAO terminalDaoFallback;
    private final Map<String, SesionTerminal> sesionesActivas = new ConcurrentHashMap<>();

    public TerminalAuthService() {
        this(new EncriptadorPassword(), () -> LocalDateTime.now(ZONA_LIMA), null);
    }

    public TerminalAuthService(EncriptadorPassword encriptador) {
        this(encriptador, () -> LocalDateTime.now(ZONA_LIMA), null);
    }

    public TerminalAuthService(EncriptadorPassword encriptador, Supplier<LocalDateTime> reloj) {
        this(encriptador, reloj, null);
    }

    public TerminalAuthService(EncriptadorPassword encriptador, Supplier<LocalDateTime> reloj, TerminalDAO terminalDAO) {
        this.encriptador = encriptador != null ? encriptador : new EncriptadorPassword();
        this.reloj = reloj != null ? reloj : () -> LocalDateTime.now(ZONA_LIMA);
        this.terminalDAO = terminalDAO;
    }

    private TerminalDAO obtenerTerminalDAO() {
        if (terminalDAO != null) {
            return terminalDAO;
        }
        TerminalDAO cached = terminalDaoFallback;
        if (cached == null) {
            cached = ServiceLoader.load(TerminalDAO.class)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No se encontró proveedor SPI para TerminalDAO"));
            terminalDaoFallback = cached;
        }
        return cached;
    }

    /**
     * Representa una sesión efímera en memoria de una terminal autenticada.
     * {@code sessionSecret} nunca se persiste en base de datos (§10.4, R-14).
     */
    public static final class SesionTerminal {
        private final String codigoTerminal;
        private final String sessionToken;
        private final String sessionSecret;
        private final long ttlSegundos;
        private final LocalDateTime expiraEn;

        public SesionTerminal(String codigoTerminal, String sessionToken, String sessionSecret, long ttlSegundos, LocalDateTime expiraEn) {
            this.codigoTerminal = codigoTerminal;
            this.sessionToken = sessionToken;
            this.sessionSecret = sessionSecret;
            this.ttlSegundos = ttlSegundos;
            this.expiraEn = expiraEn;
        }

        public String getCodigoTerminal() {
            return codigoTerminal;
        }

        public String getSessionToken() {
            return sessionToken;
        }

        public String getSessionSecret() {
            return sessionSecret;
        }

        public long getTtlSegundos() {
            return ttlSegundos;
        }

        public LocalDateTime getExpiraEn() {
            return expiraEn;
        }

        public boolean haExpirado(LocalDateTime ahora) {
            return !ahora.isBefore(expiraEn);
        }
    }

    public SesionTerminal autenticar(String codigoTerminal, String secretoEnClaro)
            throws SQLException, TerminalNoAutorizadaException {
        try (Connection conn = ConexionBD.getConnection()) {
            return autenticar(conn, codigoTerminal, secretoEnClaro);
        }
    }

    public SesionTerminal autenticar(Connection conn, String codigoTerminal, String secretoEnClaro)
            throws SQLException, TerminalNoAutorizadaException {
        if (codigoTerminal == null || codigoTerminal.isBlank() || secretoEnClaro == null || secretoEnClaro.isBlank()) {
            throw new TerminalNoAutorizadaException("Credenciales de terminal vacías.");
        }

        TerminalDAO dao = obtenerTerminalDAO();
        String codigoLimpio = codigoTerminal.trim();
        TerminalCredencialDTO credencial = dao.buscarCredencialPorCodigo(conn, codigoLimpio)
                .orElseThrow(() -> new TerminalNoAutorizadaException(codigoTerminal));
        if (!credencial.activo() || !encriptador.verificar(secretoEnClaro, credencial.secretoHash())) {
            throw new TerminalNoAutorizadaException(codigoTerminal);
        }
        dao.actualizarUltimoHeartbeat(conn, codigoLimpio);

        String sessionToken = UUID.randomUUID().toString();
        String sessionSecret = generarSessionSecret32Bytes();
        LocalDateTime ahora = reloj.get();
        purgarExpiradas(ahora);
        LocalDateTime expiraEn = ahora.plusSeconds(TTL_SEGUNDOS);

        SesionTerminal sesion = new SesionTerminal(codigoTerminal.trim(), sessionToken, sessionSecret, TTL_SEGUNDOS, expiraEn);
        sesionesActivas.put(sessionToken, sesion);
        return sesion;
    }

    public SesionTerminal renovar(String sessionToken) throws TerminalNoAutorizadaException {
        if (sessionToken == null || sessionToken.isBlank()) {
            throw new TerminalNoAutorizadaException("Token de sesión inválido.");
        }
        LocalDateTime ahora = reloj.get();
        SesionTerminal actual = sesionesActivas.get(sessionToken);
        if (actual == null || actual.haExpirado(ahora)) {
            sesionesActivas.remove(sessionToken);
            throw new TerminalNoAutorizadaException("Sesión de terminal inexistente o expirada.");
        }
        String nuevoSecret = generarSessionSecret32Bytes();
        LocalDateTime nuevaExpiracion = ahora.plusSeconds(TTL_SEGUNDOS);
        SesionTerminal renovada = new SesionTerminal(
            actual.getCodigoTerminal(),
            sessionToken,
            nuevoSecret,
            TTL_SEGUNDOS,
            nuevaExpiracion
        );
        sesionesActivas.put(sessionToken, renovada);
        return renovada;
    }

    public SesionTerminal obtenerSesion(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            return null;
        }
        SesionTerminal sesion = sesionesActivas.get(sessionToken);
        if (sesion == null) {
            return null;
        }
        if (sesion.haExpirado(reloj.get())) {
            sesionesActivas.remove(sessionToken, sesion);
            return null;
        }
        return sesion;
    }

    private void purgarExpiradas(LocalDateTime ahora) {
        sesionesActivas.entrySet().removeIf(entry -> entry.getValue().haExpirado(ahora));
    }

    public void limpiarSesiones() {
        sesionesActivas.clear();
    }

    private static String generarSessionSecret32Bytes() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
