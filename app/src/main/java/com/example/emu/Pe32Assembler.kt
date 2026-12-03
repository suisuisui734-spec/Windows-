package com.example.emu

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real x86-32 (IA-32) assembler and PE32 (.exe) binary linker.
 * Generates standards-compliant Windows PE32 executables with .text, .rdata (IAT), and .data sections.
 */
class X86Assembler(private val textBaseVa: Int) {
    private val out = ByteArrayOutputStream()
    private val labels = HashMap<String, Int>()
    private val fixups = mutableListOf<Triple<Int, String, Boolean>>() // (offset, label, isRel8)
    private val iatFixups = mutableListOf<Pair<Int, String>>() // (offset, "DLL!Func")
    private val dataFixups = mutableListOf<Pair<Int, String>>() // (offset, dataLabel)

    val currentSize: Int get() = out.size()

    fun label(name: String) {
        labels[name] = out.size()
    }

    fun emit8(v: Int) = out.write(v and 0xFF)

    fun emit16(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    fun emit32(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    fun pushReg(r: Int) = emit8(0x50 + r)
    fun popReg(r: Int) = emit8(0x58 + r)
    fun pushImm32(v: Int) { emit8(0x68); emit32(v) }
    fun pushImm8(v: Int) { emit8(0x6A); emit8(v) }
    fun pushDataAddr(dataLabel: String) {
        emit8(0x68)
        dataFixups.add(out.size() to dataLabel)
        emit32(0)
    }

    fun movRegImm(r: Int, imm: Int) { emit8(0xB8 + r); emit32(imm) }
    fun movRegDataAddr(r: Int, dataLabel: String) {
        emit8(0xB8 + r)
        dataFixups.add(out.size() to dataLabel)
        emit32(0)
    }

    fun movRegReg(dst: Int, src: Int) { emit8(0x89); emit8(0xC0 or (src shl 3) or dst) }
    fun movRegMemDisp32(reg: Int, dataLabel: String) {
        emit8(0x8B); emit8((reg shl 3) or 5)
        dataFixups.add(out.size() to dataLabel)
        emit32(0)
    }
    fun movMemDisp32Reg(dataLabel: String, reg: Int) {
        emit8(0x89); emit8((reg shl 3) or 5)
        dataFixups.add(out.size() to dataLabel)
        emit32(0)
    }
    fun movMemDisp32Imm32(dataLabel: String, imm: Int) {
        emit8(0xC7); emit8(0x05)
        dataFixups.add(out.size() to dataLabel)
        emit32(0)
        emit32(imm)
    }

    // [base + idx*4]
    fun movRegBaseIdx4(reg: Int, baseReg: Int, idxReg: Int) {
        emit8(0x8B); emit8((reg shl 3) or 4)
        emit8((2 shl 6) or (idxReg shl 3) or baseReg)
    }
    fun movBaseIdx4Reg(baseReg: Int, idxReg: Int, reg: Int) {
        emit8(0x89); emit8((reg shl 3) or 4)
        emit8((2 shl 6) or (idxReg shl 3) or baseReg)
    }
    fun movBaseRegDisp8(dstReg: Int, baseReg: Int, disp8: Int) {
        emit8(0x8B); emit8(0x40 or (dstReg shl 3) or baseReg); emit8(disp8)
    }
    fun movMemBaseDisp8Reg(baseReg: Int, disp8: Int, srcReg: Int) {
        emit8(0x89); emit8(0x40 or (srcReg shl 3) or baseReg); emit8(disp8)
    }
    fun movMemBaseDisp8Imm32(baseReg: Int, disp8: Int, imm: Int) {
        emit8(0xC7); emit8(0x40 or baseReg); emit8(disp8); emit32(imm)
    }
    fun movMemEspDisp8Imm32(disp8: Int, imm: Int) {
        emit8(0xC7); emit8(0x44); emit8(0x24); emit8(disp8); emit32(imm)
    }
    fun movMemEspDisp8Reg(disp8: Int, reg: Int) {
        emit8(0x89); emit8(0x44 or (reg shl 3)); emit8(0x24); emit8(disp8)
    }
    fun leaRegEspDisp8(reg: Int, disp8: Int) {
        emit8(0x8D); emit8(0x44 or (reg shl 3)); emit8(0x24); emit8(disp8)
    }

    fun addRegImm32(r: Int, imm: Int) { emit8(0x81); emit8(0xC0 + r); emit32(imm) }
    fun subRegImm32(r: Int, imm: Int) { emit8(0x81); emit8(0xE8 + r); emit32(imm) }
    fun cmpRegImm32(r: Int, imm: Int) { emit8(0x81); emit8(0xF8 + r); emit32(imm) }
    fun addRegReg(dst: Int, src: Int) { emit8(0x01); emit8(0xC0 or (src shl 3) or dst) }
    fun subRegReg(dst: Int, src: Int) { emit8(0x29); emit8(0xC0 or (src shl 3) or dst) }
    fun cmpRegReg(a: Int, b: Int) { emit8(0x39); emit8(0xC0 or (b shl 3) or a) }
    fun xorRegReg(a: Int, b: Int) { emit8(0x31); emit8(0xC0 or (b shl 3) or a) }
    fun andRegImm32(r: Int, imm: Int) { emit8(0x81); emit8(0xE0 + r); emit32(imm) }
    fun orRegImm32(r: Int, imm: Int) { emit8(0x81); emit8(0xC8 + r); emit32(imm) }
    fun shlRegImm8(r: Int, c: Int) { emit8(0xC1); emit8(0xE0 + r); emit8(c) }
    fun shrRegImm8(r: Int, c: Int) { emit8(0xC1); emit8(0xE8 + r); emit8(c) }
    fun imulRegReg(dst: Int, src: Int) { emit8(0x0F); emit8(0xAF); emit8(0xC0 or (dst shl 3) or src) }
    fun testRegReg(a: Int, b: Int) { emit8(0x85); emit8(0xC0 or (b shl 3) or a) }
    fun incReg(r: Int) = emit8(0x40 + r)
    fun decReg(r: Int) = emit8(0x48 + r)
    fun negReg(r: Int) { emit8(0xF7); emit8(0xD8 + r) }

    fun jmp(label: String) { emit8(0xE9); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun je(label: String) { emit8(0x0F); emit8(0x84); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun jne(label: String) { emit8(0x0F); emit8(0x85); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun jl(label: String) { emit8(0x0F); emit8(0x8C); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun jge(label: String) { emit8(0x0F); emit8(0x8D); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun jle(label: String) { emit8(0x0F); emit8(0x8E); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun jg(label: String) { emit8(0x0F); emit8(0x8F); fixups.add(Triple(out.size(), label, false)); emit32(0) }

    fun call(label: String) { emit8(0xE8); fixups.add(Triple(out.size(), label, false)); emit32(0) }
    fun callApi(dllDotFunc: String) {
        emit8(0xFF); emit8(0x15)
        iatFixups.add(out.size() to dllDotFunc)
        emit32(0)
    }

    fun ret(popBytes: Int = 0) {
        if (popBytes == 0) emit8(0xC3)
        else { emit8(0xC2); emit16(popBytes) }
    }

    fun link(iatVaMap: Map<String, Int>, dataVaMap: Map<String, Int>): ByteArray {
        val bytes = out.toByteArray()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        for ((off, label, _) in fixups) {
            val targetOff = labels[label] ?: error("Unresolved label: $label")
            buf.putInt(off, targetOff - (off + 4))
        }
        for ((off, key) in iatFixups) {
            val va = iatVaMap[key] ?: error("Unresolved API: $key")
            buf.putInt(off, va)
        }
        for ((off, dLabel) in dataFixups) {
            val va = dataVaMap[dLabel] ?: error("Unresolved data label: $dLabel")
            buf.putInt(off, va)
        }
        return bytes
    }
}

class DataBuilder(private val dataBaseVa: Int) {
    private val out = ByteArrayOutputStream()
    private val offsets = HashMap<String, Int>()

    fun dword(name: String, initialValue: Int = 0): DataBuilder {
        align4()
        offsets[name] = out.size()
        writeInt(initialValue)
        return this
    }

    fun intArray(name: String, count: Int, initialValue: Int = 0): DataBuilder {
        align4()
        offsets[name] = out.size()
        repeat(count) { writeInt(initialValue) }
        return this
    }

    fun cString(name: String, text: String): DataBuilder {
        offsets[name] = out.size()
        out.write(text.toByteArray(Charsets.US_ASCII))
        out.write(0)
        return this
    }

    fun reserve(name: String, sizeBytes: Int): DataBuilder {
        align4()
        offsets[name] = out.size()
        repeat(sizeBytes) { out.write(0) }
        return this
    }

    private fun align4() {
        while (out.size() % 4 != 0) out.write(0)
    }

    private fun writeInt(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    fun vaMap(): Map<String, Int> = offsets.mapValues { dataBaseVa + it.value }
    fun toByteArray(): ByteArray = out.toByteArray()
}

object Pe32Linker {
    private const val IMAGE_BASE = 0x00400000
    private const val TEXT_RVA = 0x1000
    private const val RDATA_RVA = 0x5000
    private const val DATA_RVA = 0x8000

    fun buildExe(
        imports: Map<String, List<String>>, // "KERNEL32.dll" -> listOf("Sleep", "ExitProcess")
        assemble: (asm: X86Assembler, data: DataBuilder) -> Unit
    ): ByteArray {
        val textBaseVa = IMAGE_BASE + TEXT_RVA
        val dataBaseVa = IMAGE_BASE + DATA_RVA

        val asm = X86Assembler(textBaseVa)
        val data = DataBuilder(dataBaseVa)
        assemble(asm, data)

        // Build .rdata (Import Directory Table + ILT + IAT + Hints/Strings)
        val (rdataBytes, iatVaMap) = buildImportSection(imports)
        val textBytes = asm.link(iatVaMap, data.vaMap())
        val dataBytes = data.toByteArray()

        val textRawSize = alignUp(maxOf(textBytes.size, 0x200), 0x200)
        val rdataRawSize = alignUp(maxOf(rdataBytes.size, 0x200), 0x200)
        val dataRawSize = alignUp(maxOf(dataBytes.size, 0x200), 0x200)

        val headersRawSize = 0x400
        val textFileOff = headersRawSize
        val rdataFileOff = textFileOff + textRawSize
        val dataFileOff = rdataFileOff + rdataRawSize
        val totalFileSize = dataFileOff + dataRawSize

        val pe = ByteArray(totalFileSize)
        val buf = ByteBuffer.wrap(pe).order(ByteOrder.LITTLE_ENDIAN)

        // DOS Header
        pe[0] = 'M'.code.toByte()
        pe[1] = 'Z'.code.toByte()
        buf.putInt(0x3C, 0x80) // e_lfanew

        // PE Signature
        val peOff = 0x80
        pe[peOff] = 'P'.code.toByte()
        pe[peOff + 1] = 'E'.code.toByte()

        // COFF Header (20 bytes)
        val coff = peOff + 4
        buf.putShort(coff, 0x014C) // x86
        buf.putShort(coff + 2, 3) // 3 sections: .text, .rdata, .data
        buf.putShort(coff + 16, 0xE0) // SizeOfOptionalHeader
        buf.putShort(coff + 18, 0x0102) // Executable | 32-bit

        // Optional Header PE32 (224 bytes)
        val opt = coff + 20
        buf.putShort(opt, 0x010B) // PE32
        buf.putInt(opt + 16, TEXT_RVA) // AddressOfEntryPoint
        buf.putInt(opt + 20, TEXT_RVA) // BaseOfCode
        buf.putInt(opt + 24, RDATA_RVA) // BaseOfData
        buf.putInt(opt + 28, IMAGE_BASE) // ImageBase
        buf.putInt(opt + 32, 0x1000) // SectionAlignment
        buf.putInt(opt + 36, 0x200) // FileAlignment
        buf.putShort(opt + 40, 5) // MajorOSVersion
        buf.putShort(opt + 48, 5) // MajorSubsystemVersion
        buf.putInt(opt + 56, DATA_RVA + alignUp(maxOf(dataBytes.size, 0x1000), 0x1000)) // SizeOfImage
        buf.putInt(opt + 60, headersRawSize) // SizeOfHeaders
        buf.putShort(opt + 68, 2) // Subsystem: Windows GUI
        buf.putInt(opt + 72, 0x100000) // SizeOfStackReserve
        buf.putInt(opt + 76, 0x10000) // SizeOfStackCommit
        buf.putInt(opt + 80, 0x100000) // SizeOfHeapReserve
        buf.putInt(opt + 84, 0x10000) // SizeOfHeapCommit
        buf.putInt(opt + 92, 16) // NumberOfRvaAndSizes
        // DataDirectory[1]: Import Table
        buf.putInt(opt + 104, RDATA_RVA)
        buf.putInt(opt + 108, rdataBytes.size)

        // Section Headers (40 bytes each)
        val sec = opt + 0xE0
        writeSectionHeader(buf, sec, ".text", maxOf(textBytes.size, 0x1000), TEXT_RVA, textRawSize, textFileOff, 0x60000020)
        writeSectionHeader(buf, sec + 40, ".rdata", maxOf(rdataBytes.size, 0x1000), RDATA_RVA, rdataRawSize, rdataFileOff, 0x40000040)
        writeSectionHeader(buf, sec + 80, ".data", maxOf(dataBytes.size, 0x1000), DATA_RVA, dataRawSize, dataFileOff, 0xC0000040.toInt())

        System.arraycopy(textBytes, 0, pe, textFileOff, textBytes.size)
        System.arraycopy(rdataBytes, 0, pe, rdataFileOff, rdataBytes.size)
        System.arraycopy(dataBytes, 0, pe, dataFileOff, dataBytes.size)

        return pe
    }

    private fun writeSectionHeader(
        buf: ByteBuffer,
        offset: Int,
        name: String,
        virtualSize: Int,
        virtualAddr: Int,
        rawSize: Int,
        rawPtr: Int,
        characteristics: Int
    ) {
        val nameBytes = name.toByteArray(Charsets.US_ASCII)
        for (i in 0 until minOf(8, nameBytes.size)) {
            buf.put(offset + i, nameBytes[i])
        }
        buf.putInt(offset + 8, virtualSize)
        buf.putInt(offset + 12, virtualAddr)
        buf.putInt(offset + 16, rawSize)
        buf.putInt(offset + 20, rawPtr)
        buf.putInt(offset + 36, characteristics)
    }

    private fun buildImportSection(imports: Map<String, List<String>>): Pair<ByteArray, Map<String, Int>> {
        val dllList = imports.entries.toList()
        val idtSize = (dllList.size + 1) * 20
        val totalThunks = dllList.sumOf { it.value.size + 1 }
        val iltOffset = idtSize
        val iatOffset = iltOffset + totalThunks * 4
        var strCursor = iatOffset + totalThunks * 4

        val iatVaMap = HashMap<String, Int>()
        val stringsOut = ByteArrayOutputStream()

        fun allocString(s: String, withHint: Boolean): Int {
            val rva = RDATA_RVA + strCursor + stringsOut.size()
            if (withHint) {
                stringsOut.write(0)
                stringsOut.write(0)
            }
            stringsOut.write(s.toByteArray(Charsets.US_ASCII))
            stringsOut.write(0)
            if (stringsOut.size() % 2 != 0) stringsOut.write(0)
            return rva
        }

        val idtBuf = ByteArray(idtSize)
        val iltBuf = ByteArray(totalThunks * 4)
        val iatBuf = ByteArray(totalThunks * 4)
        val idtWrap = ByteBuffer.wrap(idtBuf).order(ByteOrder.LITTLE_ENDIAN)
        val iltWrap = ByteBuffer.wrap(iltBuf).order(ByteOrder.LITTLE_ENDIAN)
        val iatWrap = ByteBuffer.wrap(iatBuf).order(ByteOrder.LITTLE_ENDIAN)

        var thunkCursor = 0
        dllList.forEachIndexed { idx, (dllName, funcs) ->
            val dllNameRva = allocString(dllName, false)
            val thisIltRva = RDATA_RVA + iltOffset + thunkCursor * 4
            val thisIatRva = RDATA_RVA + iatOffset + thunkCursor * 4

            val descOff = idx * 20
            idtWrap.putInt(descOff, thisIltRva) // OriginalFirstThunk
            idtWrap.putInt(descOff + 12, dllNameRva) // Name RVA
            idtWrap.putInt(descOff + 16, thisIatRva) // FirstThunk

            funcs.forEach { fnName ->
                val hintNameRva = allocString(fnName, true)
                iltWrap.putInt(thunkCursor * 4, hintNameRva)
                iatWrap.putInt(thunkCursor * 4, hintNameRva)
                iatVaMap["$dllName!$fnName"] = IMAGE_BASE + RDATA_RVA + iatOffset + thunkCursor * 4
                thunkCursor++
            }
            thunkCursor++ // null terminator thunk
        }

        val strBytes = stringsOut.toByteArray()
        val full = ByteArray(strCursor + strBytes.size)
        System.arraycopy(idtBuf, 0, full, 0, idtBuf.size)
        System.arraycopy(iltBuf, 0, full, iltOffset, iltBuf.size)
        System.arraycopy(iatBuf, 0, full, iatOffset, iatBuf.size)
        System.arraycopy(strBytes, 0, full, strCursor, strBytes.size)

        return full to iatVaMap
    }

    private fun alignUp(v: Int, align: Int): Int = ((v + align - 1) / align) * align
}
