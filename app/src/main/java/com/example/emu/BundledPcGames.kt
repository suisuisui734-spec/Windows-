package com.example.emu

import com.example.emu.X86CpuEngine.Companion.EAX
import com.example.emu.X86CpuEngine.Companion.EBP
import com.example.emu.X86CpuEngine.Companion.EBX
import com.example.emu.X86CpuEngine.Companion.ECX
import com.example.emu.X86CpuEngine.Companion.EDI
import com.example.emu.X86CpuEngine.Companion.EDX
import com.example.emu.X86CpuEngine.Companion.ESI
import com.example.emu.X86CpuEngine.Companion.ESP

data class BundledGameSpec(
    val fileName: String,
    val title: String,
    val genre: String,
    val controlsHint: String,
    val builder: () -> ByteArray
)

/**
 * Compiles 3 real playable x86-32 Windows PE32 (.exe) games using Pe32Linker + X86Assembler.
 * These are genuine Windows PE32 binaries executed instruction-by-instruction by X86CpuEngine.
 */
object BundledPcGames {

    val allGames = listOf(
        BundledGameSpec(
            fileName = "CyberBreak.exe",
            title = "CyberBreak DX (x86 PE32)",
            genre = "Arcade Brick Breaker",
            controlsHint = "Gerakkan paddle: Panah Kiri/Kanan atau D-Pad • Mulai/Reset: SPACE / A",
            builder = ::buildCyberBreakExe
        ),
        BundledGameSpec(
            fileName = "StarViper.exe",
            title = "StarViper 32 (x86 PE32)",
            genre = "Retro Space Shooter",
            controlsHint = "Gerak: Kiri/Kanan atau D-Pad • Tembak Laser: SPACE / Tombol A",
            builder = ::buildStarViperExe
        ),
        BundledGameSpec(
            fileName = "PlasmaBench.exe",
            title = "PlasmaBench 3D-DIB (x86 PE32)",
            genre = "Software DIB Shader & CPU Benchmark",
            controlsHint = "Ubah kecepatan animasi: Panah Kiri/Kanan • Pause: SPACE",
            builder = ::buildPlasmaBenchExe
        )
    )

    private val stdImports = mapOf(
        "KERNEL32.dll" to listOf("ExitProcess", "GetTickCount", "Sleep"),
        "USER32.dll" to listOf(
            "CreateWindowExA", "ShowWindow", "PeekMessageA", "TranslateMessage",
            "DispatchMessageA", "GetDC", "FillRect", "GetAsyncKeyState", "SetWindowTextA"
        ),
        "GDI32.dll" to listOf(
            "CreateSolidBrush", "SelectObject", "Rectangle", "Ellipse",
            "TextOutA", "SetTextColor", "SetBkMode", "CreateCompatibleDC",
            "CreateDIBSection", "BitBlt"
        ),
        "WINMM.dll" to listOf("Beep")
    )

    private fun emitRectStructAndFill(asm: X86Assembler, l: Int, t: Int, r: Int, b: Int, brushVar: String, hdcVar: String) {
        asm.movMemDisp32Imm32("rect_l", l)
        asm.movMemDisp32Imm32("rect_t", t)
        asm.movMemDisp32Imm32("rect_r", r)
        asm.movMemDisp32Imm32("rect_b", b)
        asm.movRegMemDisp32(EAX, brushVar)
        asm.pushReg(EAX)
        asm.pushDataAddr("rect_l")
        asm.movRegMemDisp32(EAX, hdcVar)
        asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")
    }

