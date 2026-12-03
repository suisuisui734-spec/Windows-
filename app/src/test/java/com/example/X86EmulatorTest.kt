package com.example

import com.example.emu.BundledPcGames
import com.example.emu.PeLoadResult
import com.example.emu.Win32Runtime
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class X86EmulatorTest {

    @Test
    fun cyberBreakExeBootsAndRendersFramesViaX86Cpu() {
        val exeBytes = BundledPcGames.buildCyberBreakExe()
        val rt = Win32Runtime(640, 480)
        val loadRes = rt.loadPe32("CyberBreak.exe", exeBytes)
        assertTrue(loadRes is PeLoadResult.Ready)

        // Simulate holding Left Arrow and stepping 250,000 x86 instructions (~5 frames)
        rt.setKeyState(0x25, true)
        repeat(5) {
            rt.cpu.stepBatch(50_000)
        }

        assertTrue("CPU should not fault: ${rt.cpu.faultReason}", rt.cpu.faultReason == null)
        assertTrue("Should execute > 10k x86 instructions", rt.cpu.instructionsExecuted > 10_000L)
        assertTrue("GDI/USER32 should draw frames", rt.frameGeneration > 1L)
        assertTrue(rt.apiCallLog.any { it.contains("FillRect") })
        assertTrue(rt.apiCallLog.any { it.contains("GetAsyncKeyState") })
    }

    @Test
    fun starViperExeBootsAndFiresLaser() {
        val exeBytes = BundledPcGames.buildStarViperExe()
        val rt = Win32Runtime(640, 480)
        val loadRes = rt.loadPe32("StarViper.exe", exeBytes)
        assertTrue(loadRes is PeLoadResult.Ready)

        rt.setKeyState(0x20, true) // SPACE to shoot
        repeat(4) {
            rt.cpu.stepBatch(40_000)
        }

        assertTrue("CPU should not fault: ${rt.cpu.faultReason}", rt.cpu.faultReason == null)
        assertTrue(rt.frameGeneration > 1L)
    }

    @Test
    fun plasmaBenchExeAllocatesDibAndBlitsPixels() {
        val exeBytes = BundledPcGames.buildPlasmaBenchExe()
        val rt = Win32Runtime(640, 480)
        val loadRes = rt.loadPe32("PlasmaBench.exe", exeBytes)
        assertTrue(loadRes is PeLoadResult.Ready)

        // PlasmaBench draws 320*240 = 76,800 pixels (~1M instructions per frame)
        rt.cpu.stepBatch(1_500_000)

        assertTrue("CPU should not fault: ${rt.cpu.faultReason}", rt.cpu.faultReason == null)
        assertTrue(rt.apiCallLog.any { it.contains("CreateDIBSection") })
        assertTrue(rt.apiCallLog.any { it.contains("BitBlt") })
        assertTrue(rt.frameGeneration > 1L)
    }

    @Test
    fun steamAndGameFolderIoAndXInputWorkInX86Vm() {
        val tempDir = kotlin.io.path.createTempDirectory("wincore_game_test").toFile()
        try {
            java.io.File(tempDir, "steam_appid.txt").writeText("480")

            val imports = linkedMapOf(
                "STEAM_API.DLL" to listOf("SteamAPI_Init"),
                "KERNEL32.DLL" to listOf("CreateFileA", "ReadFile", "CloseHandle", "ExitProcess"),
                "XINPUT1_3.DLL" to listOf("XInputGetState")
            )
            val peBytes = com.example.emu.Pe32Linker.buildExe(imports) { asm, data ->
                data.cString("appIdFile", "steam_appid.txt")
                    .reserve("bufRead", 16)
                    .dword("bytesRead", 0)
                    .reserve("xinputStruct", 16)

                // SteamAPI_Init() -> eax (1), save in ebx
                asm.callApi("STEAM_API.DLL!SteamAPI_Init")
                asm.movRegReg(com.example.emu.X86CpuEngine.EBX, com.example.emu.X86CpuEngine.EAX)

                // CreateFileA("steam_appid.txt", GENERIC_READ, 1, 0, OPEN_EXISTING=3, 0x80, 0)
                asm.pushImm32(0)
                asm.pushImm32(0x80)
                asm.pushImm32(3)
                asm.pushImm32(0)
                asm.pushImm32(1)
                asm.pushImm32(0x80000000.toInt())
                asm.pushDataAddr("appIdFile")
                asm.callApi("KERNEL32.DLL!CreateFileA")
                asm.movRegReg(com.example.emu.X86CpuEngine.ESI, com.example.emu.X86CpuEngine.EAX)

                // ReadFile(handle, bufRead, 16, &bytesRead, 0)
                asm.pushImm32(0)
                asm.pushDataAddr("bytesRead")
                asm.pushImm32(16)
                asm.pushDataAddr("bufRead")
                asm.pushReg(com.example.emu.X86CpuEngine.ESI)
                asm.callApi("KERNEL32.DLL!ReadFile")

                // CloseHandle(handle)
                asm.pushReg(com.example.emu.X86CpuEngine.ESI)
                asm.callApi("KERNEL32.DLL!CloseHandle")

                // XInputGetState(0, &xinputStruct)
                asm.pushDataAddr("xinputStruct")
                asm.pushImm32(0)
                asm.callApi("XINPUT1_3.DLL!XInputGetState")

                // eax = (bufRead[0] & 0xFF) + xinputStruct.wButtons (offset 4) + ebx
                asm.movRegMemDisp32(com.example.emu.X86CpuEngine.EAX, "bufRead")
                asm.andRegImm32(com.example.emu.X86CpuEngine.EAX, 0xFF)
                asm.movRegDataAddr(com.example.emu.X86CpuEngine.ECX, "xinputStruct")
                asm.movBaseRegDisp8(com.example.emu.X86CpuEngine.ECX, com.example.emu.X86CpuEngine.ECX, 4)
                asm.andRegImm32(com.example.emu.X86CpuEngine.ECX, 0xFFFF)
                asm.addRegReg(com.example.emu.X86CpuEngine.EAX, com.example.emu.X86CpuEngine.ECX)
                asm.addRegReg(com.example.emu.X86CpuEngine.EAX, com.example.emu.X86CpuEngine.EBX)
                asm.pushReg(com.example.emu.X86CpuEngine.EAX)
                asm.callApi("KERNEL32.DLL!ExitProcess")
            }

            val rt = Win32Runtime(320, 240)
            rt.setXInputButton(0x1000, true)
            val res = rt.loadPe32("TestSteamGame.exe", peBytes, gameWorkingDir = tempDir)
            assertTrue(res is PeLoadResult.Ready)

            rt.cpu.stepBatch(10_000)
            assertTrue("CPU halted cleanly without fault: ${rt.cpu.faultReason}", rt.cpu.halted && rt.cpu.faultReason == null)
            org.junit.Assert.assertEquals(0x34 + 0x1000 + 1, rt.cpu.exitCode)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun x87FpuAndTebFsSegmentExecuteCorrectly() {
        val imports = linkedMapOf("KERNEL32.DLL" to listOf("ExitProcess"))
        val peBytes = com.example.emu.Pe32Linker.buildExe(imports) { asm, data ->
            data.dword("outInt", 0)

            // mov eax, fs:[0] -> -1
            asm.emit8(0x64); asm.emit8(0xA1); asm.emit32(0)
            // fld1; fld1; faddp st(1), st(0) -> 2.0
            asm.emit8(0xD9); asm.emit8(0xE8)
            asm.emit8(0xD9); asm.emit8(0xE8)
            asm.emit8(0xDE); asm.emit8(0xC1)
            // fistp dword ptr [ecx] where ecx = &outInt
            asm.movRegDataAddr(com.example.emu.X86CpuEngine.ECX, "outInt")
            asm.emit8(0xDB); asm.emit8(0x19) // fistp dword ptr [ecx]
            asm.movRegMemDisp32(com.example.emu.X86CpuEngine.ECX, "outInt")
            asm.addRegReg(com.example.emu.X86CpuEngine.EAX, com.example.emu.X86CpuEngine.ECX) // -1 + 2 = 1
            asm.pushReg(com.example.emu.X86CpuEngine.EAX)
            asm.callApi("KERNEL32.DLL!ExitProcess")
        }

        val rt = Win32Runtime(320, 240)
        val res = rt.loadPe32("FpuTest.exe", peBytes)
        assertTrue(res is PeLoadResult.Ready)
        rt.cpu.stepBatch(5_000)
        assertTrue("CPU fault: ${rt.cpu.faultReason}", rt.cpu.halted && rt.cpu.faultReason == null)
        org.junit.Assert.assertEquals(1, rt.cpu.exitCode)
    }
}
