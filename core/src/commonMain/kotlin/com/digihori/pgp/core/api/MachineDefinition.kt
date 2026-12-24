package com.digihori.pgp.core.api

import com.digihori.pgp.core.emulator.machine.pc1245.Pc1245RomDefinition
import com.digihori.pgp.core.emulator.machine.pc1251.Pc1251FamilyModel
import com.digihori.pgp.core.emulator.machine.pc1261.Pc1261RomDefinition
import com.digihori.pgp.core.emulator.machine.pc1350.Pc1350RomDefinition
import com.digihori.pgp.core.emulator.machine.pc1360.Pc1360RomDefinition
import com.digihori.pgp.core.emulator.machine.pc1401.Pc1401RomDefinition
import com.digihori.pgp.core.emulator.machine.pc14xx.Pc14xxModel
import com.digihori.pgp.core.rom.MachineId

public enum class OperatingMode {
    CALCULATOR,
    RUN,
    PROGRAM,
    RESERVE,
    AER,
}

public enum class MachineFamily {
    PC_1245,
    PC_1251,
    PC_1261,
    PC_1350,
    PC_1360,
    PC_1401,
    PC_1450,
    PC_1460,
    PC_1470U,
}

public enum class MachineGeneration {
    OLD,
    S1,
    S2,
}

public sealed interface MachineMemoryBanking {
    public data object None : MachineMemoryBanking

    public data class Banked(
        public val windowStart: Int,
        public val windowEndInclusive: Int,
        public val bankCount: Int,
    ) : MachineMemoryBanking {
        init {
            require(windowStart in 0..0xffff)
            require(windowEndInclusive in windowStart..0xffff)
            require(bankCount > 1)
        }
    }
}

public enum class MachineRomLayout {
    SC61860_INTERNAL_8K_EXTERNAL_16K,
    SC61860_INTERNAL_8K_EXTERNAL_32K,
    SC61860_INTERNAL_8K_BANKED_16K_X8,
    SC61860_INTERNAL_8K_BANKED_16K_X4,
}

public enum class MachineKeyboardLayout {
    PC_1245,
    PC_1251,
    PC_1261,
    PC_1350,
    PC_1360,
    PC_1401,
    PC_1450,
    PC_1460,
    PC_1470U,
}

public enum class MachineBasicDialect {
    OLD,
    S1,
    S2,
}

public enum class MachineMemoryRegionKind {
    ROM,
    RAM,
    DISPLAY,
    MIRROR,
}

/** A debugger-facing description of a meaningful range in the machine address space. */
public data class MachineMemoryRegion(
    public val id: String,
    public val displayName: String,
    public val startAddress: Int,
    public val endAddressInclusive: Int,
    public val kind: MachineMemoryRegionKind,
    public val mirrorsRegionId: String? = null,
) {
    init {
        require(id.isNotBlank())
        require(displayName.isNotBlank())
        require(startAddress in 0..0xffff)
        require(endAddressInclusive in startAddress..0xffff)
        require(kind == MachineMemoryRegionKind.MIRROR || mirrorsRegionId == null)
        require(kind != MachineMemoryRegionKind.MIRROR || !mirrorsRegionId.isNullOrBlank())
    }
}

public data class MachineDefinition(
    public val id: MachineId,
    public val displayName: String,
    public val family: MachineFamily,
    public val generation: MachineGeneration,
    public val memoryBanking: MachineMemoryBanking,
    public val romLayout: MachineRomLayout,
    public val keyboardLayout: MachineKeyboardLayout,
    public val basicDialect: MachineBasicDialect,
    public val characterColumns: Int,
    public val characterRows: Int,
    public val supportedOperatingModes: Set<OperatingMode>,
    public val cyclesPerSecond: Long,
    public val automaticKeyHoldCycles: Long,
    public val automaticKeyGapCycles: Long,
    public val supportsConfigurableRam: Boolean,
    public val memoryRegions: List<MachineMemoryRegion>,
) {
    init {
        require(displayName.isNotBlank())
        require(characterColumns > 0)
        require(characterRows > 0)
        require(supportedOperatingModes.isNotEmpty())
        require(cyclesPerSecond > 0)
        require(automaticKeyHoldCycles > 0)
        require(automaticKeyGapCycles >= 0)
        require(memoryRegions.isNotEmpty())
        require(memoryRegions.map(MachineMemoryRegion::id).distinct().size == memoryRegions.size)
        val regionIds = memoryRegions.map(MachineMemoryRegion::id).toSet()
        require(memoryRegions.all { it.mirrorsRegionId == null || it.mirrorsRegionId in regionIds })
    }
}

