package com.example.core.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Inspects and cleanly removes ISO BMFF `edts` (edit list) boxes from M4A files.
 * WhatsApp's Sound Stickers specification strictly requires `.m4a` files to contain NO `edts` atom.
 */
object Mp4EdtsStripper {

    private const val MAX_INSPECT_BYTES = 32L * 1024L * 1024L

    data class BoxInfo(val type: String, val start: Int, val size: Int, val headerSize: Int)

    fun hasM4aMagicBytes(file: File): Boolean {
        if (!file.exists() || file.length() < 12L) return false
        return runCatching {
            val h = ByteArray(12)
            file.inputStream().use { if (it.read(h) < 12) return false }
            h[4] == 'f'.code.toByte() &&
                h[5] == 't'.code.toByte() &&
                h[6] == 'y'.code.toByte() &&
                h[7] == 'p'.code.toByte()
        }.getOrDefault(false)
    }

    fun containsEdts(file: File): Boolean {
        if (!file.exists() || file.length() < 8L || file.length() > MAX_INSPECT_BYTES) return false
        return containsEdts(file.readBytes())
    }

    fun containsEdts(bytes: ByteArray): Boolean {
        return findBoxRecursive(bytes, 0, bytes.size, "edts")
    }

    private fun findBoxRecursive(bytes: ByteArray, start: Int, end: Int, target: String): Boolean {
        var offset = start
        while (offset + 8 <= end) {
            val box = readBox(bytes, offset, end) ?: break
            if (box.type == target) return true
            if (isContainer(box.type)) {
                if (findBoxRecursive(bytes, box.start + box.headerSize, box.start + box.size, target)) {
                    return true
                }
            }
            offset = box.start + box.size
        }
        return false
    }

    /**
     * Removes every `edts` box under `moov`/`trak`, updates parent box sizes, and shifts
     * `stco`/`co64` chunk offsets if `moov` appears before `mdat`.
     */
    fun stripEdtsInPlace(file: File): Boolean {
        if (!file.exists() || file.length() < 16L || file.length() > MAX_INSPECT_BYTES) return false
        val original = file.readBytes()
        if (!containsEdts(original)) return false
        val result = stripEdts(original)
        file.writeBytes(result)
        return true
    }

    fun stripEdts(bytes: ByteArray): ByteArray {
        val topBoxes = listChildBoxes(bytes, 0, bytes.size)
        val moovBox = topBoxes.firstOrNull { it.type == "moov" } ?: return bytes
        val mdatBox = topBoxes.firstOrNull { it.type == "mdat" }

        val (strippedMoov, removedBytes) = rebuildWithoutEdts(bytes, moovBox.start, moovBox.start + moovBox.size)
        if (removedBytes <= 0) return bytes

        val finalMoov = if (mdatBox != null && moovBox.start < mdatBox.start) {
            shiftChunkOffsets(strippedMoov, -removedBytes)
        } else {
            strippedMoov
        }

        val out = ByteArrayOutputStream(bytes.size - removedBytes)
        for (box in topBoxes) {
            if (box.type == "moov") {
                out.write(finalMoov)
            } else {
                out.write(bytes, box.start, box.size)
            }
        }
        return out.toByteArray()
    }

