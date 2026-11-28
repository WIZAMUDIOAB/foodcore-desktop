package com.foodcore.net;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detector inteligente de interfaces de red LAN IPv4 privadas (RFC 1918),
 * filtrando adaptadores loopback, inactivos, virtuales, Docker, WSL y VPNs.
 */
public final class LanNetworkDetector {

    private static final Logger LOGGER = Logger.getLogger(LanNetworkDetector.class.getName());

    private static final List<String> VIRTUAL_VPN_TOKENS = List.of(
            "vethernet",
            "hyper-v",
            "wsl",
            "radmin",
            "zerotier",
            "hamachi",
            "tailscale",
            "tap",
            "tun",
            "vpn",
            "wireguard",
            "virtualbox",
            "vbox",
            "vmware",
            "docker",
            "br-",
            "veth",
            "loopback",
            "teredo",
            "isatap",
            "bluetooth",
            "npcap",
            "km-test"
    );

    private static final List<String> PHYSICAL_PREFERENCE_TOKENS = List.of(
            "wi-fi",
            "wifi",
            "wlan",
            "wireless",
            "ethernet",
            "eth",
            "en0",
            "enp",
            "realtek",
            "intel"
    );

    /**
     * Candidato de interfaz de red IPv4 evaluado por el detector LAN.
     */
    public record NetworkCandidate(
            String interfaceName,
            String displayName,
            String ipAddress,
            boolean up,
            boolean loopback,
            boolean virtual,
            boolean pointToPoint) {

        /**
         * Etiqueta legible para mostrar la interfaz en selectores de UI.
         */
        public String etiquetaUi() {
            String desc = displayName != null && !displayName.isBlank() ? displayName : interfaceName;
            if (desc == null || desc.isBlank()) {
                return ipAddress;
            }
            return ipAddress + " (" + desc + ")";
        }
    }

    private LanNetworkDetector() {
    }

    /**
     * Detecta y ordena los adaptadores LAN IPv4 físicos activos en redes privadas RFC 1918.
     */
    public static List<NetworkCandidate> detectarCandidatosLan() {
        List<NetworkCandidate> raw = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return List.of();
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                boolean up = iface.isUp();
                boolean loopback = iface.isLoopback();
                boolean virtual = iface.isVirtual();
                boolean p2p = iface.isPointToPoint();
                String name = iface.getName();
                String display = iface.getDisplayName();

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        raw.add(new NetworkCandidate(
                                name,
                                display,
                                addr.getHostAddress(),
                                up,
                                loopback,
                                virtual,
                                p2p
                        ));
                    }
                }
            }
        } catch (SocketException ex) {
            LOGGER.log(Level.FINE, "No se pudieron enumerar interfaces de red LAN", ex);
        }
        return filtrarYOrdenarCandidatos(raw);
    }

    /**
     * Filtra interfaces virtuales/VPN/no-RFC1918 y prioriza la IP física más adecuada para LAN.
     */
    public static List<NetworkCandidate> filtrarYOrdenarCandidatos(List<NetworkCandidate> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<NetworkCandidate> validos = new ArrayList<>();
        for (NetworkCandidate cand : raw) {
            if (cand == null || !cand.up() || cand.loopback() || cand.virtual() || cand.pointToPoint()) {
                continue;
            }
            if (esInterfazVirtualOVpn(cand.interfaceName(), cand.displayName())) {
                continue;
            }
            if (!esRfc1918(cand.ipAddress())) {
                continue;
            }
            validos.add(cand);
        }

        validos.sort(Comparator
                .comparingInt((NetworkCandidate c) -> rfc1918Prioridad(c.ipAddress()))
                .thenComparingInt(c -> prioridadAdaptadorFisico(c.interfaceName(), c.displayName()))
                .thenComparing(NetworkCandidate::ipAddress));

        Map<String, NetworkCandidate> unicos = new LinkedHashMap<>();
        for (NetworkCandidate cand : validos) {
            unicos.putIfAbsent(cand.ipAddress(), cand);
        }
        return List.copyOf(unicos.values());
    }

    /**
     * Retorna la IPv4 LAN principal detectada o {@code 127.0.0.1} si no hay red privada activa.
     */
    public static String detectarIpLanPrincipal() {
        List<NetworkCandidate> candidatos = detectarCandidatosLan();
        if (!candidatos.isEmpty()) {
            return candidatos.get(0).ipAddress();
        }
        return "127.0.0.1";
    }

    /**
     * Verifica si una IPv4 pertenece estrictamente a los rangos privados RFC 1918:
     * {@code 10.0.0.0/8}, {@code 172.16.0.0/12} o {@code 192.168.0.0/16}.
     */
    public static boolean esRfc1918(String ipv4) {
        if (ipv4 == null || ipv4.isBlank()) {
            return false;
        }
        String[] octetos = ipv4.trim().split("\\.");
        if (octetos.length != 4) {
            return false;
        }
        try {
            int o0 = Integer.parseInt(octetos[0]);
            int o1 = Integer.parseInt(octetos[1]);
            int o2 = Integer.parseInt(octetos[2]);
            int o3 = Integer.parseInt(octetos[3]);
            if (o0 < 0 || o0 > 255 || o1 < 0 || o1 > 255 || o2 < 0 || o2 > 255 || o3 < 0 || o3 > 255) {
                return false;
            }
            if (o0 == 192 && o1 == 168) {
                return true;
            }
            if (o0 == 10) {
                return true;
            }
            return o0 == 172 && o1 >= 16 && o1 <= 31;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * Identifica interfaces virtuales, túneles o adaptadores VPN por nombre o descripción.
     */
    public static boolean esInterfazVirtualOVpn(String name, String displayName) {
        String combined = ((name != null ? name : "") + " " + (displayName != null ? displayName : ""))
                .toLowerCase(Locale.ROOT);
        for (String token : VIRTUAL_VPN_TOKENS) {
            if (combined.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static int rfc1918Prioridad(String ipv4) {
        if (ipv4.startsWith("192.168.")) {
            return 1;
        }
        if (ipv4.startsWith("10.")) {
            return 2;
        }
        return 3;
    }

    private static int prioridadAdaptadorFisico(String name, String displayName) {
        String combined = ((name != null ? name : "") + " " + (displayName != null ? displayName : ""))
                .toLowerCase(Locale.ROOT);
        for (String token : PHYSICAL_PREFERENCE_TOKENS) {
            if (combined.contains(token)) {
                return 0;
            }
        }
        return 1;
    }
}
