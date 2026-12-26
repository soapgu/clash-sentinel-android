package com.soapgu.clashsentinel.domain.dns

import com.soapgu.clashsentinel.domain.model.Ipv4Validator
import java.io.ByteArrayOutputStream
import java.security.SecureRandom

enum class DnsRecordType(val code: Int) {
    A(1),
    NS(2),
    CNAME(5),
}

sealed interface DnsResourceRecord {
    val name: String

    data class ARecord(
        override val name: String,
        val ipv4: String,
        val ttl: Long,
    ) : DnsResourceRecord

    data class CnameRecord(
        override val name: String,
        val target: String,
        val ttl: Long,
    ) : DnsResourceRecord

    data class NsRecord(
        override val name: String,
        val nameserver: String,
        val ttl: Long,
    ) : DnsResourceRecord
}

data class DnsDecodedResponse(
    val transactionId: Int,
    val isResponse: Boolean,
    val isTruncated: Boolean,
    val rcode: Int,
    val answers: List<DnsResourceRecord>,
    val authorities: List<DnsResourceRecord>,
)

data class ResolvedAChain(
    val ipv4s: List<String>,
    val terminalCname: String?,
)

/**
 * 纯 Kotlin RFC 1035 DNS 报文编解码器：
 * - 支持 A / NS 查询报文编码；
 * - 支持响应报文解码、域名指针压缩（0xC0）与死循环防护；
 * - 支持从应答段提取与查询域名严格匹配的 CNAME 链及最终 A 记录。
 */
