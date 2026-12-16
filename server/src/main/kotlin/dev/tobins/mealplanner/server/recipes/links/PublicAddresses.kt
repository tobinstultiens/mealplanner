package dev.tobins.mealplanner.server.recipes.links

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Which addresses a page may be fetched from (issue 537): only global unicast ones. The server runs on a home network next
 * to other services, so an address a user gives it must never reach the server itself, that network, or anything else
 * that is not the public internet: loopback, private, link-local (with the cloud metadata address 169.254.169.254),
 * shared (CGNAT), multicast, documentation, benchmarking and reserved addresses are all refused, also when written as an
 * IPv4-mapped IPv6 address.
 *
 * IPv6 is checked the other way round: only the global unicast block 2000::/3 is let through, which leaves out loopback,
 * unspecified, mapped, NAT64 (64:ff9b::/96, which reaches IPv4 addresses through a gateway), unique-local, link-local and
 * multicast at once; inside it, the IETF's special blocks, 6to4 (which carries an IPv4 address) and documentation are
 * refused as well.
 */
object PublicAddresses {
    fun isPublic(address: InetAddress): Boolean {
        val bytes = address.address
        return when {
            address is Inet4Address -> isPublicV4(bytes)
            address is Inet6Address && isMapped(bytes) -> isPublicV4(bytes.copyOfRange(12, 16))
            address is Inet6Address -> isPublicV6(bytes)
            else -> false
        }
    }

    /** IPv4 blocks that are not global unicast (IANA's special-purpose registry, and multicast and reserved). */
    private val refusedV4 = listOf(
        block("0.0.0.0", 8), // this network, and the unspecified address
        block("10.0.0.0", 8), // private
        block("100.64.0.0", 10), // shared address space (CGNAT)
        block("127.0.0.0", 8), // loopback
        block("169.254.0.0", 16), // link-local, with the cloud metadata address
        block("172.16.0.0", 12), // private
        block("192.0.0.0", 24), // IETF protocol assignments
        block("192.0.2.0", 24), // documentation
        block("192.88.99.0", 24), // 6to4 relays
        block("192.168.0.0", 16), // private
        block("198.18.0.0", 15), // benchmarking
        block("198.51.100.0", 24), // documentation
        block("203.0.113.0", 24), // documentation
        block("224.0.0.0", 4), // multicast
        block("240.0.0.0", 4), // reserved, with the broadcast address
    )

    /** Blocks inside 2000::/3 that are not global unicast all the same. */
    private val refusedV6 = listOf(
        block("2001::", 23), // IETF protocol assignments, with Teredo, which carries an IPv4 address
        block("2001:db8::", 32), // documentation
        block("2002::", 16), // 6to4, which carries an IPv4 address
        block("3fff::", 20), // documentation
    )

    private fun isPublicV4(bytes: ByteArray) = refusedV4.none { it.holds(bytes) }

    private fun isPublicV6(bytes: ByteArray) = (bytes[0].toInt() and 0xE0) == 0x20 && refusedV6.none { it.holds(bytes) }

    /** ::ffff:0:0/96, an IPv4 address written as IPv6 (Java gives most of them as an [Inet4Address] already). */
    private fun isMapped(bytes: ByteArray) =
        bytes.size == 16 && (0 until 10).all { bytes[it].toInt() == 0 } && bytes[10].toInt() == -1 && bytes[11].toInt() == -1

    private class Block(val start: ByteArray, val bits: Int) {
        fun holds(address: ByteArray): Boolean {
            if (address.size != start.size) return false
            val whole = bits / 8
            if ((0 until whole).any { address[it] != start[it] }) return false
            val rest = bits % 8
            if (rest == 0) return true
            val mask = (0xFF shl (8 - rest)) and 0xFF
            return (address[whole].toInt() and mask) == (start[whole].toInt() and mask)
        }
    }

    /** A block written as its first address and its prefix length; the address is a literal, so nothing is looked up. */
    private fun block(start: String, bits: Int) = Block(InetAddress.getByName(start).address, bits)
}
