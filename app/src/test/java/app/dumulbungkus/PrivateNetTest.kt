package app.dumulbungkus

import app.dumulbungkus.core.PrivateNet
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.102: [PrivateNet.isPrivateHost] untuk penjaga pengukur otomatis. */
class PrivateNetTest {
    @Test fun localAddressesAreBlocked() {
        for (h in listOf("localhost", "127.0.0.1", "10.0.0.1", "192.168.1.5", "172.16.0.1", "172.31.255.1", "169.254.169.254", "0.0.0.0",
            "::1", "[::1]", "fd00::1", "fe80::1", "::ffff:192.168.0.1", "224.0.0.1")) {
            assertTrue(h, PrivateNet.isPrivateHost(h))
        }
    }

    @Test fun localNamesAreBlocked() {
        for (h in listOf("router", "nas.local", "printer.lan", "a.b.internal", "x.localhost", "LOCALHOST.", "")) {
            assertTrue(h, PrivateNet.isPrivateHost(h))
        }
    }

    @Test fun ambiguousNumericFormsAreBlocked() {
        for (h in listOf("2130706433", "0x7f.1", "127.1", "0x7f000001", "10.1")) assertTrue(h, PrivateNet.isPrivateHost(h))
    }

    @Test fun publicHostsPass() {
        for (h in listOf("example.com", "cdn.example.co.id", "8.8.8.8", "172.32.0.1", "123.com", "face.com", "2001:4860:4860::8888")) {
            assertFalse(h, PrivateNet.isPrivateHost(h))
        }
    }

    @Test fun vpnAndCarrierRangesAreNotBlocked() {
        assertFalse(PrivateNet.isPrivateHost("100.64.0.1")) // Tailscale/CGNAT
        assertFalse(PrivateNet.isPrivateHost("198.18.0.5")) // DNS palsu sebagian VPN
    }

    @Test fun ipv4LokalDalamIpv6TransisiDiblokir() {
        for (h in listOf("64:ff9b::c0a8:101", "2002:c0a8:101::1", "2002:7f00:1::1")) assertTrue(h, PrivateNet.isPrivateHost(h))
        assertFalse(PrivateNet.isPrivateHost("64:ff9b::808:808"))
    }
}
