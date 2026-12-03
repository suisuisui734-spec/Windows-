package com.example

import com.example.core.PeBinaryParser
import com.example.core.WinePrefixManager
import com.example.data.ContainerEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PeBinaryParserTest {

    @Test
    fun parsesMinimalPe64HeaderCorrectly() {
        val bytes = ByteArray(512)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // DOS Header "MZ" and e_lfanew = 0x80
        bytes[0] = 'M'.code.toByte()
        bytes[1] = 'Z'.code.toByte()
        buf.putInt(0x3C, 0x80)

        // PE Signature "PE\0\0"
        bytes[0x80] = 'P'.code.toByte()
        bytes[0x81] = 'E'.code.toByte()

        // COFF Header at 0x84: Machine = x64 (0x8664), Sections = 1, OptionalHeaderSize = 0xF0
        buf.putShort(0x84, 0x8664.toShort())
        buf.putShort(0x86, 1)
        buf.putShort(0x94, 0xF0)
        buf.putShort(0x96, 0x0022) // Executable + Large Address Aware

        // Optional Header at 0x98: Magic = PE32+ (0x020B), Subsystem = Windows GUI (2)
        buf.putShort(0x98, 0x020B)
        buf.putInt(0x98 + 16, 0x1000)
        buf.putLong(0x98 + 24, 0x140000000L)
        buf.putShort(0x98 + 68, 2)

        val result = PeBinaryParser.parseBytes("game64.exe", bytes.size.toLong(), bytes)
        assertTrue(result.isValidPe)
        assertEquals("x64 (64-bit)", result.architecture)
        assertEquals("Windows GUI", result.subsystem)
        assertTrue(result.isLargeAddressAware)
        assertFalse(result.isDll)
    }

    @Test
    fun generatesBox64ConfigWithAffinityCoreCount() {
        val container = ContainerEntity(
            id = 1L,
            name = "TestRig",
            cpuAffinityMask = "F0",
            box64BigBlock = 3,
            box64FastNan = true
        )
        val conf = WinePrefixManager.buildBox64Config(container)
        assertTrue(conf.contains("BOX64_DYNAREC=1"))
        assertTrue(conf.contains("BOX64_DYNAREC_BIGBLOCK=3"))
        assertTrue(conf.contains("BOX64_MAXCPU=4"))
    }
}
