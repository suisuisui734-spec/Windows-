package com.example.emu

/**
 * Pure-Kotlin 32-bit IA-32 (x86) fetch-decode-execute CPU interpreter.
 * Executes PE32 machine code directly and traps synthetic IAT Win32 API calls
 * at THUNK_BASE..THUNK_END.
 */
class X86CpuEngine(
    val memory: VirtualMemory,
    private val onWin32Syscall: (thunkAddr: Int) -> Unit,
    private val onInterrupt: (intNo: Int) -> Unit = {}
) {
    companion object {
        const val EAX = 0
        const val ECX = 1
        const val EDX = 2
        const val EBX = 3
        const val ESP = 4
        const val EBP = 5
        const val ESI = 6
        const val EDI = 7

        const val CF = 0x0001
        const val PF = 0x0004
        const val AF = 0x0010
        const val ZF = 0x0040
        const val SF = 0x0080
        const val DF = 0x0400
        const val OF = 0x0800

        const val THUNK_BASE = 0x7F000000
        const val THUNK_END = 0x7F010000
    }

    val regs = IntArray(8)
    var eip: Int = 0
    var eflags: Int = 0x00000202
    var halted: Boolean = false
    var exitCode: Int = 0
    var faultReason: String? = null
    var instructionsExecuted: Long = 0L
        private set
    var fsBase: Int = 0x7FFDF000
    private val fpuStack = DoubleArray(8)
    private var fpuTop = 0
    private var fpuStatusWord = 0
    private var fpuControlWord = 0x037F
    private var useFsSegment = false
    private val recentEips = IntArray(8)
    private var recentPos = 0

    fun reset(entryPoint: Int, stackTop: Int) {
        regs.fill(0)
        regs[ESP] = stackTop
        eip = entryPoint
        eflags = 0x00000202
        halted = false
        exitCode = 0
        faultReason = null
        instructionsExecuted = 0L
        fpuStack.fill(0.0)
        fpuTop = 0
        fpuStatusWord = 0
        fpuControlWord = 0x037F
        useFsSegment = false
        recentEips.fill(0)
        recentPos = 0
    }

    fun push32(value: Int) {
        regs[ESP] -= 4
        memory.write32(regs[ESP], value)
    }

    fun pop32(): Int {
        val v = memory.read32(regs[ESP])
        regs[ESP] += 4
        return v
    }

    private fun fetch8(): Int {
        val v = memory.read8(eip)
        eip += 1
        return v
    }

    private fun fetch8Signed(): Int = fetch8().toByte().toInt()

    private fun fetch16(): Int {
        val v = memory.read16(eip)
        eip += 2
        return v
    }

    private fun fetch32(): Int {
        val v = memory.read32(eip)
        eip += 4
        return v
    }

    private fun getReg8(idx: Int): Int {
        val r = regs[idx and 3]
        return if (idx < 4) (r and 0xFF) else ((r ushr 8) and 0xFF)
    }

    private fun setReg8(idx: Int, value: Int) {
        val regIdx = idx and 3
        val v = value and 0xFF
        regs[regIdx] = if (idx < 4) {
            (regs[regIdx] and 0xFFFFFF00.toInt()) or v
        } else {
            (regs[regIdx] and 0xFFFF00FF.toInt()) or (v shl 8)
        }
    }

    private fun getReg16(idx: Int): Int = regs[idx] and 0xFFFF

    private fun setReg16(idx: Int, value: Int) {
        regs[idx] = (regs[idx] and 0xFFFF0000.toInt()) or (value and 0xFFFF)
    }

    fun stepBatch(maxInstructions: Int): Int {
        var executed = 0
        while (executed < maxInstructions && !halted) {
            recentEips[recentPos and 7] = eip
            recentPos++
            if (eip in THUNK_BASE until THUNK_END) {
                onWin32Syscall(eip)
                executed++
                instructionsExecuted++
                continue
            }
            stepOne()
            executed++
            instructionsExecuted++
        }
        return executed
    }

    private fun stepOne() {
        var opSize16 = false
        var repMode = 0 // 0=none, 1=REP/REPE, 2=REPNE
        useFsSegment = false
        var opcode = fetch8()

        while (opcode == 0x66 || opcode == 0x67 || opcode == 0xF2 || opcode == 0xF3 ||
            opcode == 0x2E || opcode == 0x3E || opcode == 0x26 || opcode == 0x64 || opcode == 0x65 ||
            opcode == 0xF0
        ) {
            when (opcode) {
                0x66 -> opSize16 = true
                0x64 -> useFsSegment = true
                0xF3 -> repMode = 1
                0xF2 -> repMode = 2
            }
            opcode = fetch8()
        }

        when (opcode) {
            0x00 -> aluRmReg8(0)
            0x01 -> aluRmReg(0, opSize16)
            0x02 -> aluRegRm8(0)
            0x03 -> aluRegRm(0, opSize16)
            0x04 -> setReg8(EAX, add8(getReg8(EAX), fetch8(), false))
            0x05 -> aluAccImm(0, opSize16)

            0x08 -> aluRmReg8(1)
            0x09 -> aluRmReg(1, opSize16)
            0x0A -> aluRegRm8(1)
            0x0B -> aluRegRm(1, opSize16)
            0x0C -> setReg8(EAX, logic8(1, getReg8(EAX), fetch8()))
            0x0D -> aluAccImm(1, opSize16)

            0x0F -> execTwoByte(opSize16)

            0x10 -> aluRmReg8(2)
            0x11 -> aluRmReg(2, opSize16)
            0x12 -> aluRegRm8(2)
            0x13 -> aluRegRm(2, opSize16)
            0x14 -> setReg8(EAX, add8(getReg8(EAX), fetch8(), true))
            0x15 -> aluAccImm(2, opSize16)

            0x18 -> aluRmReg8(3)
            0x19 -> aluRmReg(3, opSize16)
            0x1A -> aluRegRm8(3)
            0x1B -> aluRegRm(3, opSize16)
            0x1C -> setReg8(EAX, sub8(getReg8(EAX), fetch8(), true))
            0x1D -> aluAccImm(3, opSize16)

            0x20 -> aluRmReg8(4)
            0x21 -> aluRmReg(4, opSize16)
            0x22 -> aluRegRm8(4)
            0x23 -> aluRegRm(4, opSize16)
            0x24 -> setReg8(EAX, logic8(4, getReg8(EAX), fetch8()))
            0x25 -> aluAccImm(4, opSize16)

            0x28 -> aluRmReg8(5)
            0x29 -> aluRmReg(5, opSize16)
            0x2A -> aluRegRm8(5)
            0x2B -> aluRegRm(5, opSize16)
            0x2C -> setReg8(EAX, sub8(getReg8(EAX), fetch8(), false))
            0x2D -> aluAccImm(5, opSize16)

            0x30 -> aluRmReg8(6)
            0x31 -> aluRmReg(6, opSize16)
            0x32 -> aluRegRm8(6)
            0x33 -> aluRegRm(6, opSize16)
            0x34 -> setReg8(EAX, logic8(6, getReg8(EAX), fetch8()))
            0x35 -> aluAccImm(6, opSize16)

            0x38 -> aluRmReg8(7)
            0x39 -> aluRmReg(7, opSize16)
            0x3A -> aluRegRm8(7)
            0x3B -> aluRegRm(7, opSize16)
            0x3C -> sub8(getReg8(EAX), fetch8(), false)
            0x3D -> aluAccImm(7, opSize16)

            in 0x40..0x47 -> {
                val r = opcode and 7
                if (opSize16) setReg16(r, inc16(getReg16(r))) else regs[r] = inc32(regs[r])
            }
            in 0x48..0x4F -> {
                val r = opcode and 7
                if (opSize16) setReg16(r, dec16(getReg16(r))) else regs[r] = dec32(regs[r])
            }
            in 0x50..0x57 -> push32(regs[opcode and 7])
            in 0x58..0x5F -> regs[opcode and 7] = pop32()

            0x60 -> {
                val oldEsp = regs[ESP]
                for (i in 0..7) push32(if (i == ESP) oldEsp else regs[i])
            }
            0x61 -> {
                for (i in 7 downTo 0) {
                    val v = pop32()
                    if (i != ESP) regs[i] = v
                }
            }
            0x68 -> push32(fetch32())
            0x6A -> push32(fetch8Signed())

            0x69, 0x6B -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val v = readRm32(modrm)
                val imm = if (opcode == 0x69) fetch32() else fetch8Signed()
                val res = v.toLong() * imm.toLong()
                regs[reg] = res.toInt()
                val overflow = res != res.toInt().toLong()
                setFlag(CF, overflow)
                setFlag(OF, overflow)
            }

            in 0x70..0x7F -> {
                val rel = fetch8Signed()
                if (evalCond(opcode and 0x0F)) eip += rel
            }

            0x80, 0x82 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val dst = readLoc8(loc)
                val imm = fetch8()
                val res = alu8(subOp, dst, imm)
                if (subOp != 7) writeLoc8(loc, res)
            }
            0x81 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                if (opSize16) {
                    val dst = readLoc16(loc)
                    val imm = fetch16()
                    val res = alu16(subOp, dst, imm)
                    if (subOp != 7) writeLoc16(loc, res)
                } else {
                    val dst = readLoc32(loc)
                    val imm = fetch32()
                    val res = alu32(subOp, dst, imm)
                    if (subOp != 7) writeLoc32(loc, res)
                }
            }
            0x83 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                if (opSize16) {
                    val dst = readLoc16(loc)
                    val imm = fetch8Signed() and 0xFFFF
                    val res = alu16(subOp, dst, imm)
                    if (subOp != 7) writeLoc16(loc, res)
                } else {
                    val dst = readLoc32(loc)
                    val imm = fetch8Signed()
                    val res = alu32(subOp, dst, imm)
                    if (subOp != 7) writeLoc32(loc, res)
                }
            }

            0x84 -> {
                val modrm = fetch8()
                logic8(4, readRm8(modrm), getReg8((modrm ushr 3) and 7))
            }
            0x85 -> {
                val modrm = fetch8()
                if (opSize16) {
                    logic16(4, readRm16(modrm), getReg16((modrm ushr 3) and 7))
                } else {
                    logic32(4, readRm32(modrm), regs[(modrm ushr 3) and 7])
                }
            }
            0x86 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val a = readLoc8(loc)
                val b = getReg8(reg)
                writeLoc8(loc, b)
                setReg8(reg, a)
            }
            0x87 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val a = readLoc32(loc)
                val b = regs[reg]
                writeLoc32(loc, b)
                regs[reg] = a
            }
            0x88 -> {
                val modrm = fetch8()
                writeRm8(modrm, getReg8((modrm ushr 3) and 7))
            }
            0x89 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                if (opSize16) writeRm16(modrm, getReg16(reg)) else writeRm32(modrm, regs[reg])
            }
            0x8A -> {
                val modrm = fetch8()
                setReg8((modrm ushr 3) and 7, readRm8(modrm))
            }
            0x8B -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                if (opSize16) setReg16(reg, readRm16(modrm)) else regs[reg] = readRm32(modrm)
            }
            0x8D -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                if (!loc.isReg) regs[reg] = loc.addr
            }
            0x8F -> {
                val modrm = fetch8()
                val v = pop32()
                writeRm32(modrm, v)
            }

            0x90 -> {} // NOP
            in 0x91..0x97 -> {
                val r = opcode and 7
                val tmp = regs[EAX]
                regs[EAX] = regs[r]
                regs[r] = tmp
            }
            0x98 -> {
                if (opSize16) setReg16(EAX, getReg8(EAX).toByte().toInt())
                else regs[EAX] = getReg16(EAX).toShort().toInt()
            }
            0x99 -> regs[EDX] = if (regs[EAX] < 0) -1 else 0
            0x9B -> {} // FWAIT / WAIT
            0x9C -> push32(eflags)
            0x9D -> eflags = pop32()

            0xA0 -> setReg8(EAX, memory.read8(applyFs(fetch32())))
            0xA1 -> {
                val addr = applyFs(fetch32())
                if (opSize16) setReg16(EAX, memory.read16(addr)) else regs[EAX] = memory.read32(addr)
            }
            0xA2 -> memory.write8(applyFs(fetch32()), getReg8(EAX))
            0xA3 -> {
                val addr = applyFs(fetch32())
                if (opSize16) memory.write16(addr, getReg16(EAX)) else memory.write32(addr, regs[EAX])
            }

            0xA4 -> execStringMove(1, repMode)
            0xA5 -> execStringMove(if (opSize16) 2 else 4, repMode)
            0xA6 -> execStringCmp(1, repMode)
            0xA7 -> execStringCmp(if (opSize16) 2 else 4, repMode)
            0xA8 -> logic8(4, getReg8(EAX), fetch8())
            0xA9 -> {
                if (opSize16) logic16(4, getReg16(EAX), fetch16())
                else logic32(4, regs[EAX], fetch32())
            }
            0xAA -> execStringStore(1, repMode)
            0xAB -> execStringStore(if (opSize16) 2 else 4, repMode)
            0xAC -> execStringLoad(1, repMode)
            0xAD -> execStringLoad(if (opSize16) 2 else 4, repMode)
            0xAE -> execStringScan(1, repMode)
            0xAF -> execStringScan(if (opSize16) 2 else 4, repMode)

            in 0xB0..0xB7 -> setReg8(opcode and 7, fetch8())
            in 0xB8..0xBF -> {
                val r = opcode and 7
                if (opSize16) setReg16(r, fetch16()) else regs[r] = fetch32()
            }

            0xC0 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val count = fetch8() and 0x1F
                writeLoc8(loc, shift8(subOp, readLoc8(loc), count))
            }
            0xC1 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val count = fetch8() and 0x1F
                writeLoc32(loc, shift32(subOp, readLoc32(loc), count))
            }
            0xC2 -> {
                val imm = fetch16()
                val retAddr = pop32()
                regs[ESP] += imm
                eip = retAddr
            }
            0xC3 -> eip = pop32()
            0xC6 -> {
                val modrm = fetch8()
                val loc = decodeRm(modrm)
                writeLoc8(loc, fetch8())
            }
            0xC7 -> {
                val modrm = fetch8()
                val loc = decodeRm(modrm)
                if (opSize16) writeLoc16(loc, fetch16()) else writeLoc32(loc, fetch32())
            }
            0xC8 -> {
                val frameSize = fetch16()
                val nesting = fetch8() and 0x1F
                push32(regs[EBP])
                val frameTemp = regs[ESP]
                if (nesting > 0) {
                    for (i in 1 until nesting) {
                        regs[EBP] -= 4
                        push32(memory.read32(regs[EBP]))
                    }
                    push32(frameTemp)
                }
                regs[EBP] = frameTemp
                regs[ESP] -= frameSize
            }
            0xC9 -> {
                regs[ESP] = regs[EBP]
                regs[EBP] = pop32()
            }
            0xCC -> onInterrupt(3)
            0xCD -> onInterrupt(fetch8())

            0xD0 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                writeLoc8(loc, shift8(subOp, readLoc8(loc), 1))
            }
            0xD1 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                writeLoc32(loc, shift32(subOp, readLoc32(loc), 1))
            }
            0xD2 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                writeLoc8(loc, shift8(subOp, readLoc8(loc), getReg8(ECX) and 0x1F))
            }
            0xD3 -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                writeLoc32(loc, shift32(subOp, readLoc32(loc), getReg8(ECX) and 0x1F))
            }
            in 0xD8..0xDF -> execX87Fpu(opcode)

            0xE0 -> {
                val rel = fetch8Signed()
                regs[ECX] -= 1
                if (regs[ECX] != 0 && (eflags and ZF) == 0) eip += rel
            }
            0xE1 -> {
                val rel = fetch8Signed()
                regs[ECX] -= 1
                if (regs[ECX] != 0 && (eflags and ZF) != 0) eip += rel
            }
            0xE2 -> {
                val rel = fetch8Signed()
                regs[ECX] -= 1
                if (regs[ECX] != 0) eip += rel
            }
            0xE8 -> {
                val rel = fetch32()
                push32(eip)
                eip += rel
            }
            0xE9 -> {
                val rel = fetch32()
                eip += rel
            }
            0xEB -> {
                val rel = fetch8Signed()
                eip += rel
            }

            0xF4 -> halted = true
            0xF5 -> setFlag(CF, (eflags and CF) == 0)
            0xF6 -> execGroup3_8()
            0xF7 -> execGroup3_32(opSize16)
            0xF8 -> setFlag(CF, false)
            0xF9 -> setFlag(CF, true)
            0xFC -> setFlag(DF, false)
            0xFD -> setFlag(DF, true)
            0xFE -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val v = readLoc8(loc)
                writeLoc8(loc, if (subOp == 0) inc8(v) else dec8(v))
            }
            0xFF -> execGroup5(opSize16)

            else -> {
                halted = true
                faultReason = "Opcode tidak dikenal: 0x${opcode.toString(16).uppercase()} di EIP=0x${(eip - 1).toUInt().toString(16).uppercase()}"
            }
        }
    }

    private fun execTwoByte(opSize16: Boolean) {
        val op2 = fetch8()
        when (op2) {
            0x0D, 0x1F -> {
                val modrm = fetch8()
                decodeRm(modrm) // multi-byte NOP
            }
            0x31 -> {
                // RDTSC
                val tsc = System.nanoTime()
                regs[EAX] = tsc.toInt()
                regs[EDX] = (tsc ushr 32).toInt()
            }
            in 0x40..0x4F -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val src = readRm32(modrm)
                if (evalCond(op2 and 0x0F)) regs[reg] = src
            }
            in 0x80..0x8F -> {
                val rel = fetch32()
                if (evalCond(op2 and 0x0F)) eip += rel
            }
            in 0x90..0x9F -> {
                val modrm = fetch8()
                writeRm8(modrm, if (evalCond(op2 and 0x0F)) 1 else 0)
            }
            0xA2 -> {
                // CPUID
                when (regs[EAX]) {
                    0 -> {
                        regs[EAX] = 1
                        regs[EBX] = 0x756E6547 // "Genu"
                        regs[EDX] = 0x49656E69 // "ineI"
                        regs[ECX] = 0x6C65746E // "ntel"
                    }
                    else -> {
                        regs[EAX] = 0x000006F1
                        regs[EBX] = 0x00010800
                        regs[ECX] = 0x00000201
                        regs[EDX] = 0x07808101 // FPU | TSC | CMOV | MMX | FXSR
                    }
                }
            }
            0xA3 -> execBitTest(0, false)
            0xAB -> execBitTest(4, false)
            0xB3 -> execBitTest(6, false)
            0xBB -> execBitTest(7, false)
            0xBA -> {
                val modrm = fetch8()
                val subOp = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val bit = fetch8() and 31
                val v = readLoc32(loc)
                val mask = 1 shl bit
                setFlag(CF, (v and mask) != 0)
                when (subOp) {
                    5 -> writeLoc32(loc, v or mask)
                    6 -> writeLoc32(loc, v and mask.inv())
                    7 -> writeLoc32(loc, v xor mask)
                }
            }
            0xA4, 0xA5 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val count = (if (op2 == 0xA4) fetch8() else getReg8(ECX)) and 0x1F
                if (count > 0) {
                    val dst = readLoc32(loc).toLong() and 0xFFFFFFFFL
                    val src = regs[reg].toLong() and 0xFFFFFFFFL
                    val res = ((dst shl count) or (src ushr (32 - count))).toInt()
                    setFlag(CF, ((dst ushr (32 - count)) and 1L) != 0L)
                    writeLoc32(loc, res)
                    setSzp32(res)
                }
            }
            0xAC, 0xAD -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val count = (if (op2 == 0xAC) fetch8() else getReg8(ECX)) and 0x1F
                if (count > 0) {
                    val dst = readLoc32(loc).toLong() and 0xFFFFFFFFL
                    val src = regs[reg].toLong() and 0xFFFFFFFFL
                    val res = ((dst ushr count) or (src shl (32 - count))).toInt()
                    setFlag(CF, ((dst ushr (count - 1)) and 1L) != 0L)
                    writeLoc32(loc, res)
                    setSzp32(res)
                }
            }
            0xAF -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val res = regs[reg].toLong() * readRm32(modrm).toLong()
                regs[reg] = res.toInt()
                val ov = res != res.toInt().toLong()
                setFlag(CF, ov)
                setFlag(OF, ov)
            }
            0xB0 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val cur = readLoc8(loc)
                val al = getReg8(EAX)
                sub8(al, cur, false)
                if (al == cur) writeLoc8(loc, getReg8(reg)) else setReg8(EAX, cur)
            }
            0xB1 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val cur = readLoc32(loc)
                val eax = regs[EAX]
                sub32(eax, cur, false)
                if (eax == cur) writeLoc32(loc, regs[reg]) else regs[EAX] = cur
            }
            0xB6 -> {
                val modrm = fetch8()
                regs[(modrm ushr 3) and 7] = readRm8(modrm) and 0xFF
            }
            0xB7 -> {
                val modrm = fetch8()
                regs[(modrm ushr 3) and 7] = readRm16(modrm) and 0xFFFF
            }
            0xBC -> {
                val modrm = fetch8()
                val v = readRm32(modrm)
                setFlag(ZF, v == 0)
                if (v != 0) regs[(modrm ushr 3) and 7] = Integer.numberOfTrailingZeros(v)
            }
            0xBD -> {
                val modrm = fetch8()
                val v = readRm32(modrm)
                setFlag(ZF, v == 0)
                if (v != 0) regs[(modrm ushr 3) and 7] = 31 - Integer.numberOfLeadingZeros(v)
            }
            0xBE -> {
                val modrm = fetch8()
                regs[(modrm ushr 3) and 7] = readRm8(modrm).toByte().toInt()
            }
            0xBF -> {
                val modrm = fetch8()
                regs[(modrm ushr 3) and 7] = readRm16(modrm).toShort().toInt()
            }
            0xC0 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val dst = readLoc8(loc)
                val src = getReg8(reg)
                setReg8(reg, dst)
                writeLoc8(loc, add8(dst, src, false))
            }
            0xC1 -> {
                val modrm = fetch8()
                val reg = (modrm ushr 3) and 7
                val loc = decodeRm(modrm)
                val dst = readLoc32(loc)
                val src = regs[reg]
                regs[reg] = dst
                writeLoc32(loc, add32(dst, src, false))
            }
            in 0xC8..0xCF -> {
                val r = op2 and 7
                regs[r] = Integer.reverseBytes(regs[r])
            }
            else -> {
                halted = true
                faultReason = "Opcode 0F ${op2.toString(16).uppercase()} belum didukung di EIP=0x${eip.toUInt().toString(16).uppercase()}"
            }
        }
    }

    private fun execBitTest(subOp: Int, unused: Boolean) {
        val modrm = fetch8()
        val reg = (modrm ushr 3) and 7
        val loc = decodeRm(modrm)
        val bit = regs[reg] and 31
        val v = readLoc32(loc)
        val mask = 1 shl bit
        setFlag(CF, (v and mask) != 0)
        when (subOp) {
            4 -> writeLoc32(loc, v or mask)
            6 -> writeLoc32(loc, v and mask.inv())
            7 -> writeLoc32(loc, v xor mask)
        }
    }

    private fun execGroup3_8() {
        val modrm = fetch8()
        val subOp = (modrm ushr 3) and 7
        val loc = decodeRm(modrm)
        val v = readLoc8(loc)
        when (subOp) {
            0, 1 -> logic8(4, v, fetch8())
            2 -> writeLoc8(loc, v.inv() and 0xFF)
            3 -> writeLoc8(loc, sub8(0, v, false))
            4 -> {
                val res = getReg8(EAX) * v
                setReg16(EAX, res)
                val hi = (res ushr 8) != 0
                setFlag(CF, hi); setFlag(OF, hi)
            }
            5 -> {
                val res = getReg8(EAX).toByte().toInt() * v.toByte().toInt()
                setReg16(EAX, res)
                val ov = res != res.toByte().toInt()
                setFlag(CF, ov); setFlag(OF, ov)
            }
            6 -> if (v != 0) {
                val ax = getReg16(EAX)
                setReg8(EAX, ax / v)
                setReg8(4, ax % v)
            }
            7 -> if (v != 0) {
                val ax = getReg16(EAX).toShort().toInt()
                val dv = v.toByte().toInt()
                setReg8(EAX, ax / dv)
                setReg8(4, ax % dv)
            }
        }
    }

    private fun execGroup3_32(opSize16: Boolean) {
        val modrm = fetch8()
        val subOp = (modrm ushr 3) and 7
        val loc = decodeRm(modrm)
        val v = readLoc32(loc)
        when (subOp) {
            0, 1 -> {
                if (opSize16) logic16(4, readLoc16(loc), fetch16())
                else logic32(4, v, fetch32())
            }
            2 -> writeLoc32(loc, v.inv())
            3 -> writeLoc32(loc, sub32(0, v, false))
            4 -> {
                val res = (regs[EAX].toLong() and 0xFFFFFFFFL) * (v.toLong() and 0xFFFFFFFFL)
                regs[EAX] = res.toInt()
                regs[EDX] = (res ushr 32).toInt()
                val ov = regs[EDX] != 0
                setFlag(CF, ov); setFlag(OF, ov)
            }
            5 -> {
                val res = regs[EAX].toLong() * v.toLong()
                regs[EAX] = res.toInt()
                regs[EDX] = (res shr 32).toInt()
                val ov = res != res.toInt().toLong()
                setFlag(CF, ov); setFlag(OF, ov)
            }
            6 -> if (v != 0) {
                val dividend = ((regs[EDX].toLong() and 0xFFFFFFFFL) shl 32) or (regs[EAX].toLong() and 0xFFFFFFFFL)
                val divisor = v.toLong() and 0xFFFFFFFFL
                regs[EAX] = (dividend / divisor).toInt()
                regs[EDX] = (dividend % divisor).toInt()
            }
            7 -> if (v != 0) {
                val dividend = (regs[EDX].toLong() shl 32) or (regs[EAX].toLong() and 0xFFFFFFFFL)
                val divisor = v.toLong()
                regs[EAX] = (dividend / divisor).toInt()
                regs[EDX] = (dividend % divisor).toInt()
            }
        }
    }

    private fun execGroup5(opSize16: Boolean) {
        val modrm = fetch8()
        val subOp = (modrm ushr 3) and 7
        val loc = decodeRm(modrm)
        when (subOp) {
            0 -> writeLoc32(loc, inc32(readLoc32(loc)))
            1 -> writeLoc32(loc, dec32(readLoc32(loc)))
            2 -> {
                val target = readLoc32(loc)
                push32(eip)
                eip = target
            }
            4 -> eip = readLoc32(loc)
            6 -> push32(readLoc32(loc))
            else -> {
                halted = true
                val trace = (0 until 8).map { idx ->
                    val addr = recentEips[(recentPos - 8 + idx) and 7]
                    "0x${addr.toUInt().toString(16)}(${memory.read8(addr).toString(16)})"
                }.joinToString("->")
                faultReason = "Group5 subOp $subOp @ 0x${(eip - 2).toUInt().toString(16)} ESP=0x${regs[ESP].toUInt().toString(16)} trace=$trace"
            }
        }
    }

    private fun execStringMove(size: Int, repMode: Int) {
        val delta = if ((eflags and DF) != 0) -size else size
        val count = if (repMode == 0) 1 else regs[ECX]
        if (repMode != 0) regs[ECX] = 0
        for (i in 0 until count) {
            when (size) {
                1 -> memory.write8(regs[EDI], memory.read8(regs[ESI]))
                2 -> memory.write16(regs[EDI], memory.read16(regs[ESI]))
                4 -> memory.write32(regs[EDI], memory.read32(regs[ESI]))
            }
            regs[ESI] += delta
            regs[EDI] += delta
        }
    }

    private fun execStringStore(size: Int, repMode: Int) {
        val delta = if ((eflags and DF) != 0) -size else size
        val count = if (repMode == 0) 1 else regs[ECX]
        if (repMode != 0) regs[ECX] = 0
        val v = regs[EAX]
        for (i in 0 until count) {
            when (size) {
                1 -> memory.write8(regs[EDI], v)
                2 -> memory.write16(regs[EDI], v)
                4 -> memory.write32(regs[EDI], v)
            }
            regs[EDI] += delta
        }
    }

    private fun execStringLoad(size: Int, repMode: Int) {
        val delta = if ((eflags and DF) != 0) -size else size
        val count = if (repMode == 0) 1 else regs[ECX]
        if (repMode != 0) regs[ECX] = 0
        for (i in 0 until count) {
            when (size) {
                1 -> setReg8(EAX, memory.read8(regs[ESI]))
                2 -> setReg16(EAX, memory.read16(regs[ESI]))
                4 -> regs[EAX] = memory.read32(regs[ESI])
            }
            regs[ESI] += delta
        }
    }

    private fun execStringCmp(size: Int, repMode: Int) {
        val delta = if ((eflags and DF) != 0) -size else size
        if (repMode == 0) {
            compareMemStr(size)
            regs[ESI] += delta
            regs[EDI] += delta
            return
        }
        while (regs[ECX] != 0) {
            compareMemStr(size)
            regs[ESI] += delta
            regs[EDI] += delta
            regs[ECX] -= 1
            val zf = (eflags and ZF) != 0
            if (repMode == 1 && !zf) break
            if (repMode == 2 && zf) break
        }
    }

    private fun compareMemStr(size: Int) {
        when (size) {
            1 -> sub8(memory.read8(regs[ESI]), memory.read8(regs[EDI]), false)
            2 -> sub16(memory.read16(regs[ESI]), memory.read16(regs[EDI]), false)
            4 -> sub32(memory.read32(regs[ESI]), memory.read32(regs[EDI]), false)
        }
    }

    private fun execStringScan(size: Int, repMode: Int) {
        val delta = if ((eflags and DF) != 0) -size else size
        if (repMode == 0) {
            scanMemStr(size)
            regs[EDI] += delta
            return
        }
        while (regs[ECX] != 0) {
            scanMemStr(size)
            regs[EDI] += delta
            regs[ECX] -= 1
            val zf = (eflags and ZF) != 0
            if (repMode == 1 && !zf) break
            if (repMode == 2 && zf) break
        }
    }

    private fun scanMemStr(size: Int) {
        when (size) {
            1 -> sub8(getReg8(EAX), memory.read8(regs[EDI]), false)
            2 -> sub16(getReg16(EAX), memory.read16(regs[EDI]), false)
            4 -> sub32(regs[EAX], memory.read32(regs[EDI]), false)
        }
    }

    private fun applyFs(addr: Int): Int = if (useFsSegment) fsBase + addr else addr

    private fun fpuIndex(offset: Int): Int = (fpuTop + offset) and 7
    private fun fpuPush(v: Double) {
        fpuTop = (fpuTop - 1) and 7
        fpuStack[fpuTop] = v
    }
    private fun fpuPop(): Double {
        val v = fpuStack[fpuTop]
        fpuTop = (fpuTop + 1) and 7
        return v
    }
    private fun fpuCompare(a: Double, b: Double) {
        fpuStatusWord = fpuStatusWord and 0x4500.inv()
        when {
            a.isNaN() || b.isNaN() -> fpuStatusWord = fpuStatusWord or 0x4500
            a < b -> fpuStatusWord = fpuStatusWord or 0x0100
            a == b -> fpuStatusWord = fpuStatusWord or 0x4000
        }
    }

    private fun execX87Fpu(opcode: Int) {
        val modrm = fetch8()
        val mod = (modrm ushr 6) and 3
        val regOp = (modrm ushr 3) and 7
        val rm = modrm and 7

        if (mod != 3) {
            val addr = decodeRm(modrm).addr
            when (opcode) {
                0xD8 -> {
                    val f = Float.fromBits(memory.read32(addr)).toDouble()
                    val st0 = fpuStack[fpuTop]
                    when (regOp) {
                        0 -> fpuStack[fpuTop] = st0 + f
                        1 -> fpuStack[fpuTop] = st0 * f
                        2 -> fpuCompare(st0, f)
                        3 -> { fpuCompare(st0, f); fpuPop() }
                        4 -> fpuStack[fpuTop] = st0 - f
                        5 -> fpuStack[fpuTop] = f - st0
                        6 -> fpuStack[fpuTop] = st0 / f
                        7 -> fpuStack[fpuTop] = f / st0
                    }
                }
                0xD9 -> when (regOp) {
                    0 -> fpuPush(Float.fromBits(memory.read32(addr)).toDouble())
                    2 -> memory.write32(addr, fpuStack[fpuTop].toFloat().toRawBits())
                    3 -> memory.write32(addr, fpuPop().toFloat().toRawBits())
                    5 -> fpuControlWord = memory.read16(addr)
                    7 -> memory.write16(addr, fpuControlWord)
                }
                0xDA -> {
                    val iv = memory.read32(addr).toDouble()
                    val st0 = fpuStack[fpuTop]
                    when (regOp) {
                        0 -> fpuStack[fpuTop] = st0 + iv
                        1 -> fpuStack[fpuTop] = st0 * iv
                        2 -> fpuCompare(st0, iv)
                        3 -> { fpuCompare(st0, iv); fpuPop() }
                        4 -> fpuStack[fpuTop] = st0 - iv
                        5 -> fpuStack[fpuTop] = iv - st0
                        6 -> fpuStack[fpuTop] = st0 / iv
                        7 -> fpuStack[fpuTop] = iv / st0
                    }
                }
                0xDB -> when (regOp) {
                    0 -> fpuPush(memory.read32(addr).toDouble())
                    2 -> memory.write32(addr, fpuStack[fpuTop].toInt())
                    3 -> memory.write32(addr, fpuPop().toInt())
                }
                0xDC -> {
                    val lo = memory.read32(addr).toLong() and 0xFFFFFFFFL
                    val hi = memory.read32(addr + 4).toLong()
                    val d = Double.fromBits((hi shl 32) or lo)
                    val st0 = fpuStack[fpuTop]
                    when (regOp) {
                        0 -> fpuStack[fpuTop] = st0 + d
                        1 -> fpuStack[fpuTop] = st0 * d
                        2 -> fpuCompare(st0, d)
                        3 -> { fpuCompare(st0, d); fpuPop() }
                        4 -> fpuStack[fpuTop] = st0 - d
                        5 -> fpuStack[fpuTop] = d - st0
                        6 -> fpuStack[fpuTop] = st0 / d
                        7 -> fpuStack[fpuTop] = d / st0
                    }
                }
                0xDD -> when (regOp) {
                    0 -> {
                        val lo = memory.read32(addr).toLong() and 0xFFFFFFFFL
                        val hi = memory.read32(addr + 4).toLong()
                        fpuPush(Double.fromBits((hi shl 32) or lo))
                    }
                    2 -> {
                        val bits = fpuStack[fpuTop].toRawBits()
                        memory.write32(addr, bits.toInt())
                        memory.write32(addr + 4, (bits ushr 32).toInt())
                    }
                    3 -> {
                        val bits = fpuPop().toRawBits()
                        memory.write32(addr, bits.toInt())
                        memory.write32(addr + 4, (bits ushr 32).toInt())
                    }
                    7 -> memory.write16(addr, fpuStatusWord)
                }
                0xDF -> when (regOp) {
                    0 -> fpuPush(memory.read16(addr).toShort().toDouble())
                    2 -> memory.write16(addr, fpuStack[fpuTop].toInt())
                    3 -> memory.write16(addr, fpuPop().toInt())
                    5 -> {
                        val lo = memory.read32(addr).toLong() and 0xFFFFFFFFL
                        val hi = memory.read32(addr + 4).toLong()
                        fpuPush(((hi shl 32) or lo).toDouble())
                    }
                    7 -> {
                        val v = fpuPop().toLong()
                        memory.write32(addr, v.toInt())
                        memory.write32(addr + 4, (v ushr 32).toInt())
                    }
                }
            }
            return
        }

        // Register-register x87 forms (mod == 3)
        when (opcode) {
            0xD8 -> {
                val st0 = fpuStack[fpuTop]
                val sti = fpuStack[fpuIndex(rm)]
                when (regOp) {
                    0 -> fpuStack[fpuTop] = st0 + sti
                    1 -> fpuStack[fpuTop] = st0 * sti
                    2 -> fpuCompare(st0, sti)
                    3 -> { fpuCompare(st0, sti); fpuPop() }
                    4 -> fpuStack[fpuTop] = st0 - sti
                    5 -> fpuStack[fpuTop] = sti - st0
                    6 -> fpuStack[fpuTop] = st0 / sti
                    7 -> fpuStack[fpuTop] = sti / st0
                }
            }
            0xD9 -> when (modrm) {
                in 0xC0..0xC7 -> fpuPush(fpuStack[fpuIndex(rm)])
                in 0xC8..0xCF -> {
                    val idx = fpuIndex(rm)
                    val tmp = fpuStack[fpuTop]
                    fpuStack[fpuTop] = fpuStack[idx]
                    fpuStack[idx] = tmp
                }
                0xE0 -> fpuStack[fpuTop] = -fpuStack[fpuTop]
                0xE1 -> fpuStack[fpuTop] = kotlin.math.abs(fpuStack[fpuTop])
                0xE8 -> fpuPush(1.0)
                0xEB -> fpuPush(Math.PI)
                0xEE -> fpuPush(0.0)
                0xFA -> fpuStack[fpuTop] = kotlin.math.sqrt(fpuStack[fpuTop])
                0xFE -> fpuStack[fpuTop] = kotlin.math.sin(fpuStack[fpuTop])
                0xFF -> fpuStack[fpuTop] = kotlin.math.cos(fpuStack[fpuTop])
            }
            0xDB -> if (modrm == 0xE3) {
                fpuTop = 0; fpuStatusWord = 0; fpuControlWord = 0x037F
            }
            0xDC -> {
                val idx = fpuIndex(rm)
                val st0 = fpuStack[fpuTop]
                val sti = fpuStack[idx]
                when (regOp) {
                    0 -> fpuStack[idx] = sti + st0
                    1 -> fpuStack[idx] = sti * st0
                    4 -> fpuStack[idx] = st0 - sti
                    5 -> fpuStack[idx] = sti - st0
                    6 -> fpuStack[idx] = st0 / sti
                    7 -> fpuStack[idx] = sti / st0
                }
            }
            0xDD -> when (regOp) {
                2 -> fpuStack[fpuIndex(rm)] = fpuStack[fpuTop]
                3 -> { fpuStack[fpuIndex(rm)] = fpuStack[fpuTop]; fpuPop() }
            }
            0xDE -> {
                val idx = fpuIndex(rm)
                val st0 = fpuStack[fpuTop]
                val sti = fpuStack[idx]
                when (regOp) {
                    0 -> { fpuStack[idx] = sti + st0; fpuPop() }
                    1 -> { fpuStack[idx] = sti * st0; fpuPop() }
                    3 -> if (rm == 1) { fpuCompare(st0, sti); fpuPop(); fpuPop() }
                    4 -> { fpuStack[idx] = st0 - sti; fpuPop() }
                    5 -> { fpuStack[idx] = sti - st0; fpuPop() }
                    6 -> { fpuStack[idx] = st0 / sti; fpuPop() }
                    7 -> { fpuStack[idx] = sti / st0; fpuPop() }
                }
            }
            0xDF -> if (modrm == 0xE0) {
                setReg16(EAX, fpuStatusWord)
            }
        }
    }

    private data class RmLoc(val isReg: Boolean, val regOrAddr: Int) {
        val addr: Int get() = regOrAddr
    }

    private fun decodeRm(modrm: Int): RmLoc {
        val mod = (modrm ushr 6) and 3
        val rm = modrm and 7
        if (mod == 3) return RmLoc(true, rm)

        var sibDisp32 = false
        var addr = if (rm == 4) {
            val sib = fetch8()
            val scale = 1 shl ((sib ushr 6) and 3)
            val index = (sib ushr 3) and 7
            val base = sib and 7
            val baseVal = if (base == 5 && mod == 0) {
                sibDisp32 = true
                0
            } else {
                regs[base]
            }
            val idxVal = if (index == 4) 0 else regs[index] * scale
            baseVal + idxVal
        } else if (rm == 5 && mod == 0) {
            fetch32()
        } else {
            regs[rm]
        }

        if (sibDisp32) {
            addr += fetch32()
        } else if (mod == 1) {
            addr += fetch8Signed()
        } else if (mod == 2) {
            addr += fetch32()
        }
        return RmLoc(false, applyFs(addr))
    }

    private fun readLoc8(loc: RmLoc): Int = if (loc.isReg) getReg8(loc.regOrAddr) else memory.read8(loc.addr)
    private fun writeLoc8(loc: RmLoc, v: Int) {
        if (loc.isReg) setReg8(loc.regOrAddr, v) else memory.write8(loc.addr, v)
    }

    private fun readLoc16(loc: RmLoc): Int = if (loc.isReg) getReg16(loc.regOrAddr) else memory.read16(loc.addr)
    private fun writeLoc16(loc: RmLoc, v: Int) {
        if (loc.isReg) setReg16(loc.regOrAddr, v) else memory.write16(loc.addr, v)
    }

    private fun readLoc32(loc: RmLoc): Int = if (loc.isReg) regs[loc.regOrAddr] else memory.read32(loc.addr)
    private fun writeLoc32(loc: RmLoc, v: Int) {
        if (loc.isReg) regs[loc.regOrAddr] = v else memory.write32(loc.addr, v)
    }

    private fun readRm8(modrm: Int): Int = readLoc8(decodeRm(modrm))
    private fun writeRm8(modrm: Int, v: Int) = writeLoc8(decodeRm(modrm), v)
    private fun readRm16(modrm: Int): Int = readLoc16(decodeRm(modrm))
    private fun writeRm16(modrm: Int, v: Int) = writeLoc16(decodeRm(modrm), v)
    private fun readRm32(modrm: Int): Int = readLoc32(decodeRm(modrm))
    private fun writeRm32(modrm: Int, v: Int) = writeLoc32(decodeRm(modrm), v)

    private fun aluRmReg8(op: Int) {
        val modrm = fetch8()
        val loc = decodeRm(modrm)
        val res = alu8(op, readLoc8(loc), getReg8((modrm ushr 3) and 7))
        if (op != 7) writeLoc8(loc, res)
    }

    private fun aluRegRm8(op: Int) {
        val modrm = fetch8()
        val reg = (modrm ushr 3) and 7
        val res = alu8(op, getReg8(reg), readRm8(modrm))
        if (op != 7) setReg8(reg, res)
    }

    private fun aluRmReg(op: Int, opSize16: Boolean) {
        val modrm = fetch8()
        val reg = (modrm ushr 3) and 7
        val loc = decodeRm(modrm)
        if (opSize16) {
            val res = alu16(op, readLoc16(loc), getReg16(reg))
            if (op != 7) writeLoc16(loc, res)
        } else {
            val res = alu32(op, readLoc32(loc), regs[reg])
            if (op != 7) writeLoc32(loc, res)
        }
    }

    private fun aluRegRm(op: Int, opSize16: Boolean) {
        val modrm = fetch8()
        val reg = (modrm ushr 3) and 7
        if (opSize16) {
            val res = alu16(op, getReg16(reg), readRm16(modrm))
            if (op != 7) setReg16(reg, res)
        } else {
            val res = alu32(op, regs[reg], readRm32(modrm))
            if (op != 7) regs[reg] = res
        }
    }

    private fun aluAccImm(op: Int, opSize16: Boolean) {
        if (opSize16) {
            val res = alu16(op, getReg16(EAX), fetch16())
            if (op != 7) setReg16(EAX, res)
        } else {
            val res = alu32(op, regs[EAX], fetch32())
            if (op != 7) regs[EAX] = res
        }
    }

    private fun alu8(op: Int, a: Int, b: Int): Int = when (op) {
        0 -> add8(a, b, false)
        1 -> logic8(1, a, b)
        2 -> add8(a, b, true)
        3 -> sub8(a, b, true)
        4 -> logic8(4, a, b)
        5 -> sub8(a, b, false)
        6 -> logic8(6, a, b)
        else -> sub8(a, b, false)
    }

    private fun alu16(op: Int, a: Int, b: Int): Int = when (op) {
        0 -> add16(a, b, false)
        1 -> logic16(1, a, b)
        2 -> add16(a, b, true)
        3 -> sub16(a, b, true)
        4 -> logic16(4, a, b)
        5 -> sub16(a, b, false)
        6 -> logic16(6, a, b)
        else -> sub16(a, b, false)
    }

    private fun alu32(op: Int, a: Int, b: Int): Int = when (op) {
        0 -> add32(a, b, false)
        1 -> logic32(1, a, b)
        2 -> add32(a, b, true)
        3 -> sub32(a, b, true)
        4 -> logic32(4, a, b)
        5 -> sub32(a, b, false)
        6 -> logic32(6, a, b)
        else -> sub32(a, b, false)
    }

    private fun add8(a: Int, b: Int, withCarry: Boolean): Int {
        val c = if (withCarry && (eflags and CF) != 0) 1 else 0
        val sum = (a and 0xFF) + (b and 0xFF) + c
        val res = sum and 0xFF
        setFlag(CF, sum > 0xFF)
        setFlag(OF, (((a xor res) and (b xor res)) and 0x80) != 0)
        setSzp8(res)
        return res
    }

    private fun sub8(a: Int, b: Int, withBorrow: Boolean): Int {
        val c = if (withBorrow && (eflags and CF) != 0) 1 else 0
        val diff = (a and 0xFF) - (b and 0xFF) - c
        val res = diff and 0xFF
        setFlag(CF, diff < 0)
        setFlag(OF, (((a xor b) and (a xor res)) and 0x80) != 0)
        setSzp8(res)
        return res
    }

    private fun logic8(op: Int, a: Int, b: Int): Int {
        val res = when (op) {
            1 -> (a or b) and 0xFF
            4 -> (a and b) and 0xFF
            else -> (a xor b) and 0xFF
        }
        setFlag(CF, false); setFlag(OF, false)
        setSzp8(res)
        return res
    }

    private fun add16(a: Int, b: Int, withCarry: Boolean): Int {
        val c = if (withCarry && (eflags and CF) != 0) 1 else 0
        val sum = (a and 0xFFFF) + (b and 0xFFFF) + c
        val res = sum and 0xFFFF
        setFlag(CF, sum > 0xFFFF)
        setFlag(OF, (((a xor res) and (b xor res)) and 0x8000) != 0)
        setSzp16(res)
        return res
    }

    private fun sub16(a: Int, b: Int, withBorrow: Boolean): Int {
        val c = if (withBorrow && (eflags and CF) != 0) 1 else 0
        val diff = (a and 0xFFFF) - (b and 0xFFFF) - c
        val res = diff and 0xFFFF
        setFlag(CF, diff < 0)
        setFlag(OF, (((a xor b) and (a xor res)) and 0x8000) != 0)
        setSzp16(res)
        return res
    }

    private fun logic16(op: Int, a: Int, b: Int): Int {
        val res = when (op) {
            1 -> (a or b) and 0xFFFF
            4 -> (a and b) and 0xFFFF
            else -> (a xor b) and 0xFFFF
        }
        setFlag(CF, false); setFlag(OF, false)
        setSzp16(res)
        return res
    }

    private fun add32(a: Int, b: Int, withCarry: Boolean): Int {
        val c = if (withCarry && (eflags and CF) != 0) 1L else 0L
        val ua = a.toLong() and 0xFFFFFFFFL
        val ub = b.toLong() and 0xFFFFFFFFL
        val sum = ua + ub + c
        val res = sum.toInt()
        setFlag(CF, sum > 0xFFFFFFFFL)
        setFlag(OF, (((a xor res) and (b xor res)) and Int.MIN_VALUE) != 0)
        setSzp32(res)
        return res
    }

    private fun sub32(a: Int, b: Int, withBorrow: Boolean): Int {
        val c = if (withBorrow && (eflags and CF) != 0) 1L else 0L
        val ua = a.toLong() and 0xFFFFFFFFL
        val ub = b.toLong() and 0xFFFFFFFFL
        val diff = ua - ub - c
        val res = diff.toInt()
        setFlag(CF, diff < 0L)
        setFlag(OF, (((a xor b) and (a xor res)) and Int.MIN_VALUE) != 0)
        setSzp32(res)
        return res
    }

    private fun logic32(op: Int, a: Int, b: Int): Int {
        val res = when (op) {
            1 -> a or b
            4 -> a and b
            else -> a xor b
        }
        setFlag(CF, false); setFlag(OF, false)
        setSzp32(res)
        return res
    }

    private fun inc8(v: Int): Int {
        val res = (v + 1) and 0xFF
        setFlag(OF, v == 0x7F)
        setSzp8(res)
        return res
    }

    private fun dec8(v: Int): Int {
        val res = (v - 1) and 0xFF
        setFlag(OF, v == 0x80)
        setSzp8(res)
        return res
    }

    private fun inc16(v: Int): Int {
        val res = (v + 1) and 0xFFFF
        setFlag(OF, v == 0x7FFF)
        setSzp16(res)
        return res
    }

    private fun dec16(v: Int): Int {
        val res = (v - 1) and 0xFFFF
        setFlag(OF, v == 0x8000)
        setSzp16(res)
        return res
    }

    private fun inc32(v: Int): Int {
        val res = v + 1
        setFlag(OF, v == Int.MAX_VALUE)
        setSzp32(res)
        return res
    }

    private fun dec32(v: Int): Int {
        val res = v - 1
        setFlag(OF, v == Int.MIN_VALUE)
        setSzp32(res)
        return res
    }

    private fun shift8(op: Int, v: Int, count: Int): Int {
        if (count == 0) return v and 0xFF
        val val8 = v and 0xFF
        val res = when (op) {
            0 -> ((val8 shl (count and 7)) or (val8 ushr (8 - (count and 7)))) and 0xFF
            1 -> ((val8 ushr (count and 7)) or (val8 shl (8 - (count and 7)))) and 0xFF
            4, 6 -> {
                setFlag(CF, ((val8 shl (count - 1)) and 0x80) != 0)
                (val8 shl count) and 0xFF
            }
            5 -> {
                setFlag(CF, ((val8 ushr (count - 1)) and 1) != 0)
                (val8 ushr count) and 0xFF
            }
            7 -> {
                val signed = val8.toByte().toInt()
                setFlag(CF, ((signed shr (count - 1)) and 1) != 0)
                (signed shr count) and 0xFF
            }
            else -> val8
        }
        if (op >= 4) setSzp8(res)
        return res
    }

    private fun shift32(op: Int, v: Int, count: Int): Int {
        if (count == 0) return v
        val res = when (op) {
            0 -> (v shl count) or (v ushr (32 - count))
            1 -> (v ushr count) or (v shl (32 - count))
            4, 6 -> {
                setFlag(CF, ((v shl (count - 1)) and Int.MIN_VALUE) != 0)
                v shl count
            }
            5 -> {
                setFlag(CF, ((v ushr (count - 1)) and 1) != 0)
                v ushr count
            }
            7 -> {
                setFlag(CF, ((v shr (count - 1)) and 1) != 0)
                v shr count
            }
            else -> v
        }
        if (op >= 4) setSzp32(res)
        return res
    }

    private fun setSzp8(res: Int) {
        val v = res and 0xFF
        setFlag(ZF, v == 0)
        setFlag(SF, (v and 0x80) != 0)
        setFlag(PF, (Integer.bitCount(v) and 1) == 0)
    }

    private fun setSzp16(res: Int) {
        val v = res and 0xFFFF
        setFlag(ZF, v == 0)
        setFlag(SF, (v and 0x8000) != 0)
        setFlag(PF, (Integer.bitCount(v and 0xFF) and 1) == 0)
    }

    private fun setSzp32(res: Int) {
        setFlag(ZF, res == 0)
        setFlag(SF, res < 0)
        setFlag(PF, (Integer.bitCount(res and 0xFF) and 1) == 0)
    }

    private fun setFlag(mask: Int, on: Boolean) {
        eflags = if (on) eflags or mask else eflags and mask.inv()
    }

    private fun evalCond(code: Int): Boolean {
        val cf = (eflags and CF) != 0
        val zf = (eflags and ZF) != 0
        val sf = (eflags and SF) != 0
        val of = (eflags and OF) != 0
        val pf = (eflags and PF) != 0
        return when (code) {
            0x0 -> of
            0x1 -> !of
            0x2 -> cf
            0x3 -> !cf
            0x4 -> zf
            0x5 -> !zf
            0x6 -> cf || zf
            0x7 -> !cf && !zf
            0x8 -> sf
            0x9 -> !sf
            0xA -> pf
            0xB -> !pf
            0xC -> sf != of
            0xD -> sf == of
            0xE -> zf || (sf != of)
            0xF -> !zf && (sf == of)
            else -> false
        }
    }
}
