package com.digihori.pgp.core.emulator.machine.pc1245

import com.digihori.pgp.core.emulator.cpu.Sc61860Bus
import com.digihori.pgp.core.emulator.cpu.Sc61860Cpu

/** Executes a subroutine in the PC-1245 RAM map without attached firmware. */
public class Pc1245RamCall {
    private val display = Pc1245Display()
    private val bus = Pc1245MemoryBus(display)
    private val cpu = Sc61860Cpu(object : Sc61860Bus {
        override fun read(address: Int): Int = peek(address)
        override fun write(address: Int, value: Int) {
            poke(address, value and 0xff)
        }
    })

    public enum class State { IDLE, RUNNING, RETURNED, FAULTED }

    public var state: State = State.IDLE
        private set

    public val displayRevision: Long get() = display.revision
    public fun copyDotColumns(): ByteArray = display.copyDotColumns()

    public fun peek(address: Int): Int = if (isTrialMemory(address)) bus.read(address) else 0

    public fun poke(address: Int, value: Int): Boolean {
        if (!isTrialMemory(address)) return true
        if (value !in 0..255) return false
        bus.write(address, value)
        return true
    }

    public fun pokeBytes(address: Int, values: IntArray): Boolean {
        if (values.indices.any { isTrialMemory(address + it) && values[it] !in 0..255 }) return false
        values.forEachIndexed { offset, value -> poke(address + offset, value) }
        return true
    }

    public fun isVideoRamAddress(address: Int): Boolean = address in VIDEO_RAM

    public fun clearVideoRam() {
        for (address in VIDEO_RAM) bus.write(address, 0)
    }

    public fun start(address: Int): Boolean {
        if (state == State.RUNNING || address !in USER_RAM) return false
        cpu.reset()
        cpu.enterSubroutine(address, HOST_RETURN)
        state = State.RUNNING
        return true
    }

    /** Gives the host a chance to process input between bounded slices. */
    public fun advance() {
        var remainingCycles = CYCLES_PER_SLICE
        while (state == State.RUNNING && remainingCycles > 0) {
            val step = cpu.step()
            if (step.stopReason != null) {
                state = State.FAULTED
                return
            }
            if (cpu.state.programCounter !in USER_RAM) {
                state = State.RETURNED
                return
            }
            remainingCycles -= step.cycles
        }
    }

    public fun stop() {
        if (state == State.RUNNING) state = State.IDLE
    }

    private fun isTrialMemory(address: Int): Boolean = address in USER_RAM || address in VIDEO_RAM

    private companion object {
        val USER_RAM = 0xc000..0xc7ff
        val VIDEO_RAM = 0xf800..0xf8ff
        const val HOST_RETURN = 0xffff
        const val CYCLES_PER_SLICE = 2048
    }
}
