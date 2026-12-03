package com.example.emu

/**
 * 2-level 4KB-paged 32-bit flat virtual memory for IA-32 / Win32 PE32 execution.
 * Provides O(1) array-indexed page lookups with zero primitive boxing.
 */
class VirtualMemory {

    companion object {
        const val PAGE_SIZE = 4096
        const val PAGE_SHIFT = 12
        const val PAGE_MASK = PAGE_SIZE - 1
        private const val DIR_SIZE = 1024
        private const val TABLE_SIZE = 1024
    }

    private val pageDirectory = arrayOfNulls<Array<ByteArray?>>(DIR_SIZE)
    private var nextAllocAddr = 0x10000000
    var allocatedPages: Int = 0
        private set

    private fun getOrCreatePage(addr: Int): ByteArray {
        val u = addr ushr PAGE_SHIFT
        val dirIdx = (u ushr 10) and 0x3FF
        val tblIdx = u and 0x3FF
        var table = pageDirectory[dirIdx]
        if (table == null) {
            table = arrayOfNulls(TABLE_SIZE)
            pageDirectory[dirIdx] = table
        }
        var page = table[tblIdx]
        if (page == null) {
            page = ByteArray(PAGE_SIZE)
            table[tblIdx] = page
            allocatedPages++
        }
        return page
    }

    private fun getPageOrNull(addr: Int): ByteArray? {
        val u = addr ushr PAGE_SHIFT
        val dirIdx = (u ushr 10) and 0x3FF
        val tblIdx = u and 0x3FF
        return pageDirectory[dirIdx]?.get(tblIdx)
    }

    fun allocHeap(sizeBytes: Int): Int {
        val aligned = ((sizeBytes.coerceAtLeast(16) + PAGE_MASK) and PAGE_MASK.inv())
        val base = nextAllocAddr
        var offset = 0
        while (offset < aligned) {
            getOrCreatePage(base + offset)
            offset += PAGE_SIZE
        }
        nextAllocAddr += aligned + PAGE_SIZE // guard page
        return base
    }

    fun read8(addr: Int): Int {
        val page = getPageOrNull(addr) ?: return 0
        return page[addr and PAGE_MASK].toInt() and 0xFF
    }

    fun write8(addr: Int, value: Int) {
        val page = getOrCreatePage(addr)
        page[addr and PAGE_MASK] = (value and 0xFF).toByte()
    }

    fun read16(addr: Int): Int {
        val off = addr and PAGE_MASK
        if (off <= PAGE_SIZE - 2) {
            val page = getPageOrNull(addr) ?: return 0
            return (page[off].toInt() and 0xFF) or
                ((page[off + 1].toInt() and 0xFF) shl 8)
        }
        return read8(addr) or (read8(addr + 1) shl 8)
    }

    fun write16(addr: Int, value: Int) {
        val off = addr and PAGE_MASK
        if (off <= PAGE_SIZE - 2) {
            val page = getOrCreatePage(addr)
            page[off] = (value and 0xFF).toByte()
            page[off + 1] = ((value ushr 8) and 0xFF).toByte()
        } else {
            write8(addr, value)
            write8(addr + 1, value ushr 8)
        }
    }

    fun read32(addr: Int): Int {
        val off = addr and PAGE_MASK
        if (off <= PAGE_SIZE - 4) {
            val page = getPageOrNull(addr) ?: return 0
            return (page[off].toInt() and 0xFF) or
                ((page[off + 1].toInt() and 0xFF) shl 8) or
                ((page[off + 2].toInt() and 0xFF) shl 16) or
                ((page[off + 3].toInt() and 0xFF) shl 24)
        }
        return read8(addr) or
            (read8(addr + 1) shl 8) or
            (read8(addr + 2) shl 16) or
            (read8(addr + 3) shl 24)
    }

    fun write32(addr: Int, value: Int) {
        val off = addr and PAGE_MASK
        if (off <= PAGE_SIZE - 4) {
            val page = getOrCreatePage(addr)
            page[off] = (value and 0xFF).toByte()
            page[off + 1] = ((value ushr 8) and 0xFF).toByte()
            page[off + 2] = ((value ushr 16) and 0xFF).toByte()
            page[off + 3] = ((value ushr 24) and 0xFF).toByte()
        } else {
            write8(addr, value)
            write8(addr + 1, value ushr 8)
            write8(addr + 2, value ushr 16)
            write8(addr + 3, value ushr 24)
        }
    }

    fun writeBytes(addr: Int, data: ByteArray, srcOffset: Int = 0, length: Int = data.size - srcOffset) {
        var curAddr = addr
        var curSrc = srcOffset
        var remaining = length.coerceAtMost(data.size - srcOffset)
        while (remaining > 0) {
            val page = getOrCreatePage(curAddr)
            val pageOff = curAddr and PAGE_MASK
            val chunk = minOf(remaining, PAGE_SIZE - pageOff)
            System.arraycopy(data, curSrc, page, pageOff, chunk)
            curAddr += chunk
            curSrc += chunk
            remaining -= chunk
        }
    }

    fun fillBytes(addr: Int, length: Int, value: Byte = 0) {
        var curAddr = addr
        var remaining = length
        while (remaining > 0) {
            val page = getOrCreatePage(curAddr)
            val pageOff = curAddr and PAGE_MASK
            val chunk = minOf(remaining, PAGE_SIZE - pageOff)
            page.fill(value, pageOff, pageOff + chunk)
            curAddr += chunk
            remaining -= chunk
        }
    }

    fun readCString(addr: Int, maxLen: Int = 512): String {
        if (addr == 0) return ""
        val sb = StringBuilder()
        for (i in 0 until maxLen) {
            val b = read8(addr + i)
            if (b == 0) break
            sb.append(b.toChar())
        }
        return sb.toString()
    }

    fun writeCString(addr: Int, text: String) {
        val bytes = text.toByteArray(Charsets.US_ASCII)
        writeBytes(addr, bytes)
        write8(addr + bytes.size, 0)
    }

    fun copyBlock(dst: Int, src: Int, len: Int) {
        for (i in 0 until len) {
            write8(dst + i, read8(src + i))
        }
    }
}