public object MachineCatalog {
    private val pc1245 = MachineDefinition(
        id = Pc1245RomDefinition.MACHINE_ID,
        displayName = "PC-1245",
        family = MachineFamily.PC_1245,
        generation = MachineGeneration.OLD,
        memoryBanking = MachineMemoryBanking.None,
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_16K,
        keyboardLayout = MachineKeyboardLayout.PC_1245,
        basicDialect = MachineBasicDialect.OLD,
        characterColumns = 16,
        characterRows = 1,
        supportedOperatingModes = setOf(OperatingMode.RUN, OperatingMode.PROGRAM),
        cyclesPerSecond = 192_000L,
        automaticKeyHoldCycles = 11_520L,
        // Allow ROM key-release/debounce handling before the next generated tap (100 ms).
        automaticKeyGapCycles = 19_200L,
        supportsConfigurableRam = false,
        memoryRegions = oldMachineRegions(
            ramStart = 0xc000,
            ramAliases = listOf(0xd000..0xd7ff),
        ),
    )

    private val pc1251Family: List<MachineDefinition> = Pc1251FamilyModel.entries.map { model ->
        MachineDefinition(
            id = model.machineId,
            displayName = model.machineId.value.uppercase(),
            family = MachineFamily.PC_1251,
            generation = MachineGeneration.OLD,
            memoryBanking = MachineMemoryBanking.None,
            romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_16K,
            keyboardLayout = MachineKeyboardLayout.PC_1251,
            basicDialect = MachineBasicDialect.OLD,
            characterColumns = 24,
            characterRows = 1,
            supportedOperatingModes = setOf(
                OperatingMode.RUN,
                OperatingMode.PROGRAM,
                OperatingMode.RESERVE,
            ),
            cyclesPerSecond = 192_000L,
            automaticKeyHoldCycles = 38_400L,
            automaticKeyGapCycles = 19_200L,
            supportsConfigurableRam = true,
            memoryRegions = oldMachineRegions(
                ramStart = model.physicalRamStart,
                ramAliases = when (model) {
                    Pc1251FamilyModel.PC_1250 -> listOf(0xd000..0xd7ff)
                    Pc1251FamilyModel.PC_1251 -> listOf(0xb000..0xb7ff, 0x9000..0x97ff, 0x9800..0x9fff, 0xd000..0xd7ff)
                    Pc1251FamilyModel.PC_1255 -> listOf(0x8000..0x9fff, 0xd000..0xd7ff)
                },
            ),
        )
    }

    private val pc1350 = MachineDefinition(
        id = Pc1350RomDefinition.MACHINE_ID,
        displayName = "PC-1350",
        family = MachineFamily.PC_1350,
        generation = MachineGeneration.S1,
        memoryBanking = MachineMemoryBanking.None,
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_32K,
        keyboardLayout = MachineKeyboardLayout.PC_1350,
        basicDialect = MachineBasicDialect.S1,
        characterColumns = 25,
        characterRows = 4,
        supportedOperatingModes = setOf(OperatingMode.RUN, OperatingMode.PROGRAM),
        // 768 kHz oscillator / 3 clocks per instruction cycle.
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 15_360L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = false,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM", 0x2000, 0x7fff, MachineMemoryRegionKind.RAM),
            MachineMemoryRegion("display", "Display memory", 0x7000, 0x787b, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("external-rom", "External ROM", 0x8000, 0xffff, MachineMemoryRegionKind.ROM),
        ),
    )

    private val pc1261 = MachineDefinition(
        id = Pc1261RomDefinition.MACHINE_ID,
        displayName = "PC-1261",
        family = MachineFamily.PC_1261,
        generation = MachineGeneration.S1,
        memoryBanking = MachineMemoryBanking.None,
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_32K,
        keyboardLayout = MachineKeyboardLayout.PC_1261,
        basicDialect = MachineBasicDialect.S1,
        characterColumns = 24,
        characterRows = 2,
        supportedOperatingModes = setOf(OperatingMode.RUN, OperatingMode.PROGRAM, OperatingMode.RESERVE),
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 15_360L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = true,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("display", "Display memory", 0x2000, 0x287f, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("display-mirror", "Display memory mirror", 0x3000, 0x387f, MachineMemoryRegionKind.MIRROR, "display"),
            MachineMemoryRegion("ram", "RAM", 0x4000, 0x67ff, MachineMemoryRegionKind.RAM),
            MachineMemoryRegion("external-rom", "External ROM", 0x8000, 0xffff, MachineMemoryRegionKind.ROM),
        ),
    )

