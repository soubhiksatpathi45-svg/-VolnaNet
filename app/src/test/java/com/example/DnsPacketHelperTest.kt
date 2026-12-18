package com.example

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsPacketHelperTest {

    @Test
    fun parseAndBuildIpv4UdpDnsRoundTrip_swapsEndpointsAndValidatesChecksums() {
        val sampleDnsQuery = byteArrayOf(
            0x12, 0x34, // Transaction ID
            0x01, 0x00, // Standard query, RD=1
            0x00, 0x01, // QDCOUNT=1
            0x00, 0x00, // ANCOUNT=0
            0x00, 0x00, // NSCOUNT=0
            0x00, 0x00, // ARCOUNT=0
            // QNAME: ads.example.com
            3, 'a'.code.toByte(), 'd'.code.toByte(), 's'.code.toByte(),
            7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0,
            0x00, 0x01, // QTYPE = A
            0x00, 0x01, // QCLASS = IN
        )

        val srcIp = byteArrayOf(10, 111, 222.toByte(), 1)
        val dstIp = byteArrayOf(10, 111, 222.toByte(), 2)
        val queryPacket = buildRawIpv4UdpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 53,
            payload = sampleDnsQuery,
        )

        val parsed = DnsPacketHelper.parseIpv4UdpDnsQuery(queryPacket, queryPacket.size)
        assertNotNull(parsed)
        parsed!!
        assertArrayEquals(srcIp, parsed.sourceIp)
        assertArrayEquals(dstIp, parsed.destinationIp)
        assertEquals(54321, parsed.sourcePort)
        assertEquals(53, parsed.destinationPort)
        assertArrayEquals(sampleDnsQuery, parsed.dnsPayload)

        val blockedResponsePayload = buildDnsAnswerResponse(
            query = sampleDnsQuery,
            recordType = 1,
            rdata = byteArrayOf(0, 0, 0, 0),
        )
        assertTrue(DnsPacketHelper.isBlockedAdResponse(blockedResponsePayload))

        val responsePacket = DnsPacketHelper.buildIpv4UdpDnsResponse(parsed, blockedResponsePayload)
        assertNotNull(responsePacket)
        responsePacket!!

        // Verify swapped IPv4 addresses
        assertArrayEquals(dstIp, responsePacket.copyOfRange(12, 16))
        assertArrayEquals(srcIp, responsePacket.copyOfRange(16, 20))

        // Verify swapped UDP ports (src=53, dst=54321)
        val respSrcPort = ((responsePacket[20].toInt() and 0xFF) shl 8) or (responsePacket[21].toInt() and 0xFF)
        val respDstPort = ((responsePacket[22].toInt() and 0xFF) shl 8) or (responsePacket[23].toInt() and 0xFF)
        assertEquals(53, respSrcPort)
        assertEquals(54321, respDstPort)

        // Verify RFC 1071 IPv4 header checksum validates to 0
        assertEquals(0, DnsPacketHelper.calculateIpv4HeaderChecksum(responsePacket, 0, 20))
    }

    @Test
    fun parseIpv4UdpDnsQuery_ignoresNonDnsAndNonUdpPackets() {
        val payload = ByteArray(16)
        val nonDnsPortPacket = buildRawIpv4UdpPacket(
            srcIp = byteArrayOf(10, 111, 222.toByte(), 1),
            dstIp = byteArrayOf(10, 111, 222.toByte(), 2),
            srcPort = 12345,
            dstPort = 443,
            payload = payload,
        )
        assertNull(DnsPacketHelper.parseIpv4UdpDnsQuery(nonDnsPortPacket, nonDnsPortPacket.size))

        // TCP packet (protocol = 6)
        val tcpPacket = nonDnsPortPacket.copyOf()
        tcpPacket[9] = 6
        tcpPacket[22] = 0
        tcpPacket[23] = 53
        assertNull(DnsPacketHelper.parseIpv4UdpDnsQuery(tcpPacket, tcpPacket.size))
    }

    @Test
    fun isBlockedAdResponse_detectsZeroIpv4AndIpv6Only() {
        val baseQuery = byteArrayOf(
            0x00, 0x01, 0x01, 0x00,
            0x00, 0x01, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            4, 't'.code.toByte(), 'e'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(), 0,
            0x00, 0x01, 0x00, 0x01,
        )

        val blockedA = buildDnsAnswerResponse(baseQuery, recordType = 1, rdata = byteArrayOf(0, 0, 0, 0))
        assertTrue(DnsPacketHelper.isBlockedAdResponse(blockedA))

        val blockedAaaa = buildDnsAnswerResponse(baseQuery, recordType = 28, rdata = ByteArray(16))
        assertTrue(DnsPacketHelper.isBlockedAdResponse(blockedAaaa))

        val normalA = buildDnsAnswerResponse(baseQuery, recordType = 1, rdata = byteArrayOf(94, 140.toByte(), 14, 14))
        assertFalse(DnsPacketHelper.isBlockedAdResponse(normalA))

        val normalAaaa = buildDnsAnswerResponse(
            baseQuery,
            recordType = 28,
            rdata = ByteArray(16).apply { this[15] = 1 },
        )
        assertFalse(DnsPacketHelper.isBlockedAdResponse(normalAaaa))
    }

    private fun buildRawIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val packet = ByteArray(totalLen)
        packet[0] = 0x45
        packet[2] = ((totalLen ushr 8) and 0xFF).toByte()
        packet[3] = (totalLen and 0xFF).toByte()
        packet[8] = 64
        packet[9] = 17
        System.arraycopy(srcIp, 0, packet, 12, 4)
        System.arraycopy(dstIp, 0, packet, 16, 4)
        val csum = DnsPacketHelper.calculateIpv4HeaderChecksum(packet, 0, 20)
        packet[10] = ((csum ushr 8) and 0xFF).toByte()
        packet[11] = (csum and 0xFF).toByte()

        packet[20] = ((srcPort ushr 8) and 0xFF).toByte()
        packet[21] = (srcPort and 0xFF).toByte()
        packet[22] = ((dstPort ushr 8) and 0xFF).toByte()
        packet[23] = (dstPort and 0xFF).toByte()
        packet[24] = ((udpLen ushr 8) and 0xFF).toByte()
        packet[25] = (udpLen and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, 28, payload.size)
        return packet
    }

    private fun buildDnsAnswerResponse(
        query: ByteArray,
        recordType: Int,
        rdata: ByteArray,
    ): ByteArray {
        // Response header + question + 1 compressed-name answer record
        val answer = ByteArray(12 + rdata.size)
        answer[0] = 0xC0.toByte() // Pointer to offset 12 (QNAME)
        answer[1] = 0x0C
        answer[2] = ((recordType ushr 8) and 0xFF).toByte()
        answer[3] = (recordType and 0xFF).toByte()
        answer[4] = 0x00 // Class IN
        answer[5] = 0x01
        answer[9] = 60 // TTL = 60s
        answer[10] = ((rdata.size ushr 8) and 0xFF).toByte()
        answer[11] = (rdata.size and 0xFF).toByte()
        System.arraycopy(rdata, 0, answer, 12, rdata.size)

        val response = query.copyOf(query.size + answer.size)
        response[2] = 0x81.toByte() // QR=1, RD=1
        response[3] = 0x80.toByte() // RA=1, RCODE=0 (NOERROR)
        response[6] = 0x00
        response[7] = 0x01 // ANCOUNT=1
        System.arraycopy(answer, 0, response, query.size, answer.size)
        return response
    }
}