class DnsWireCodec(
    private val idGenerator: () -> Int = { SecureRandom().nextInt(65536) },
) {
    fun encodeQuery(
        domain: String,
        recordType: DnsRecordType,
        transactionId: Int = idGenerator() and 0xFFFF,
    ): Pair<Int, ByteArray> {
        val normalized = normalizeDomain(domain)
        require(normalized.isNotEmpty()) { "查询域名不能为空" }

        val out = ByteArrayOutputStream(64)
        // Header (12 bytes): ID, Flags(RD=1 -> 0x0100), QDCOUNT=1, AN/NS/AR=0
        writeU16(out, transactionId)
        writeU16(out, 0x0100)
        writeU16(out, 1)
        writeU16(out, 0)
        writeU16(out, 0)
        writeU16(out, 0)

        // QNAME
        for (label in normalized.split('.')) {
            val labelBytes = label.toByteArray(Charsets.US_ASCII)
            require(labelBytes.size in 1..63) { "非法 DNS 标签长度: $label" }
            out.write(labelBytes.size)
            out.write(labelBytes)
        }
        out.write(0)

        // QTYPE & QCLASS(IN=1)
        writeU16(out, recordType.code)
        writeU16(out, CLASS_IN)

        return transactionId to out.toByteArray()
    }

    fun decodeResponse(packet: ByteArray): DnsDecodedResponse {
        require(packet.size >= 12) { "DNS 响应报文长度不足 12 字节" }

        val id = readU16(packet, 0)
        val flags = readU16(packet, 2)
        val isResponse = ((flags ushr 15) and 1) == 1
        val isTruncated = ((flags ushr 9) and 1) == 1
        val rcode = flags and 0x0F

        val qdCount = readU16(packet, 4)
        val anCount = readU16(packet, 6)
        val nsCount = readU16(packet, 8)

        var offset = 12
        repeat(qdCount) {
            val (_, nextOffset) = readName(packet, offset)
            require(nextOffset + 4 <= packet.size) { "DNS Question 段截断" }
            offset = nextOffset + 4
        }

        val answers = mutableListOf<DnsResourceRecord>()
        repeat(anCount) {
            val (record, nextOffset) = readResourceRecord(packet, offset)
            if (record != null) answers.add(record)
            offset = nextOffset
        }

        val authorities = mutableListOf<DnsResourceRecord>()
        repeat(nsCount) {
            if (offset < packet.size) {
                val (record, nextOffset) = readResourceRecord(packet, offset)
                if (record != null) authorities.add(record)
                offset = nextOffset
            }
        }

        return DnsDecodedResponse(
            transactionId = id,
            isResponse = isResponse,
            isTruncated = isTruncated,
            rcode = rcode,
            answers = answers,
            authorities = authorities,
        )
    }

    /**
     * 仅接受查询域名及其 CNAME 链上的 A 记录，忽略无关附加记录。
     */
    fun extractAChain(queryDomain: String, answers: List<DnsResourceRecord>): ResolvedAChain {
        val start = normalizeDomain(queryDomain)
        val chainNames = linkedSetOf(start)
        var current = start
        var lastCnameTarget: String? = null

        repeat(MAX_CNAME_HOPS) {
            val cname = answers.filterIsInstance<DnsResourceRecord.CnameRecord>()
                .firstOrNull { normalizeDomain(it.name) == current }
                ?: return@repeat
            val target = normalizeDomain(cname.target)
            if (target.isEmpty() || target in chainNames) return@repeat
            chainNames.add(target)
            current = target
            lastCnameTarget = target
        }

        val ipv4s = answers.filterIsInstance<DnsResourceRecord.ARecord>()
            .filter { normalizeDomain(it.name) in chainNames && Ipv4Validator.isValid(it.ipv4) }
            .map { it.ipv4 }
            .distinct()

        return ResolvedAChain(
            ipv4s = ipv4s,
            terminalCname = if (ipv4s.isEmpty()) lastCnameTarget else null,
        )
    }

    private fun readResourceRecord(packet: ByteArray, startOffset: Int): Pair<DnsResourceRecord?, Int> {
        val (name, afterName) = readName(packet, startOffset)
        require(afterName + 10 <= packet.size) { "DNS RR 头部截断" }
        val type = readU16(packet, afterName)
        val clazz = readU16(packet, afterName + 2)
        val ttl = readU32(packet, afterName + 4)
        val rdLength = readU16(packet, afterName + 8)
        val rdataStart = afterName + 10
        val nextOffset = rdataStart + rdLength
        require(nextOffset <= packet.size) { "DNS RR RDATA 截断" }

        val record = if (clazz == CLASS_IN) {
            when (type) {
                DnsRecordType.A.code -> if (rdLength == 4) {
                    val ip = buildString {
                        append(packet[rdataStart].toInt() and 0xFF)
                        append('.')
                        append(packet[rdataStart + 1].toInt() and 0xFF)
                        append('.')
                        append(packet[rdataStart + 2].toInt() and 0xFF)
                        append('.')
                        append(packet[rdataStart + 3].toInt() and 0xFF)
                    }
                    DnsResourceRecord.ARecord(name = name, ipv4 = ip, ttl = ttl)
                } else {
                    null
                }
                DnsRecordType.CNAME.code -> {
                    val (target, _) = readName(packet, rdataStart)
                    DnsResourceRecord.CnameRecord(name = name, target = target, ttl = ttl)
                }
                DnsRecordType.NS.code -> {
                    val (ns, _) = readName(packet, rdataStart)
                    DnsResourceRecord.NsRecord(name = name, nameserver = ns, ttl = ttl)
                }
                else -> null
            }
        } else {
            null
        }
        return record to nextOffset
    }

    private fun readName(packet: ByteArray, startOffset: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var offset = startOffset
        var endOffset = -1
        var jumps = 0

        while (true) {
            require(offset in packet.indices) { "DNS 名称偏移越界: $offset" }
            val len = packet[offset].toInt() and 0xFF
            when {
                len == 0 -> {
                    if (endOffset == -1) endOffset = offset + 1
                    break
                }
                (len and 0xC0) == 0xC0 -> {
                    require(offset + 1 < packet.size) { "DNS 压缩指针截断" }
                    val pointer = ((len and 0x3F) shl 8) or (packet[offset + 1].toInt() and 0xFF)
                    if (endOffset == -1) endOffset = offset + 2
                    jumps++
                    require(jumps <= MAX_POINTER_JUMPS) { "DNS 压缩指针超过最大跳转上限（可能存在环路）" }
                    offset = pointer
                }
                (len and 0xC0) == 0 -> {
                    val labelStart = offset + 1
                    val labelEnd = labelStart + len
                    require(labelEnd <= packet.size) { "DNS 标签截断" }
                    labels.add(String(packet, labelStart, len, Charsets.US_ASCII))
                    offset = labelEnd
                }
                else -> error("不支持的 DNS 标签标记位: $len")
            }
        }
        return labels.joinToString(".") to endOffset
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun readU16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun readU32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)

    companion object {
        const val RCODE_NOERROR = 0
        const val RCODE_NXDOMAIN = 3
        const val MAX_CNAME_HOPS = 8
        private const val CLASS_IN = 1
        private const val MAX_POINTER_JUMPS = 16

        fun normalizeDomain(domain: String): String =
            domain.trim().trimEnd('.').lowercase()
    }
}
