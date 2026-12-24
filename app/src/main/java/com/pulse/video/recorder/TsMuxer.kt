package com.pulse.video.recorder

import java.io.OutputStream

/**
 * 极简 MPEG-TS 封装器：将 H.264 Annex-B NALU 与 AAC ADTS 帧写入 .ts 文件。
 * PID: PAT=0x0000, PMT=0x1000, Video=0x0100, Audio=0x0101
 */
class TsMuxer(private val out: OutputStream) {
    private var ccPat = 0
    private var ccPmt = 0
    private var ccVideo = 0
    private var ccAudio = 0
    private var lastPsiPts = -2_000_000L

    fun writePatPmt(pts90k: Long) {
        val pat = byteArrayOf(
            0x00, // pointer_field
            0x00, 0xB0.toByte(), 0x0D, // table_id=0, section_syntax_indicator=1, length=13
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00, // transport_stream_id=1, version
            0x00, 0x01, // section_number, last_section_number
            0x00, 0x01, 0x00, 0x00, // program_number=1, PMT PID=0x1000
            0x00, 0x00, 0x00, 0x00 // CRC32 占位（大多数播放器容忍）
        )
        val pmt = byteArrayOf(
            0x00, // pointer_field
            0x02, 0xB0.toByte(), 0x17, // table_id=2, length=23
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0x00, 0x01, // program_number=1
            0xE1.toByte(), 0x00, // PCR PID=0x0100
            0xF0.toByte(), 0x0A, // program_info_length=0
            0x1B, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00, // stream_type H264, PID=0x0100
            0x0F, 0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00, // stream_type AAC ADTS, PID=0x0101
            0x00, 0x00, 0x00, 0x00 // CRC32 占位
        )
        writeTsPacket(0x0000, pat, pusi = true, cc = ccPat++, pcr = pts90k)
        writeTsPacket(0x1000, pmt, pusi = true, cc = ccPmt++, pcr = null)
    }

    fun writeH264(nal: ByteArray, pts90k: Long, keyFrame: Boolean) {
        if (nal.isEmpty()) return
        ensurePsi(pts90k)
        writePes(pid = 0x0100, streamId = 0xE0, pts = pts90k, payload = nal,
            nextCc = { ccVideo }, incCc = { ccVideo = (ccVideo + 1) and 0x0F }, pcr = if (keyFrame) pts90k else null)
    }

    fun writeAdts(frame: ByteArray, pts90k: Long) {
        if (frame.isEmpty()) return
        ensurePsi(pts90k)
        writePes(pid = 0x0101, streamId = 0xC0, pts = pts90k, payload = frame,
            nextCc = { ccAudio }, incCc = { ccAudio = (ccAudio + 1) and 0x0F }, pcr = null)
    }

    private fun ensurePsi(pts: Long) {
        if (lastPsiPts < 0 || pts - lastPsiPts > 1_800_000) {
            writePatPmt(pts)
            lastPsiPts = pts
        }
    }

    private fun writePes(
        pid: Int, streamId: Int, pts: Long, payload: ByteArray,
        nextCc: () -> Int, incCc: () -> Unit, pcr: Long?
    ) {
        val pesLen = payload.size + 8
        val header = ByteArray(14)
        header[0] = 0x00; header[1] = 0x00; header[2] = 0x01
        header[3] = streamId.toByte()
        val lenField = if (pesLen > 0xFFFF) 0 else pesLen
        header[4] = (lenField ushr 8).toByte(); header[5] = lenField.toByte()
        header[6] = 0x80.toByte(); header[7] = 0x80.toByte(); header[8] = 0x05
        header[9] = (((pts ushr 30) and 0x07) shl 1 or 0x21).toByte()
        header[10] = ((pts ushr 22) and 0xFF).toByte()
        header[11] = (((pts ushr 15) and 0x7F) shl 1 or 0x01).toByte()
        header[12] = ((pts ushr 7) and 0xFF).toByte()
        header[13] = ((pts and 0x7F) shl 1 or 0x01).toByte()

        val firstChunkSize = 183 - header.size // 留 1 字节 pointer_field
        val first = ByteArray(1 + header.size + minOf(firstChunkSize, payload.size))
        first[0] = 0x00
        System.arraycopy(header, 0, first, 1, header.size)
        val firstPayloadLen = minOf(firstChunkSize, payload.size)
        System.arraycopy(payload, 0, first, 1 + header.size, firstPayloadLen)
        writeTsPacket(pid, first, pusi = true, cc = nextCc(), pcr = pcr)
        incCc()

        var offset = firstPayloadLen
        while (offset < payload.size) {
            val size = minOf(184, payload.size - offset)
            val chunk = ByteArray(size)
            System.arraycopy(payload, offset, chunk, 0, size)
            writeTsPacket(pid, chunk, pusi = false, cc = nextCc(), pcr = null)
            incCc()
            offset += size
        }
    }

    private fun writeTsPacket(pid: Int, data: ByteArray, pusi: Boolean, cc: Int, pcr: Long?) {
        val hasAdaptation = pcr != null || data.size < 184
        val payloadLen = if (hasAdaptation) minOf(data.size, 183) else 184
        val packet = ByteArray(188) { 0xFF.toByte() }
        packet[0] = 0x47
        packet[1] = ((if (pusi) 0x40 else 0x00) or ((pid ushr 8) and 0x1F)).toByte()
        packet[2] = (pid and 0xFF).toByte()
        packet[3] = ((if (hasAdaptation) 0x30 else 0x10) or (cc and 0x0F)).toByte()

        var pos = 4
        if (hasAdaptation) {
            val pcrBytes = if (pcr != null) 6 else 0
            val stuffing = 183 - payloadLen - pcrBytes
            val adaptLen = 1 + pcrBytes + stuffing
            packet[pos++] = adaptLen.toByte()
            packet[pos++] = (if (pcr != null) 0x10 else 0x00).toByte()
            if (pcr != null) {
                val base = pcr and 0x1_FFFF_FFFFL
                packet[pos++] = (base ushr 25).toByte()
                packet[pos++] = (base ushr 17).toByte()
                packet[pos++] = (base ushr 9).toByte()
                packet[pos++] = (base ushr 1).toByte()
                packet[pos++] = (((base and 1) shl 7) or 0x7E).toByte()
                packet[pos++] = 0x00
            }
            pos += stuffing
        }
        System.arraycopy(data, 0, packet, pos, payloadLen)
        out.write(packet)
    }
}
