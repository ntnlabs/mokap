package sk.ntnlabs.kyberia.data

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicAddressTest {

    private fun public(ip: String) = PublicAddress.isPublic(InetAddress.getByName(ip))

    @Test
    fun localNetworksAreNotPublic() {
        listOf(
            "192.168.1.1", "10.0.0.1", "172.16.0.1", "172.31.255.255", "127.0.0.1", "169.254.1.1",
            "100.64.0.1", "100.127.255.255", "0.0.0.0", "255.255.255.255", "224.0.0.1",
            "0.1.2.3", "192.0.0.8", "198.18.0.1", "240.0.0.1", "239.255.255.250",
            "::1", "::", "fe80::1", "fd00::1", "fc00::1", "ff02::1", "::ffff:192.168.1.1", "::ffff:127.0.0.1",
            "::ffff:0:0", "::ffff:100.64.0.1",
        ).forEach { assertFalse(it, public(it)) }
    }

    @Test
    fun internetIsPublic() {
        listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "1.1.1.1", "2001:4860:4860::8888", "::ffff:8.8.8.8")
            .forEach { assertTrue(it, public(it)) }
    }

    @Test
    fun literalHostsAreRecognized() {
        assertTrue(PublicAddress.isIpLiteral("192.168.1.10"))
        assertTrue(PublicAddress.isIpLiteral("fe80::1"))
        assertFalse(PublicAddress.isIpLiteral("example.org"))
        assertFalse(PublicAddress.isIpLiteral("192.168.1.10.nip.io"))
    }
}
