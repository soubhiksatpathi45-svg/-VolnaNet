package com.example

import java.util.concurrent.atomic.AtomicInteger

/**
 * Parsed IPv4 + UDP DNS query extracted from the TUN interface.
 */
data class ParsedDnsQuery(
    val sourceIp: ByteArray,
    val destinationIp: ByteArray,
    val sourcePort: Int,
    val destinationPort: Int,
    val dnsPayload: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedDnsQuery) return false
        return sourceIp.contentEquals(other.sourceIp) &&
            destinationIp.contentEquals(other.destinationIp) &&
            sourcePort == other.sourcePort &&
            destinationPort == other.destinationPort &&
            dnsPayload.contentEquals(other.dnsPayload)
    }

    override fun hashCode(): Int {
        var result = sourceIp.contentHashCode()
        result = 31 * result + destinationIp.contentHashCode()
        result = 31 * result + sourcePort
        result = 31 * result + destinationPort
        result = 31 * result + dnsPayload.contentHashCode()
        return result
    }
}

/**
 * Low-level IPv4/UDP packet parser, RFC 1071/768 checksum calculator,
 * response packet builder, and DNS 0.0.0.0 / :: block detector.
 */
object DnsPacketHelper {

    private const val IP_VERSION_4 = 4
    private const val PROTOCOL_UDP = 17
    private const val DNS_PORT = 53
    private const val MIN_IPV4_HEADER_LEN = 20
    private const val UDP_HEADER_LEN = 8
    private const val MIN_DNS_HEADER_LEN = 12
    private const val DNS_TYPE_A = 1
    private const val DNS_TYPE_AAAA = 28

    private val ipIdentificationCounter = AtomicInteger(1)

    /**
     * Parses a raw packet read from the TUN interface.
     * Returns null if the packet is not a valid IPv4 UDP packet destined for port 53.
     */
    fun parseIpv4UdpDnsQuery(packet: ByteArray, length: Int): ParsedDnsQuery? {
        if (length < MIN_IPV4_HEADER_LEN + UDP_HEADER_LEN + MIN_DNS_HEADER_LEN) return null
        if (length > packet.size) return null

        val versionAndIhl = packet[0].toInt() and 0xFF
        val version = versionAndIhl ushr 4
        if (version != IP_VERSION_4) return null

        val ipHeaderLength = (versionAndIhl and 0x0F) * 4
        if (ipHeaderLength < MIN_IPV4_HEADER_LEN || length < ipHeaderLength + UDP_HEADER_LEN) {
            return null
        }

        val ipTotalLength = readUInt16(packet, 2)
        if (ipTotalLength < ipHeaderLength + UDP_HEADER_LEN || ipTotalLength > length) {
            return null
        }

        // Ignore fragmented IPv4 packets (fragment offset != 0 or More Fragments flag set).
        val flagsAndFragment = readUInt16(packet, 6)
        if ((flagsAndFragment and 0x3FFF) != 0) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTOCOL_UDP) return null

        val srcPort = readUInt16(packet, ipHeaderLength)
        val dstPort = readUInt16(packet, ipHeaderLength + 2)
        if (dstPort != DNS_PORT) return null

        val udpLength = readUInt16(packet, ipHeaderLength + 4)
        val payloadLength = udpLength - UDP_HEADER_LEN
        if (payloadLength < MIN_DNS_HEADER_LEN || ipHeaderLength + udpLength > ipTotalLength) {
            return null
        }

        val sourceIp = packet.copyOfRange(12, 16)
        val destinationIp = packet.copyOfRange(16, 20)
        val payloadOffset = ipHeaderLength + UDP_HEADER_LEN
        val dnsPayload = packet.copyOfRange(payloadOffset, payloadOffset + payloadLength)