    private val pc1401 = MachineDefinition(
        id = Pc1401RomDefinition.MACHINE_ID,
        displayName = "PC-1401",
        family = MachineFamily.PC_1401,
        generation = MachineGeneration.S1,
        memoryBanking = MachineMemoryBanking.None,
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_32K,
        keyboardLayout = MachineKeyboardLayout.PC_1401,
        basicDialect = MachineBasicDialect.S1,
        characterColumns = 16,
        characterRows = 1,
        supportedOperatingModes = setOf(OperatingMode.CALCULATOR, OperatingMode.RUN, OperatingMode.PROGRAM),
        cyclesPerSecond = 192_000L,
        automaticKeyHoldCycles = 40_000L,
        automaticKeyGapCycles = 20_000L,
        supportsConfigurableRam = true,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("display", "Display memory", 0x6000, 0x67ff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("display-mirror", "Display memory mirror", 0x7000, 0x77ff, MachineMemoryRegionKind.MIRROR, "display"),
            MachineMemoryRegion("ram", "RAM", 0x3800, 0x47ff, MachineMemoryRegionKind.RAM),
            MachineMemoryRegion("external-rom", "External ROM", 0x8000, 0xffff, MachineMemoryRegionKind.ROM),
        ),
    )

    private val pc1360 = MachineDefinition(
        id = Pc1360RomDefinition.MACHINE_ID,
        displayName = "PC-1360",
        family = MachineFamily.PC_1360,
        generation = MachineGeneration.S2,
        memoryBanking = MachineMemoryBanking.Banked(0x4000, 0x7fff, 8),
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_BANKED_16K_X8,
        keyboardLayout = MachineKeyboardLayout.PC_1360,
        basicDialect = MachineBasicDialect.S2,
        characterColumns = 25,
        characterRows = 4,
        supportedOperatingModes = setOf(OperatingMode.RUN, OperatingMode.PROGRAM),
        // 768 kHz oscillator / 3 clocks per instruction cycle.
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 15_360L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = false,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("control", "Control and display memory", 0x2000, 0x3fff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("banked-rom", "Banked ROM window", 0x4000, 0x7fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM", 0x8000, 0xffff, MachineMemoryRegionKind.RAM),
        ),
    )

    private val pc1450 = MachineDefinition(
        id = Pc14xxModel.PC_1450.machineId,
        displayName = "PC-1450",
        family = MachineFamily.PC_1450,
        generation = MachineGeneration.S1,
        memoryBanking = MachineMemoryBanking.None,
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_EXTERNAL_32K,
        keyboardLayout = MachineKeyboardLayout.PC_1450,
        basicDialect = MachineBasicDialect.S1,
        characterColumns = 16,
        characterRows = 1,
        supportedOperatingModes = setOf(OperatingMode.CALCULATOR, OperatingMode.RUN, OperatingMode.PROGRAM),
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 40_000L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = false,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM (fixed 16 KiB card)", 0x2000, 0x5fff, MachineMemoryRegionKind.RAM),
            MachineMemoryRegion("control", "Compatibility control/RAM window", 0x6000, 0x7fff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("display", "Display memory", 0x7000, 0x707c, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("external-rom", "External ROM", 0x8000, 0xffff, MachineMemoryRegionKind.ROM),
        ),
    )

    private val pc1460 = MachineDefinition(
        id = Pc14xxModel.PC_1460.machineId,
        displayName = "PC-1460",
        family = MachineFamily.PC_1460,
        generation = MachineGeneration.S1,
        memoryBanking = MachineMemoryBanking.Banked(0x4000, 0x7fff, 4),
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_BANKED_16K_X4,
        keyboardLayout = MachineKeyboardLayout.PC_1460,
        basicDialect = MachineBasicDialect.S1,
        characterColumns = 24,
        characterRows = 1,
        supportedOperatingModes = setOf(OperatingMode.CALCULATOR, OperatingMode.RUN, OperatingMode.PROGRAM),
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 40_000L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = false,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("control", "Control / LCD", 0x2000, 0x3fff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("banked-rom", "Banked ROM window", 0x4000, 0x7fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM (fixed 32 KiB card)", 0x8000, 0xffff, MachineMemoryRegionKind.RAM),
        ),
    )

    private val pc1470u = MachineDefinition(
        id = Pc14xxModel.PC_1470U.machineId,
        displayName = "PC-1470U",
        family = MachineFamily.PC_1470U,
        generation = MachineGeneration.S2,
        memoryBanking = MachineMemoryBanking.Banked(0x4000, 0x7fff, 8),
        romLayout = MachineRomLayout.SC61860_INTERNAL_8K_BANKED_16K_X8,
        keyboardLayout = MachineKeyboardLayout.PC_1470U,
        basicDialect = MachineBasicDialect.S2,
        characterColumns = 24,
        characterRows = 2,
        supportedOperatingModes = setOf(OperatingMode.CALCULATOR, OperatingMode.AER, OperatingMode.RUN, OperatingMode.PROGRAM),
        cyclesPerSecond = 256_000L,
        automaticKeyHoldCycles = 40_000L,
        automaticKeyGapCycles = 25_600L,
        supportsConfigurableRam = false,
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("control", "Control / LCD", 0x2000, 0x3fff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("banked-rom", "Banked ROM window", 0x4000, 0x7fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM (32 KiB compatibility window)", 0x8000, 0xffff, MachineMemoryRegionKind.RAM),
        ),
    )

    private val pc1260 = pc1261.copy(id = MachineId("pc-1260"), displayName = "PC-1260",
        memoryRegions = pc1261.memoryRegions.map { if (it.id == "ram") it.copy(startAddress = 0x5800) else it })
    private val pc1402 = pc1401.copy(id = MachineId("pc-1402"), displayName = "PC-1402",
        memoryRegions = pc1401.memoryRegions.map { if (it.id == "ram") it.copy(startAddress = 0x2000) else it })

    private val pc1360k = pc1360.copy(
        id = Pc1360RomDefinition.PC1360K_MACHINE_ID,
        displayName = "PC-1360K",
        memoryRegions = listOf(
            MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("kanji-work", "Kanji work RAM (2 KiB)", 0x2000, 0x27ff, MachineMemoryRegionKind.RAM),
            MachineMemoryRegion("control", "Control and display memory", 0x2800, 0x3fff, MachineMemoryRegionKind.DISPLAY),
            MachineMemoryRegion("banked-rom", "Banked ROM window", 0x4000, 0x7fff, MachineMemoryRegionKind.ROM),
            MachineMemoryRegion("ram", "RAM", 0x8000, 0xffff, MachineMemoryRegionKind.RAM),
        ),
    )

    public val definitions: List<MachineDefinition> = listOf(pc1245) + pc1251Family + listOf(pc1260, pc1261, pc1350, pc1360, pc1360k, pc1401, pc1402, pc1450, pc1460, pc1470u)
    public val defaultDefinition: MachineDefinition = pc1245

    private val byId: Map<MachineId, MachineDefinition> = definitions.associateBy(MachineDefinition::id)

    public fun find(machineId: MachineId): MachineDefinition? = byId[machineId]

    public fun require(machineId: MachineId): MachineDefinition =
        requireNotNull(find(machineId)) { "Unsupported machine: ${machineId.value}" }

    private fun oldMachineRegions(
        ramStart: Int,
        ramAliases: List<IntRange>,
    ): List<MachineMemoryRegion> = buildList {
        add(MachineMemoryRegion("internal-rom", "Internal ROM", 0x0000, 0x1fff, MachineMemoryRegionKind.ROM))
        add(MachineMemoryRegion("external-rom", "External ROM", 0x4000, 0x7fff, MachineMemoryRegionKind.ROM))
        add(MachineMemoryRegion("rom-mirror", "ROM read mirror", 0x2000, 0x3fff, MachineMemoryRegionKind.MIRROR, "external-rom"))
        add(MachineMemoryRegion("ram", "RAM", ramStart, 0xc7ff, MachineMemoryRegionKind.RAM))
        add(MachineMemoryRegion("display", "Display memory", 0xf800, 0xf8ff, MachineMemoryRegionKind.DISPLAY))
        ramAliases.forEachIndexed { index, range ->
            add(
                MachineMemoryRegion(
                    id = "ram-mirror-$index",
                    displayName = "RAM mirror",
                    startAddress = range.first,
                    endAddressInclusive = range.last,
                    kind = MachineMemoryRegionKind.MIRROR,
                    mirrorsRegionId = "ram",
                ),
            )
        }
        add(MachineMemoryRegion("display-mirror-e", "Display mirror", 0xe800, 0xefff, MachineMemoryRegionKind.MIRROR, "display"))
        add(MachineMemoryRegion("display-mirror-f", "Display mirror", 0xf900, 0xffff, MachineMemoryRegionKind.MIRROR, "display"))
    }
}