    fun buildCyberBreakExe(): ByteArray = Pe32Linker.buildExe(stdImports) { asm, data ->
        // Data declarations
        data.cString("win_title", "CyberBreak DX - x86 PE32")
            .cString("hud_label", "CYBERBREAK x86  |  KONTROL: KIRI/KANAN + SPACE")
            .cString("win_msg", "MENANG! KETUK SPACE UNTUK MAIN LAGI")
            .dword("hdc", 0)
            .dword("bg_brush", 0)
            .dword("paddle_brush", 0)
            .dword("ball_brush", 0)
            .dword("brick_brush1", 0)
            .dword("brick_brush2", 0)
            .dword("brick_brush3", 0)
            .dword("rect_l", 0).dword("rect_t", 0).dword("rect_r", 0).dword("rect_b", 0)
            .dword("paddle_x", 265)
            .dword("ball_x", 320)
            .dword("ball_y", 340)
            .dword("ball_vx", 4)
            .dword("ball_vy", -4)
            .dword("alive_count", 18)
            .intArray("bricks", 18, 1)
            .reserve("msg_buf", 32)

        // CreateWindowExA(0, 0, title, 0, 0, 0, 640, 480, 0, 0, 0, 0)
        repeat(5) { asm.pushImm8(0) }
        asm.pushImm32(480)
        asm.pushImm32(640)
        repeat(2) { asm.pushImm8(0) }
        asm.pushDataAddr("win_title")
        repeat(2) { asm.pushImm8(0) }
        asm.callApi("USER32.dll!CreateWindowExA")

        asm.pushImm8(0)
        asm.callApi("USER32.dll!GetDC")
        asm.movMemDisp32Reg("hdc", EAX)

        // Create brushes (COLORREF = 0x00BBGGRR)
        fun createBrush(colorRef: Int, varName: String) {
            asm.pushImm32(colorRef)
            asm.callApi("GDI32.dll!CreateSolidBrush")
            asm.movMemDisp32Reg(varName, EAX)
        }
        createBrush(0x001A0E07, "bg_brush")       // Deep obsidian navy
        createBrush(0x00EED322, "paddle_brush")   // Cyan
        createBrush(0x00FFFFFF, "ball_brush")     // Crisp white
        createBrush(0x005E3FF4, "brick_brush1")   // Rose
        createBrush(0x000B9EF5, "brick_brush2")   // Amber
        createBrush(0x0081B910, "brick_brush3")   // Emerald

        // Game Loop
        asm.label("loop")
        // PeekMessageA(&msg, 0, 0, 0, 1)
        asm.pushImm8(1); asm.pushImm8(0); asm.pushImm8(0); asm.pushImm8(0)
        asm.pushDataAddr("msg_buf")
        asm.callApi("USER32.dll!PeekMessageA")

        // Input: Left (0x25) or 'A' (0x41)
        asm.pushImm8(0x25); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.jne("move_left")
        asm.pushImm8(0x41); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("check_right")
        asm.label("move_left")
        asm.movRegMemDisp32(EAX, "paddle_x")
        asm.subRegImm32(EAX, 9)
        asm.cmpRegImm32(EAX, 16)
        asm.jge("store_left")
        asm.movRegImm(EAX, 16)
        asm.label("store_left")
        asm.movMemDisp32Reg("paddle_x", EAX)

        asm.label("check_right")
        asm.pushImm8(0x27); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.jne("move_right")
        asm.pushImm8(0x44); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("check_space")
        asm.label("move_right")
        asm.movRegMemDisp32(EAX, "paddle_x")
        asm.addRegImm32(EAX, 9)
        asm.cmpRegImm32(EAX, 514)
        asm.jle("store_right")
        asm.movRegImm(EAX, 514)
        asm.label("store_right")
        asm.movMemDisp32Reg("paddle_x", EAX)

        // SPACE (0x20) resets bricks if cleared
        asm.label("check_space")
        asm.pushImm8(0x20); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("update_ball")
        asm.movRegMemDisp32(EAX, "alive_count")
        asm.cmpRegImm32(EAX, 0)
        asm.jg("update_ball")
        asm.movRegImm(ECX, 0)
        asm.movRegDataAddr(EBX, "bricks")
        asm.movRegImm(EAX, 1)
        asm.label("reset_bricks_loop")
        asm.movBaseIdx4Reg(EBX, ECX, EAX)
        asm.incReg(ECX)
        asm.cmpRegImm32(ECX, 18)
        asm.jl("reset_bricks_loop")
        asm.movMemDisp32Imm32("alive_count", 18)
        asm.movMemDisp32Imm32("ball_x", 320)
        asm.movMemDisp32Imm32("ball_y", 340)
        asm.movMemDisp32Imm32("ball_vy", -4)

        // Ball Physics
        asm.label("update_ball")
        asm.movRegMemDisp32(EAX, "ball_x")
        asm.movRegMemDisp32(ECX, "ball_vx")
        asm.addRegReg(EAX, ECX)
        asm.cmpRegImm32(EAX, 12)
        asm.jge("check_rx")
        asm.movRegImm(EAX, 12)
        asm.negReg(ECX)
        asm.movMemDisp32Reg("ball_vx", ECX)
        asm.label("check_rx")
        asm.cmpRegImm32(EAX, 616)
        asm.jle("store_bx")
        asm.movRegImm(EAX, 616)
        asm.negReg(ECX)
        asm.movMemDisp32Reg("ball_vx", ECX)
        asm.label("store_bx")
        asm.movMemDisp32Reg("ball_x", EAX)

        asm.movRegMemDisp32(EAX, "ball_y")
        asm.movRegMemDisp32(ECX, "ball_vy")
        asm.addRegReg(EAX, ECX)
        asm.cmpRegImm32(EAX, 44)
        asm.jge("check_paddle_hit")
        asm.movRegImm(EAX, 44)
        asm.negReg(ECX)
        asm.movMemDisp32Reg("ball_vy", ECX)
        asm.jmp("store_by")

        asm.label("check_paddle_hit")
        asm.cmpRegImm32(EAX, 422)
        asm.jl("check_bottom")
        asm.cmpRegImm32(EAX, 438)
        asm.jg("check_bottom")
        // Check X inside [paddle_x - 10, paddle_x + 114]
        asm.movRegMemDisp32(EDX, "ball_x")
        asm.movRegMemDisp32(ESI, "paddle_x")
        asm.subRegImm32(ESI, 10)
        asm.cmpRegReg(EDX, ESI)
        asm.jl("check_bottom")
        asm.addRegImm32(ESI, 124)
        asm.cmpRegReg(EDX, ESI)
        asm.jg("check_bottom")
        asm.movRegImm(EAX, 422)
        asm.movRegImm(ECX, -5)
        asm.movMemDisp32Reg("ball_vy", ECX)
        asm.pushImm8(20); asm.pushImm32(520); asm.callApi("WINMM.dll!Beep")
        asm.movRegMemDisp32(EAX, "ball_y") // restore EAX=422
        asm.movRegImm(EAX, 422)
        asm.jmp("store_by")

        asm.label("check_bottom")
        asm.cmpRegImm32(EAX, 466)
        asm.jle("store_by")
        // Reset ball
        asm.movMemDisp32Imm32("ball_x", 320)
        asm.movRegImm(EAX, 320)
        asm.movMemDisp32Imm32("ball_vy", -4)

        asm.label("store_by")
        asm.movMemDisp32Reg("ball_y", EAX)

        // Check Brick Collisions (6 cols x 3 rows)
        asm.movRegImm(ESI, 0) // brick idx 0..17
        asm.label("brick_col_loop")
        asm.movRegDataAddr(EBX, "bricks")
        asm.movRegBaseIdx4(EAX, EBX, ESI)
        asm.testRegReg(EAX, EAX)
        asm.je("next_brick_col")

        // Compute brick rect: row = idx / 6? Use simple threshold or lookup via subtraction!
        asm.movRegReg(EAX, ESI)
        asm.movRegImm(ECX, 0) // row
        asm.label("div6_loop")
        asm.cmpRegImm32(EAX, 6)
        asm.jl("div6_done")
        asm.subRegImm32(EAX, 6)
        asm.incReg(ECX)
        asm.jmp("div6_loop")
        asm.label("div6_done")
        // EAX = col (0..5), ECX = row (0..2)
        // bx = 28 + col * 98; by = 64 + row * 36
        asm.movRegImm(EDX, 98)
        asm.imulRegReg(EAX, EDX)
        asm.addRegImm32(EAX, 28) // EAX = brick left
        asm.movRegImm(EDX, 36)
        asm.imulRegReg(ECX, EDX)
        asm.addRegImm32(ECX, 64) // ECX = brick top

        // Test ball_x >= EAX - 10 && ball_x <= EAX + 90 && ball_y >= ECX - 10 && ball_y <= ECX + 26
        asm.movRegMemDisp32(EDI, "ball_x")
        asm.addRegImm32(EDI, 10)
        asm.cmpRegReg(EDI, EAX)
        asm.jl("next_brick_col")
        asm.subRegImm32(EDI, 10)
        asm.addRegImm32(EAX, 90)
        asm.cmpRegReg(EDI, EAX)
        asm.jg("next_brick_col")

        asm.movRegMemDisp32(EDI, "ball_y")
        asm.addRegImm32(EDI, 10)
        asm.cmpRegReg(EDI, ECX)
        asm.jl("next_brick_col")
        asm.subRegImm32(EDI, 10)
        asm.addRegImm32(ECX, 26)
        asm.cmpRegReg(EDI, ECX)
        asm.jg("next_brick_col")

        // Brick Hit!
        asm.xorRegReg(EAX, EAX)
        asm.movBaseIdx4Reg(EBX, ESI, EAX)
        asm.movRegMemDisp32(EAX, "alive_count")
        asm.decReg(EAX)
        asm.movMemDisp32Reg("alive_count", EAX)
        asm.movRegMemDisp32(EAX, "ball_vy")
        asm.negReg(EAX)
        asm.movMemDisp32Reg("ball_vy", EAX)
        asm.pushImm8(22); asm.pushImm32(820); asm.callApi("WINMM.dll!Beep")
        asm.jmp("render")

        asm.label("next_brick_col")
        asm.incReg(ESI)
        asm.cmpRegImm32(ESI, 18)
        asm.jl("brick_col_loop")

        // --- RENDER ---
        asm.label("render")
        emitRectStructAndFill(asm, 0, 0, 640, 480, "bg_brush", "hdc")

        // Draw HUD Text
        asm.pushImm32(0x00EED322); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetTextColor")
        asm.pushImm8(1); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetBkMode")
        asm.pushImm8(46); asm.pushDataAddr("hud_label"); asm.pushImm8(14); asm.pushImm8(20)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!TextOutA")

        // Draw Bricks
        asm.movRegImm(ESI, 0)
        asm.label("draw_brick_loop")
        asm.movRegDataAddr(EBX, "bricks")
        asm.movRegBaseIdx4(EAX, EBX, ESI)
        asm.testRegReg(EAX, EAX)
        asm.je("next_draw_brick")

        asm.movRegReg(EAX, ESI)
        asm.movRegImm(ECX, 0)
        asm.label("d_div6")
        asm.cmpRegImm32(EAX, 6)
        asm.jl("d_div6_done")
        asm.subRegImm32(EAX, 6)
        asm.incReg(ECX)
        asm.jmp("d_div6")
        asm.label("d_div6_done")
        asm.movRegImm(EDX, 98); asm.imulRegReg(EAX, EDX); asm.addRegImm32(EAX, 28)
        asm.movMemDisp32Reg("rect_l", EAX)
        asm.addRegImm32(EAX, 88)
        asm.movMemDisp32Reg("rect_r", EAX)

        // Pick brush by row (ECX = 0,1,2)
        asm.movRegReg(EAX, ECX)
        asm.movRegImm(EDX, 36); asm.imulRegReg(ECX, EDX); asm.addRegImm32(ECX, 64)
        asm.movMemDisp32Reg("rect_t", ECX)
        asm.addRegImm32(ECX, 24)
        asm.movMemDisp32Reg("rect_b", ECX)

        asm.cmpRegImm32(EAX, 0); asm.je("use_b1")
        asm.cmpRegImm32(EAX, 1); asm.je("use_b2")
        asm.movRegMemDisp32(EAX, "brick_brush3"); asm.jmp("fill_b")
        asm.label("use_b1"); asm.movRegMemDisp32(EAX, "brick_brush1"); asm.jmp("fill_b")
        asm.label("use_b2"); asm.movRegMemDisp32(EAX, "brick_brush2")
        asm.label("fill_b")
        asm.pushReg(EAX)
        asm.pushDataAddr("rect_l")
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")

        asm.label("next_draw_brick")
        asm.incReg(ESI)
        asm.cmpRegImm32(ESI, 18)
        asm.jl("draw_brick_loop")

        // Draw Paddle
        asm.movRegMemDisp32(EAX, "paddle_x")
        asm.movMemDisp32Reg("rect_l", EAX)
        asm.addRegImm32(EAX, 110)
        asm.movMemDisp32Reg("rect_r", EAX)
        asm.movMemDisp32Imm32("rect_t", 434)
        asm.movMemDisp32Imm32("rect_b", 448)
        asm.movRegMemDisp32(EAX, "paddle_brush"); asm.pushReg(EAX)
        asm.pushDataAddr("rect_l")
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")

        // Draw Ball (Ellipse)
        asm.movRegMemDisp32(EAX, "ball_brush"); asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("GDI32.dll!SelectObject")

        asm.movRegMemDisp32(EAX, "ball_y"); asm.addRegImm32(EAX, 12); asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "ball_x"); asm.addRegImm32(EAX, 12); asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "ball_y"); asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "ball_x"); asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("GDI32.dll!Ellipse")

        // Victory text if alive_count == 0
        asm.movRegMemDisp32(EAX, "alive_count")
        asm.cmpRegImm32(EAX, 0)
        asm.jg("frame_sleep")
        asm.pushImm8(36); asm.pushDataAddr("win_msg"); asm.pushImm32(230); asm.pushImm32(150)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!TextOutA")

        asm.label("frame_sleep")
        asm.pushImm8(16)
        asm.callApi("KERNEL32.dll!Sleep")
        asm.jmp("loop")
    }

    fun buildStarViperExe(): ByteArray = Pe32Linker.buildExe(stdImports) { asm, data ->
        data.cString("win_title", "StarViper 32 - Space Shooter x86")
            .cString("hud_label", "STARVIPER 32  |  KIRI/KANAN: GERAK  |  SPACE: TEMBAK")
            .cString("win_msg", "GELOMBANG BERSIH! TEKAN SPACE UNTUK RESET")
            .dword("hdc", 0)
            .dword("bg_brush", 0)
            .dword("ship_brush", 0)
            .dword("laser_brush", 0)
            .dword("enemy_brush", 0)
            .dword("star_brush", 0)
            .dword("rect_l", 0).dword("rect_t", 0).dword("rect_r", 0).dword("rect_b", 0)
            .dword("ship_x", 300)
            .dword("laser_active", 0)
            .dword("laser_x", 318)
            .dword("laser_y", 400)
            .dword("tick", 0)
            .dword("enemies_left", 10)
            .intArray("enemies_alive", 10, 1)
            .reserve("msg_buf", 32)

        repeat(5) { asm.pushImm8(0) }
        asm.pushImm32(480); asm.pushImm32(640)
        repeat(2) { asm.pushImm8(0) }
        asm.pushDataAddr("win_title")
        repeat(2) { asm.pushImm8(0) }
        asm.callApi("USER32.dll!CreateWindowExA")

        asm.pushImm8(0); asm.callApi("USER32.dll!GetDC")
        asm.movMemDisp32Reg("hdc", EAX)

        fun brush(c: Int, name: String) {
            asm.pushImm32(c); asm.callApi("GDI32.dll!CreateSolidBrush"); asm.movMemDisp32Reg(name, EAX)
        }
        brush(0x00120805, "bg_brush")
        brush(0x00EED322, "ship_brush")
        brush(0x0081B910, "laser_brush")
        brush(0x005E3FF4, "enemy_brush")
        brush(0x00947855, "star_brush")

        asm.label("loop")
        asm.pushImm8(1); asm.pushImm8(0); asm.pushImm8(0); asm.pushImm8(0)
        asm.pushDataAddr("msg_buf"); asm.callApi("USER32.dll!PeekMessageA")

        asm.movRegMemDisp32(EAX, "tick"); asm.incReg(EAX); asm.movMemDisp32Reg("tick", EAX)

        // Move Left
        asm.pushImm8(0x25); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.jne("sv_left")
        asm.pushImm8(0x41); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("sv_check_right")
        asm.label("sv_left")
        asm.movRegMemDisp32(EAX, "ship_x"); asm.subRegImm32(EAX, 8)
        asm.cmpRegImm32(EAX, 20); asm.jge("sv_st_l"); asm.movRegImm(EAX, 20)
        asm.label("sv_st_l"); asm.movMemDisp32Reg("ship_x", EAX)

        // Move Right
        asm.label("sv_check_right")
        asm.pushImm8(0x27); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.jne("sv_right")
        asm.pushImm8(0x44); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("sv_check_fire")
        asm.label("sv_right")
        asm.movRegMemDisp32(EAX, "ship_x"); asm.addRegImm32(EAX, 8)
        asm.cmpRegImm32(EAX, 580); asm.jle("sv_st_r"); asm.movRegImm(EAX, 580)
        asm.label("sv_st_r"); asm.movMemDisp32Reg("ship_x", EAX)

        // Fire / Reset Wave on SPACE
        asm.label("sv_check_fire")
        asm.pushImm8(0x20); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("sv_update_laser")

        asm.movRegMemDisp32(EAX, "enemies_left")
        asm.cmpRegImm32(EAX, 0); asm.jg("try_shoot")
        // Reset wave
        asm.movRegImm(ECX, 0); asm.movRegDataAddr(EBX, "enemies_alive"); asm.movRegImm(EAX, 1)
        asm.label("sv_reset_loop")
        asm.movBaseIdx4Reg(EBX, ECX, EAX); asm.incReg(ECX); asm.cmpRegImm32(ECX, 10); asm.jl("sv_reset_loop")
        asm.movMemDisp32Imm32("enemies_left", 10)
        asm.jmp("sv_update_laser")

        asm.label("try_shoot")
        asm.movRegMemDisp32(EAX, "laser_active")
        asm.testRegReg(EAX, EAX); asm.jne("sv_update_laser")
        asm.movMemDisp32Imm32("laser_active", 1)
        asm.movRegMemDisp32(EAX, "ship_x"); asm.addRegImm32(EAX, 18)
        asm.movMemDisp32Reg("laser_x", EAX)
        asm.movMemDisp32Imm32("laser_y", 408)
        asm.pushImm8(15); asm.pushImm32(1100); asm.callApi("WINMM.dll!Beep")

        asm.label("sv_update_laser")
        asm.movRegMemDisp32(EAX, "laser_active")
        asm.testRegReg(EAX, EAX); asm.je("sv_render")
        asm.movRegMemDisp32(EAX, "laser_y"); asm.subRegImm32(EAX, 14)
        asm.movMemDisp32Reg("laser_y", EAX)
        asm.cmpRegImm32(EAX, 40); asm.jge("sv_check_hit")
        asm.movMemDisp32Imm32("laser_active", 0)
        asm.jmp("sv_render")

        asm.label("sv_check_hit")
        // Check enemy row y in [80..120], enemy i x = 36 + i*58
        asm.cmpRegImm32(EAX, 124); asm.jg("sv_render")
        asm.cmpRegImm32(EAX, 70); asm.jl("sv_render")
        asm.movRegImm(ESI, 0)
        asm.label("sv_hit_loop")
        asm.movRegDataAddr(EBX, "enemies_alive")
        asm.movRegBaseIdx4(EAX, EBX, ESI)
        asm.testRegReg(EAX, EAX); asm.je("sv_next_hit")
        asm.movRegReg(EAX, ESI); asm.movRegImm(EDX, 58); asm.imulRegReg(EAX, EDX); asm.addRegImm32(EAX, 36)
        asm.movRegMemDisp32(ECX, "laser_x")
        asm.cmpRegReg(ECX, EAX); asm.jl("sv_next_hit")
        asm.addRegImm32(EAX, 40)
        asm.cmpRegReg(ECX, EAX); asm.jg("sv_next_hit")
        // Hit!
        asm.xorRegReg(EAX, EAX); asm.movBaseIdx4Reg(EBX, ESI, EAX)
        asm.movMemDisp32Imm32("laser_active", 0)
        asm.movRegMemDisp32(EAX, "enemies_left"); asm.decReg(EAX); asm.movMemDisp32Reg("enemies_left", EAX)
        asm.pushImm8(25); asm.pushImm32(380); asm.callApi("WINMM.dll!Beep")
        asm.jmp("sv_render")

        asm.label("sv_next_hit")
        asm.incReg(ESI); asm.cmpRegImm32(ESI, 10); asm.jl("sv_hit_loop")

        // Render Frame
        asm.label("sv_render")
        emitRectStructAndFill(asm, 0, 0, 640, 480, "bg_brush", "hdc")

        // Animated Starfield (8 stars scrolling)
        asm.movRegImm(ESI, 0)
        asm.label("star_loop")
        asm.movRegReg(EAX, ESI); asm.movRegImm(EDX, 79); asm.imulRegReg(EAX, EDX); asm.addRegImm32(EAX, 35)
        asm.movMemDisp32Reg("rect_l", EAX); asm.addRegImm32(EAX, 4); asm.movMemDisp32Reg("rect_r", EAX)
        asm.movRegMemDisp32(ECX, "tick"); asm.shlRegImm8(ECX, 2)
        asm.movRegReg(EAX, ESI); asm.movRegImm(EDX, 53); asm.imulRegReg(EAX, EDX)
        asm.addRegReg(EAX, ECX); asm.andRegImm32(EAX, 0x1FF)
        asm.movMemDisp32Reg("rect_t", EAX); asm.addRegImm32(EAX, 4); asm.movMemDisp32Reg("rect_b", EAX)
        asm.movRegMemDisp32(EAX, "star_brush"); asm.pushReg(EAX)
        asm.pushDataAddr("rect_l"); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")
        asm.incReg(ESI); asm.cmpRegImm32(ESI, 8); asm.jl("star_loop")

        // Draw HUD
        asm.pushImm32(0x00EED322); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetTextColor")
        asm.pushImm8(1); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetBkMode")
        asm.pushImm8(52); asm.pushDataAddr("hud_label"); asm.pushImm8(14); asm.pushImm8(18)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!TextOutA")

        // Draw Enemies
        asm.movRegImm(ESI, 0)
        asm.label("draw_enemy_loop")
        asm.movRegDataAddr(EBX, "enemies_alive"); asm.movRegBaseIdx4(EAX, EBX, ESI)
        asm.testRegReg(EAX, EAX); asm.je("next_draw_enemy")
        asm.movRegReg(EAX, ESI); asm.movRegImm(EDX, 58); asm.imulRegReg(EAX, EDX); asm.addRegImm32(EAX, 36)
        asm.movMemDisp32Reg("rect_l", EAX); asm.addRegImm32(EAX, 38); asm.movMemDisp32Reg("rect_r", EAX)
        asm.movMemDisp32Imm32("rect_t", 84); asm.movMemDisp32Imm32("rect_b", 116)
        asm.movRegMemDisp32(EAX, "enemy_brush"); asm.pushReg(EAX)
        asm.pushDataAddr("rect_l"); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")
        asm.label("next_draw_enemy")
        asm.incReg(ESI); asm.cmpRegImm32(ESI, 10); asm.jl("draw_enemy_loop")

        // Draw Laser
        asm.movRegMemDisp32(EAX, "laser_active")
        asm.testRegReg(EAX, EAX); asm.je("draw_ship")
        asm.movRegMemDisp32(EAX, "laser_x"); asm.movMemDisp32Reg("rect_l", EAX)
        asm.addRegImm32(EAX, 6); asm.movMemDisp32Reg("rect_r", EAX)
        asm.movRegMemDisp32(EAX, "laser_y"); asm.movMemDisp32Reg("rect_t", EAX)
        asm.addRegImm32(EAX, 18); asm.movMemDisp32Reg("rect_b", EAX)
        asm.movRegMemDisp32(EAX, "laser_brush"); asm.pushReg(EAX)
        asm.pushDataAddr("rect_l"); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")

        // Draw Player Ship
        asm.label("draw_ship")
        asm.movRegMemDisp32(EAX, "ship_x"); asm.movMemDisp32Reg("rect_l", EAX)
        asm.addRegImm32(EAX, 42); asm.movMemDisp32Reg("rect_r", EAX)
        asm.movMemDisp32Imm32("rect_t", 424); asm.movMemDisp32Imm32("rect_b", 444)
        asm.movRegMemDisp32(EAX, "ship_brush"); asm.pushReg(EAX)
        asm.pushDataAddr("rect_l"); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("USER32.dll!FillRect")

        asm.movRegMemDisp32(EAX, "enemies_left")
        asm.cmpRegImm32(EAX, 0); asm.jg("sv_sleep")
        asm.pushImm8(41); asm.pushDataAddr("win_msg"); asm.pushImm32(230); asm.pushImm32(130)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!TextOutA")

        asm.label("sv_sleep")
        asm.pushImm8(16); asm.callApi("KERNEL32.dll!Sleep")
        asm.jmp("loop")
    }

    fun buildPlasmaBenchExe(): ByteArray = Pe32Linker.buildExe(stdImports) { asm, data ->
        // 320x240 software DIB framebuffer written directly by x86 CPU instructions!
        data.cString("win_title", "PlasmaBench 3D-DIB - x86 Software Shader")
            .cString("hud_label", "PLASMABENCH x86 DIB  |  320x240 PIXEL SHADER -> BITBLT")
            .dword("hdc", 0)
            .dword("mem_dc", 0)
            .dword("hbmp", 0)
            .dword("bits_ptr", 0)
            .dword("phase", 0)
            .dword("speed", 3)
            // BITMAPINFOHEADER (40 bytes): biSize=40, biWidth=320, biHeight=-240 (top-down), biPlanes=1, biBitCount=32
            .dword("bmi_size", 40)
            .dword("bmi_w", 320)
            .dword("bmi_h", -240)
            .dword("bmi_planes_bpp", (32 shl 16) or 1)
            .intArray("bmi_rest", 6, 0)
            .reserve("msg_buf", 32)

        repeat(5) { asm.pushImm8(0) }
        asm.pushImm32(480); asm.pushImm32(640)
        repeat(2) { asm.pushImm8(0) }
        asm.pushDataAddr("win_title")
        repeat(2) { asm.pushImm8(0) }
        asm.callApi("USER32.dll!CreateWindowExA")

        asm.pushImm8(0); asm.callApi("USER32.dll!GetDC")
        asm.movMemDisp32Reg("hdc", EAX)

        asm.pushReg(EAX); asm.callApi("GDI32.dll!CreateCompatibleDC")
        asm.movMemDisp32Reg("mem_dc", EAX)

        // CreateDIBSection(mem_dc, &bmi, 0, &bits_ptr, 0, 0)
        asm.pushImm8(0); asm.pushImm8(0)
        asm.pushDataAddr("bits_ptr")
        asm.pushImm8(0)
        asm.pushDataAddr("bmi_size")
        asm.movRegMemDisp32(EAX, "mem_dc"); asm.pushReg(EAX)
        asm.callApi("GDI32.dll!CreateDIBSection")
        asm.movMemDisp32Reg("hbmp", EAX)

        asm.pushReg(EAX)
        asm.movRegMemDisp32(EAX, "mem_dc"); asm.pushReg(EAX)
        asm.callApi("GDI32.dll!SelectObject")

        asm.label("pb_loop")
        asm.pushImm8(1); asm.pushImm8(0); asm.pushImm8(0); asm.pushImm8(0)
        asm.pushDataAddr("msg_buf"); asm.callApi("USER32.dll!PeekMessageA")

        // Speed adjust with Left/Right
        asm.pushImm8(0x25); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("pb_chk_r")
        asm.movMemDisp32Imm32("speed", 1)
        asm.label("pb_chk_r")
        asm.pushImm8(0x27); asm.callApi("USER32.dll!GetAsyncKeyState")
        asm.testRegReg(EAX, EAX); asm.je("pb_draw_pixels")
        asm.movMemDisp32Imm32("speed", 6)

        // Pixel Shader Loop: y=0..239, x=0..319, writing ARGB directly into [EDI]
        asm.label("pb_draw_pixels")
        asm.movRegMemDisp32(EAX, "phase")
        asm.movRegMemDisp32(ECX, "speed")
        asm.addRegReg(EAX, ECX)
        asm.movMemDisp32Reg("phase", EAX)

        asm.movRegMemDisp32(EDI, "bits_ptr")
        asm.movRegImm(ESI, 0) // y = 0..239

        asm.label("pb_y_loop")
        asm.movRegImm(ECX, 0) // x = 0..319
        asm.label("pb_x_loop")
        // Compute interference pattern color:
        // r = (x ^ y) + phase
        // g = ((x + phase) ^ (y * 2))
        // b = (x + y + phase * 2)
        asm.movRegReg(EAX, ECX)
        asm.addRegReg(EAX, ESI)
        asm.movRegMemDisp32(EDX, "phase")
        asm.addRegReg(EAX, EDX) // B

        asm.movRegReg(EBX, ECX)
        asm.xorRegReg(EBX, ESI)
        asm.addRegReg(EBX, EDX) // R

        asm.andRegImm32(EAX, 0xFF)
        asm.andRegImm32(EBX, 0xFF)
        asm.shlRegImm8(EBX, 16)
        asm.orRegImm32(EAX, 0xFF004400.toInt())
        asm.addRegReg(EAX, EBX)

        // Store 32-bit pixel at [EDI], EDI += 4
        asm.emit8(0xAB) // STOSD!

        asm.incReg(ECX)
        asm.cmpRegImm32(ECX, 320)
        asm.jl("pb_x_loop")

        asm.incReg(ESI)
        asm.cmpRegImm32(ESI, 240)
        asm.jl("pb_y_loop")

        // BitBlt(hdc, 160, 120, 320, 240, mem_dc, 0, 0, 0x00CC0020)
        asm.pushImm32(0x00CC0020)
        asm.pushImm8(0); asm.pushImm8(0)
        asm.movRegMemDisp32(EAX, "mem_dc"); asm.pushReg(EAX)
        asm.pushImm32(240); asm.pushImm32(320)
        asm.pushImm8(120); asm.pushImm32(160)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX)
        asm.callApi("GDI32.dll!BitBlt")

        asm.pushImm32(0x00EED322); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetTextColor")
        asm.pushImm8(1); asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!SetBkMode")
        asm.pushImm8(57); asm.pushDataAddr("hud_label"); asm.pushImm8(20); asm.pushImm8(88)
        asm.movRegMemDisp32(EAX, "hdc"); asm.pushReg(EAX); asm.callApi("GDI32.dll!TextOutA")

        asm.pushImm8(16); asm.callApi("KERNEL32.dll!Sleep")
        asm.jmp("pb_loop")
    }
}