        return ParsedDnsQuery(
            sourceIp = sourceIp,
            destinationIp = destinationIp,
            sourcePort = srcPort,
            destinationPort = dstPort,
            dnsPayload = dnsPayload,
        )
    }

    /**
     * Wraps a raw binary DNS response payload into a complete IPv4 + UDP packet,
     * swapping source/destination IPs and ports and computing exact RFC 1071 & RFC 768 checksums.
     */
    fun buildIpv4UdpDnsResponse(
        query: ParsedDnsQuery,
        dnsResponsePayload: ByteArray,
    ): ByteArray? {
        if (dnsResponsePayload.size < MIN_DNS_HEADER_LEN) return null

        val udpLength = UDP_HEADER_LEN + dnsResponsePayload.size
        val ipTotalLength = MIN_IPV4_HEADER_LEN + udpLength
        if (ipTotalLength > 65535) return null

        val packet = ByteArray(ipTotalLength)

        // --- IPv4 Header (20 bytes) ---
        packet[0] = 0x45 // Version 4, IHL 5 (20 bytes)
        packet[1] = 0x00 // DSCP / ECN
        writeUInt16(packet, 2, ipTotalLength)
        writeUInt16(packet, 4, ipIdentificationCounter.getAndIncrement() and 0xFFFF)
        writeUInt16(packet, 6, 0x4000) // Don't Fragment flag
        packet[8] = 64 // TTL
        packet[9] = PROTOCOL_UDP.toByte()
        // Checksum bytes 10..11 left as 0 while computing header checksum
        System.arraycopy(query.destinationIp, 0, packet, 12, 4) // Src IP = original Dst IP
        System.arraycopy(query.sourceIp, 0, packet, 16, 4)      // Dst IP = original Src IP

        val ipChecksum = calculateIpv4HeaderChecksum(packet, 0, MIN_IPV4_HEADER_LEN)
        writeUInt16(packet, 10, ipChecksum)

        // --- UDP Header (8 bytes) ---
        writeUInt16(packet, MIN_IPV4_HEADER_LEN, query.destinationPort) // Src port = 53
        writeUInt16(packet, MIN_IPV4_HEADER_LEN + 2, query.sourcePort)  // Dst port = client port
        writeUInt16(packet, MIN_IPV4_HEADER_LEN + 4, udpLength)
        writeUInt16(packet, MIN_IPV4_HEADER_LEN + 6, 0)

        // --- UDP Payload (DNS Response) ---
        System.arraycopy(
            dnsResponsePayload,
            0,
            packet,
            MIN_IPV4_HEADER_LEN + UDP_HEADER_LEN,
            dnsResponsePayload.size,
        )

        // Compute exact RFC 768 UDP checksum over IPv4 pseudo-header + UDP segment.
        val udpChecksum = calculateUdpChecksum(
            packet = packet,
            ipHeaderOffset = 0,
            udpOffset = MIN_IPV4_HEADER_LEN,
            udpLength = udpLength,
        )
        writeUInt16(packet, MIN_IPV4_HEADER_LEN + 6, udpChecksum)

        return packet
    }

    /**
     * Builds a minimal SERVFAIL DNS payload if upstream DoH fails, so client apps fail fast
     * instead of blocking until UDP timeout.
     */
    fun buildServFailPayload(dnsQuery: ByteArray): ByteArray? {
        if (dnsQuery.size < MIN_DNS_HEADER_LEN) return null
        val response = dnsQuery.copyOf()
        // Set QR = 1 (response), preserve OPCODE & RD
        response[2] = ((dnsQuery[2].toInt() and 0x79) or 0x80).toByte()
        // Set RA = 1, RCODE = 2 (SERVFAIL)
        response[3] = 0x82.toByte()
        // Zero ANCOUNT, NSCOUNT, ARCOUNT
        writeUInt16(response, 6, 0)
        writeUInt16(response, 8, 0)
        writeUInt16(response, 10, 0)
        return response
    }

    /**
     * Computes RFC 1071 16-bit one's complement IPv4 header checksum.
     */
    fun calculateIpv4HeaderChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += readUInt16(data, i)
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    /**
     * Computes RFC 768 UDP checksum over IPv4 pseudo-header + UDP header + payload.
     */
    fun calculateUdpChecksum(
        packet: ByteArray,
        ipHeaderOffset: Int,
        udpOffset: Int,
        udpLength: Int,
    ): Int {
        var sum = 0

        // Pseudo-header: source IP (4 bytes) + destination IP (4 bytes)
        sum += readUInt16(packet, ipHeaderOffset + 12)
        sum += readUInt16(packet, ipHeaderOffset + 14)
        sum += readUInt16(packet, ipHeaderOffset + 16)
        sum += readUInt16(packet, ipHeaderOffset + 18)
        // Protocol (UDP = 17) + UDP length
        sum += PROTOCOL_UDP
        sum += udpLength

        // UDP header + payload
        var i = udpOffset
        val end = udpOffset + udpLength
        while (i + 1 < end) {
            sum += readUInt16(packet, i)
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }

        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }

        val result = sum.inv() and 0xFFFF
        // RFC 768: if the computed checksum is zero, transmit as 0xFFFF.
        return if (result == 0) 0xFFFF else result
    }

    /**
     * Inspects a binary RFC 1035 DNS response from AdGuard DNS.
     * Returns true if any Answer record resolves an A record to 0.0.0.0
     * or an AAAA record to :: (all 16 zero bytes).
     */
    fun isBlockedAdResponse(dnsResponse: ByteArray): Boolean {
        if (dnsResponse.size < MIN_DNS_HEADER_LEN) return false

        val flagsByte1 = dnsResponse[2].toInt() and 0xFF
        val isResponse = (flagsByte1 and 0x80) != 0
        if (!isResponse) return false

        val rcode = dnsResponse[3].toInt() and 0x0F
        if (rcode != 0) return false

        val questionCount = readUInt16(dnsResponse, 4)
        val answerCount = readUInt16(dnsResponse, 6)
        if (answerCount == 0) return false

        var offset = MIN_DNS_HEADER_LEN

        // Skip Question section
        repeat(questionCount) {
            offset = skipDnsName(dnsResponse, offset)
            if (offset < 0 || offset + 4 > dnsResponse.size) return false
            offset += 4 // QTYPE (2) + QCLASS (2)
        }

        // Inspect Answer section resource records
        repeat(answerCount) {
            offset = skipDnsName(dnsResponse, offset)
            if (offset < 0 || offset + 10 > dnsResponse.size) return false

            val type = readUInt16(dnsResponse, offset)
            // class = offset + 2..3, ttl = offset + 4..7
            val rdLength = readUInt16(dnsResponse, offset + 8)
            val rdataStart = offset + 10
            val rdataEnd = rdataStart + rdLength
            if (rdataEnd > dnsResponse.size) return false

            if (type == DNS_TYPE_A && rdLength == 4) {
                if (isAllZero(dnsResponse, rdataStart, 4)) return true
            } else if (type == DNS_TYPE_AAAA && rdLength == 16) {
                if (isAllZero(dnsResponse, rdataStart, 16)) return true
            }

            offset = rdataEnd
        }

        return false
    }

    private fun skipDnsName(data: ByteArray, startOffset: Int): Int {
        var offset = startOffset
        var guard = 0
        while (offset < data.size && guard < 128) {
            val labelLen = data[offset].toInt() and 0xFF
            when {
                labelLen == 0 -> return offset + 1
                (labelLen and 0xC0) == 0xC0 -> {
                    // 2-byte compression pointer
                    return if (offset + 2 <= data.size) offset + 2 else -1
                }
                (labelLen and 0xC0) != 0 -> return -1
                else -> {
                    offset += 1 + labelLen
                    if (offset > data.size) return -1
                }
            }
            guard++
        }
        return -1
    }

    private fun isAllZero(data: ByteArray, offset: Int, length: Int): Boolean {
        for (i in offset until offset + length) {
            if (data[i].toInt() != 0) return false
        }
        return true
    }

    private fun readUInt16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun writeUInt16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }
}
