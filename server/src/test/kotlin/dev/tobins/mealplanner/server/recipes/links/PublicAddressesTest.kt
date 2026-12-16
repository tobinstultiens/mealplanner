package dev.tobins.mealplanner.server.recipes.links

import java.net.Inet6Address
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which addresses a linked page may be fetched from (issue 537): global unicast only. All literals, nothing is looked up. */
class PublicAddressesTest {
    private val refused = listOf(
        "127.0.0.1", "127.255.255.254", // loopback
        "10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.255", "192.168.1.10", // private
        "169.254.169.254", "169.254.0.1", // link-local, with the cloud metadata address
        "100.64.0.1", "100.127.255.255", // CGNAT
        "0.0.0.0", "0.1.2.3", // unspecified, this network
        "224.0.0.1", "239.255.255.250", // multicast
        "240.0.0.1", "255.255.255.255", // reserved, broadcast
        "192.0.0.8", "192.0.2.1", "198.51.100.7", "203.0.113.9", "198.18.0.1", "198.19.255.255", "192.88.99.1",
        "::1", "::", // loopback, unspecified
        "fe80::1", "febf::1", // link-local
        "fc00::1", "fd12:3456:789a::1", // unique-local
        "ff02::1", "ff05::2", // multicast
        "fec0::1", // site-local, deprecated
        "64:ff9b::a00:1", "64:ff9b:1::1", // NAT64, which reaches IPv4 addresses
        "::127.0.0.1", // IPv4-compatible, deprecated
        "2001:db8::1", "2001::1", "2001:0:4136:e378::1", "2002:a00:1::1", "3fff::1", // documentation, Teredo, 6to4
    )

    private val public = listOf("93.184.215.14", "1.1.1.1", "8.8.8.8", "172.15.255.255", "172.32.0.1", "100.63.255.255", "100.128.0.1", "2a00:1450:4001:80e::200e", "2606:4700::1111")

    @Test
    fun everyAddressThatIsNotGlobalUnicastIsRefused() {
        assertEquals(emptyList(), refused.filter { PublicAddresses.isPublic(InetAddress.getByName(it)) }, "let through")
    }

    @Test
    fun publicAddressesPass() {
        assertEquals(emptyList(), public.filterNot { PublicAddresses.isPublic(InetAddress.getByName(it)) }, "refused")
    }

    @Test
    fun anIpv4MappedAddressIsCheckedAsItsIpv4Address() {
        // Java makes most of them an Inet4Address; built from its bytes it stays IPv6, and is checked all the same.
        fun mapped(vararg v4: Int) = Inet6Address.getByAddress(null, ByteArray(10) + byteArrayOf(-1, -1) + v4.map(Int::toByte).toByteArray(), -1)
        for (address in listOf(mapped(127, 0, 0, 1), mapped(10, 0, 0, 1), mapped(169, 254, 169, 254), mapped(192, 168, 0, 1))) {
            assertFalse(PublicAddresses.isPublic(address), address.toString())
        }
        assertFalse(PublicAddresses.isPublic(InetAddress.getByName("::ffff:127.0.0.1")))
        assertTrue(PublicAddresses.isPublic(mapped(93, 184, 215, 14)))
    }
}
