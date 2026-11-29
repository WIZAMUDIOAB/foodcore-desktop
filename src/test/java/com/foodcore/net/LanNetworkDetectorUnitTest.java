package com.foodcore.net;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanNetworkDetectorUnitTest {

    @Test
    @DisplayName("Filtra interfaces virtuales, VPNs, loopback, inactivas y rangos fuera de RFC 1918")
    void filtraInterfacesVirtualesYVpnYPriorizaLanFisica() {
        List<LanNetworkDetector.NetworkCandidate> raw = List.of(
                new LanNetworkDetector.NetworkCandidate("lo", "Software Loopback", "127.0.0.1", true, true, false, false),
                new LanNetworkDetector.NetworkCandidate("eth0", "Realtek PCIe GbE", "192.168.1.40", false, false, false, false),
                new LanNetworkDetector.NetworkCandidate("veth0", "vEthernet (WSL)", "172.24.160.1", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("radmin0", "Radmin VPN", "26.142.10.5", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("zt0", "ZeroTier One", "10.147.20.11", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("ham0", "LogMeIn Hamachi", "25.44.12.9", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("ts0", "Tailscale Tunnel", "100.64.5.2", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("tap0", "TAP-Windows Adapter V9", "10.8.0.6", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("apipa", "Unplugged Link", "169.254.12.3", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("pub", "WAN Direct", "8.8.8.8", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("virt", "Virtual Adapter", "192.168.56.1", true, false, true, false),
                new LanNetworkDetector.NetworkCandidate("ppp0", "PPP Link", "10.10.10.1", true, false, false, true),
                new LanNetworkDetector.NetworkCandidate("eth1", "Corporate LAN", "10.20.30.40", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("wlan0", "Intel(R) Wi-Fi 6 AX201", "192.168.18.25", true, false, false, false),
                new LanNetworkDetector.NetworkCandidate("eth2", "Secondary Office", "172.16.5.12", true, false, false, false)
        );

        List<LanNetworkDetector.NetworkCandidate> filtrados = LanNetworkDetector.filtrarYOrdenarCandidatos(raw);

        assertEquals(3, filtrados.size());
        assertEquals("192.168.18.25", filtrados.get(0).ipAddress());
        assertEquals("192.168.18.25 (Intel(R) Wi-Fi 6 AX201)", filtrados.get(0).etiquetaUi());
        assertEquals("10.20.30.40", filtrados.get(1).ipAddress());
        assertEquals("172.16.5.12", filtrados.get(2).ipAddress());
    }

    @Test
    @DisplayName("Valida rangos RFC 1918 y detección de adaptadores virtuales")
    void validaRangosRfc1918() {
        assertTrue(LanNetworkDetector.esRfc1918("192.168.0.1"));
        assertTrue(LanNetworkDetector.esRfc1918("10.0.0.5"));
        assertTrue(LanNetworkDetector.esRfc1918("172.16.0.1"));
        assertTrue(LanNetworkDetector.esRfc1918("172.31.255.254"));

        assertFalse(LanNetworkDetector.esRfc1918("172.15.255.254"));
        assertFalse(LanNetworkDetector.esRfc1918("172.32.0.1"));
        assertFalse(LanNetworkDetector.esRfc1918("26.10.10.1"));
        assertFalse(LanNetworkDetector.esRfc1918("127.0.0.1"));
        assertFalse(LanNetworkDetector.esRfc1918("not-an-ip"));
        assertFalse(LanNetworkDetector.esRfc1918(null));

        assertTrue(LanNetworkDetector.esInterfazVirtualOVpn("vEthernet", "Hyper-V Virtual Ethernet"));
        assertFalse(LanNetworkDetector.esInterfazVirtualOVpn("wlan0", "Intel Wi-Fi 6"));
    }
}