    private fun rebuildWithoutEdts(bytes: ByteArray, start: Int, end: Int): Pair<ByteArray, Int> {
        val box = readBox(bytes, start, end) ?: return bytes.copyOfRange(start, end) to 0
        if (!isContainer(box.type) || !findBoxRecursive(bytes, box.start + box.headerSize, box.start + box.size, "edts")) {
            return bytes.copyOfRange(box.start, box.start + box.size) to 0
        }

        val childrenOut = ByteArrayOutputStream()
        var totalRemoved = 0
        var offset = box.start + box.headerSize
        val boxEnd = box.start + box.size
        while (offset + 8 <= boxEnd) {
            val child = readBox(bytes, offset, boxEnd) ?: break
            if (child.type == "edts") {
                totalRemoved += child.size
            } else if (isContainer(child.type)) {
                val (rebuiltChild, removed) = rebuildWithoutEdts(bytes, child.start, child.start + child.size)
                childrenOut.write(rebuiltChild)
                totalRemoved += removed
            } else {
                childrenOut.write(bytes, child.start, child.size)
            }
            offset = child.start + child.size
        }

        val childBytes = childrenOut.toByteArray()
        val newSize = 8 + childBytes.size
        val out = ByteBuffer.allocate(newSize).order(ByteOrder.BIG_ENDIAN)
        out.putInt(newSize)
        out.put(box.type.toByteArray(Charsets.US_ASCII))
        out.put(childBytes)
        return out.array() to totalRemoved
    }

    private fun shiftChunkOffsets(moovBytes: ByteArray, delta: Int): ByteArray {
        val copy = moovBytes.copyOf()
        shiftChunkOffsetsRecursive(copy, 0, copy.size, delta)
        return copy
    }

    private fun shiftChunkOffsetsRecursive(bytes: ByteArray, start: Int, end: Int, delta: Int) {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var offset = start
        while (offset + 8 <= end) {
            val box = readBox(bytes, offset, end) ?: break
            val contentStart = box.start + box.headerSize
            val boxEnd = box.start + box.size
            if (box.type == "stco" && contentStart + 8 <= boxEnd) {
                val entryCount = buf.getInt(contentStart + 4).coerceAtLeast(0)
                val maxEntries = ((boxEnd - (contentStart + 8)) / 4).coerceAtLeast(0)
                val safeCount = minOf(entryCount, maxEntries)
                var pos = contentStart + 8
                for (i in 0 until safeCount) {
                    val oldOffset = buf.getInt(pos)
                    buf.putInt(pos, (oldOffset + delta).coerceAtLeast(0))
                    pos += 4
                }
            } else if (box.type == "co64" && contentStart + 8 <= boxEnd) {
                val entryCount = buf.getInt(contentStart + 4).coerceAtLeast(0)
                val maxEntries = ((boxEnd - (contentStart + 8)) / 8).coerceAtLeast(0)
                val safeCount = minOf(entryCount, maxEntries)
                var pos = contentStart + 8
                for (i in 0 until safeCount) {
                    val oldOffset = buf.getLong(pos)
                    buf.putLong(pos, (oldOffset + delta).coerceAtLeast(0L))
                    pos += 8
                }
            } else if (isContainer(box.type)) {
                shiftChunkOffsetsRecursive(bytes, contentStart, boxEnd, delta)
            }
            offset = boxEnd
        }
    }

    private fun listChildBoxes(bytes: ByteArray, start: Int, end: Int): List<BoxInfo> {
        val list = mutableListOf<BoxInfo>()
        var offset = start
        while (offset + 8 <= end) {
            val box = readBox(bytes, offset, end) ?: break
            list.add(box)
            offset = box.start + box.size
        }
        return list
    }

    private fun readBox(bytes: ByteArray, offset: Int, limit: Int): BoxInfo? {
        if (offset + 8 > limit) return null
        val buf = ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.BIG_ENDIAN)
        val size32 = buf.getInt().toLong() and 0xFFFFFFFFL
        val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
        var headerSize = 8
        val fullSize: Long = when (size32) {
            0L -> (limit - offset).toLong()
            1L -> {
                if (offset + 16 > limit) return null
                headerSize = 16
                ByteBuffer.wrap(bytes, offset + 8, 8).order(ByteOrder.BIG_ENDIAN).long
            }
            else -> size32
        }
        if (fullSize < headerSize || fullSize > (limit - offset).toLong()) return null
        return BoxInfo(type = type, start = offset, size = fullSize.toInt(), headerSize = headerSize)
    }

    private fun isContainer(type: String): Boolean = type in setOf("moov", "trak", "mdia", "minf", "stbl")
}
