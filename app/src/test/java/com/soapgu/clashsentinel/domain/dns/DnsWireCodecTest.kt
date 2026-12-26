package com.soapgu.clashsentinel.domain.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsWireCodecTest {

    private val codec = DnsWireCodec(idGenerator = { 0x1234 })

    @Test
    fun `encodeQuery builds valid RFC1035 A query`() {
        val (txId, bytes) = codec.encodeQuery("edge.example.com", DnsRecordType.A)
        assertEquals(0x1234, txId)
        assertEquals(0x12, bytes[0].toInt() and 0xFF)
        assertEquals(0x34, bytes[1].toInt() and 0xFF)
        // Flags RD=1 -> 0x0100
        assertEquals(0x01, bytes[2].toInt() and 0xFF)
        assertEquals(0x00, bytes[3].toInt() and 0xFF)
        // QDCOUNT = 1
        assertEquals(1, bytes[5].toInt() and 0xFF)
        // QTYPE = A (1), QCLASS = IN (1)
        assertEquals(1, bytes[bytes.size - 3].toInt() and 0xFF)
        assertEquals(1, bytes[bytes.size - 1].toInt() and 0xFF)
    }

    @Test
    fun `decodeResponse parses compressed CNAME and A chain while ignoring unrelated records`() {
        val out = ByteArrayOutputStream()
        // Header: ID=0x1234, QR=1 RD=1 RA=1 (0x8180), QD=1, AN=3, NS=0, AR=0
        out.writeU16(0x1234)
        out.writeU16(0x8180)
        out.writeU16(1)
        out.writeU16(3)
        out.writeU16(0)
        out.writeU16(0)

        // Question at offset 12: edge.example.com A IN
        val qNameOffset = out.size()
        out.writeLabels("edge", "example", "com")
        out.writeU16(DnsRecordType.A.code)
        out.writeU16(1)

        // Answer 1: CNAME edge.example.com -> target.example.com (using pointer to qNameOffset)
        out.writePointer(qNameOffset)
        out.writeU16(DnsRecordType.CNAME.code)
        out.writeU16(1)
        out.writeU32(300)
        val cnameRdata = ByteArrayOutputStream().apply {
            writeLabels("target", "example", "com")
        }.toByteArray()
        out.writeU16(cnameRdata.size)
        val cnameTargetOffset = out.size()
        out.write(cnameRdata)

        // Answer 2: A target.example.com -> 1.2.3.4
        out.writePointer(cnameTargetOffset)
        out.writeU16(DnsRecordType.A.code)
        out.writeU16(1)
        out.writeU32(60)
        out.writeU16(4)
        out.write(byteArrayOf(1, 2, 3, 4))

        // Answer 3: unrelated A other.example.com -> 9.9.9.9 (must be filtered out by extractAChain)
        out.writeLabels("other", "example", "com")
        out.writeU16(DnsRecordType.A.code)
        out.writeU16(1)
        out.writeU32(60)
        out.writeU16(4)
        out.write(byteArrayOf(9, 9, 9, 9))

        val decoded = codec.decodeResponse(out.toByteArray())
        assertEquals(0x1234, decoded.transactionId)
        assertTrue(decoded.isResponse)
        assertFalse(decoded.isTruncated)
        assertEquals(DnsWireCodec.RCODE_NOERROR, decoded.rcode)
        assertEquals(3, decoded.answers.size)

        val chain = codec.extractAChain("edge.example.com", decoded.answers)
        assertEquals(listOf("1.2.3.4"), chain.ipv4s)
        assertNull(chain.terminalCname)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `decodeResponse guards against compression pointer loop`() {
        val out = ByteArrayOutputStream()
        out.writeU16(0x1234)
        out.writeU16(0x8180)
        out.writeU16(1)
        out.writeU16(0)
        out.writeU16(0)
        out.writeU16(0)
        // Self-referencing pointer at offset 12 -> 0xC00C
        out.writePointer(12)
        out.writeU16(1)
        out.writeU16(1)

        codec.decodeResponse(out.toByteArray())
    }

    private fun ByteArrayOutputStream.writeU16(v: Int) {
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32(v: Long) {
        write(((v ushr 24) and 0xFF).toInt())
        write(((v ushr 16) and 0xFF).toInt())
        write(((v ushr 8) and 0xFF).toInt())
        write((v and 0xFF).toInt())
    }

    private fun ByteArrayOutputStream.writePointer(offset: Int) {
        writeU16(0xC000 or offset)
    }

    private fun ByteArrayOutputStream.writeLabels(vararg labels: String) {
        labels.forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            write(bytes.size)
            write(bytes)
        }
        write(0)
    }
}
