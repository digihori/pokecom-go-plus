package com.digihori.pgp.player.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.digihori.pgp.player.*
import com.digihori.pgp.player.android.rom.*
import com.digihori.pgp.core.api.MachineCatalog
import com.digihori.pgp.core.rom.MachineId
import java.util.concurrent.Executor

internal sealed interface RomManagerState {
    data class ListRoms(val entries: List<PlayerRomEntry>) : RomManagerState
    data class Busy(val text: String) : RomManagerState
    data class Confirm(val text: String, val action: () -> Unit, val onCancel: () -> Unit) : RomManagerState
    data class Message(val text: String) : RomManagerState
}

internal class AndroidRomManager(
    private val activity: ComponentActivity,
    private val executor: Executor,
    private val session: () -> PlayerSession?,
    private val pause: () -> Unit,
    private val publishSession: (PlayerSession) -> Unit,
    private val publishState: (PlayerScreenState) -> Unit,
    private val onModalChange: () -> Unit,
    private val ramMode: (MachineId) -> com.digihori.pgp.core.api.RamMode = { com.digihori.pgp.core.api.RamMode.HARDWARE },
) {
    var state: RomManagerState? by mutableStateOf(null)
        private set
    var entries: List<PlayerRomEntry>? by mutableStateOf(null)
        private set
    private val library = AndroidRomLibrary(activity.filesDir)
    private var generation = 0
    private val restoredPicker = activity.savedStateRegistry.consumeRestoredStateForKey("rom-picker-machine")
    private var expectedMachine = restoredPicker?.getString("machine")?.let(::MachineId) ?: MachineId("pc-1245")
    private var pickerFromHome = restoredPicker?.getBoolean("fromHome") ?: false

    init {
        activity.savedStateRegistry.registerSavedStateProvider("rom-picker-machine") {
            Bundle().apply {
                putString("machine", expectedMachine.value)
                putBoolean("fromHome", pickerFromHome)
            }
        }
    }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            if (pickerFromHome) dismiss() else open()
            return@registerForActivityResult
        }
        val cancel = if (pickerFromHome) ::dismiss else ::open
        val expected = expectedMachine
        work(playerText.checkingRom, { AndroidRomImporter(activity.contentResolver).prepare(uri, expected) }) { outcome ->
            when (outcome) {
                is RomImportOutcome.Failure -> show(RomManagerState.Message((if (playerText.japanese) "ROMを取り込めませんでした（${outcome.kind}）。現在のROMは保持しています。" else "ROM import failed (${outcome.kind}). Your current ROM is unchanged.")))
                is RomImportOutcome.Success -> {
                    val prepared = outcome.prepared
                    val id = prepared.romSet.machineId
                    if (PlayerMachineCatalog.definitions.none { it.id == id } || expected != id) {
                        show(RomManagerState.Message(playerText.wrongRom))
                        return@work
                    }
                    work(playerText.checkingInstallation, { library.load(id) != null }) { replacing ->
                        val commit = { install(prepared) }
                        if (replacing || session() != null) {
                            show(RomManagerState.Confirm(
                                if (playerText.japanese)
                                    "${PlayerMachineCatalog.romLabel(id)}の共通ROMを${if (replacing) "置換" else "登録"}します。現在のRAMとロード済みプログラムは失われます。"
                                else "${if (replacing) "Replace" else "Install"} the shared ROM for ${PlayerMachineCatalog.romLabel(id)}? This will erase RAM and loaded programs.",
                                commit, cancel,
                            ))
                        } else commit()
                    }
                }
            }
        }
    }

    private fun show(value: RomManagerState?) { state = value; onModalChange() }
    fun dismiss() { show(null) }
    fun open() {
        pause()
        work(playerText.loadingRoms, { library.entries(PlayerMachineCatalog.homeDefinitions.map { it.id }) }) {
            show(RomManagerState.ListRoms(it))
        }
    }
    fun importRom(machineId: MachineId, fromHome: Boolean = false) {
        require(PlayerMachineCatalog.definitions.any { it.id == machineId })
        pause()
        generation++
        expectedMachine = machineId
        pickerFromHome = fromHome
        show(RomManagerState.Busy(playerText.chooseRom))
        runCatching { picker.launch(arrayOf("*/*")) }.onFailure { show(RomManagerState.Message(playerText.pickerError)) }
    }

    private fun install(prepared: PreparedAndroidRom) {
        work(playerText.savingRom, {
            val created = (PlayerSessionFactory.create(prepared.romSet, ramMode(prepared.romSet.machineId))
                as? PlayerSessionCreationResult.Success)?.session ?: error(playerText.sessionError)
            library.install(prepared.bytes, prepared.romSet, prepared.sourceName)
            created
        }) {
            publishSession(it)
            dismiss()
        }
    }

    fun use(machineId: MachineId, fromHome: Boolean = false, onReady: () -> Unit = {}) {
        require(PlayerMachineCatalog.definitions.any { it.id == machineId })
        if (session()?.machineId == machineId && session()?.ramMode == ramMode(machineId)) { onReady(); return }
        pause()
        val start = {
            work(playerText.loadingRom, {
                val created = createStoredSession(machineId)
                library.select(machineId)
                created
            }) { publishSession(it); dismiss(); onReady() }
        }
        if (session() == null) { start(); return }
        show(RomManagerState.Confirm(
            (if (session()?.machineId == machineId) playerText.restartRam
                else (if (playerText.japanese) "${MachineCatalog.require(machineId).displayName}へ切り替えます。" else "Switch to ${MachineCatalog.require(machineId).displayName}.")) +
                (if (playerText.japanese) "現在の${MachineCatalog.require(session()!!.machineId).displayName}のRAMとロード済みプログラムは失われます。" else " This will erase RAM and loaded programs on ${MachineCatalog.require(session()!!.machineId).displayName}."),
            start,
            if (fromHome) ::dismiss else ::open,
        ))
    }

    fun delete(machineId: MachineId) {
        val active = session()?.machineId?.let(PlayerMachineCatalog::romId) == PlayerMachineCatalog.romId(machineId)
        val label = PlayerMachineCatalog.romLabel(machineId)
        val warning = if (playerText.japanese) {
            "${label}の保存済みROMを削除します。" + if (active) "現在のSessionとRAMも破棄します。" else ""
        } else {
            "Delete the saved ROM for $label?" + if (active) " This also discards the current session and RAM." else ""
        }
        show(RomManagerState.Confirm(warning, action = {
            work(playerText.deletingRom, { library.delete(machineId) }) {
                if (active) publishState(PlayerScreenState.RomMissing)
                open()
            }
        }, onCancel = ::open))
    }

    fun restore() {
        work(playerText.restoringRom, {
            library.activeMachineId()?.let { id ->
                require(PlayerMachineCatalog.definitions.any { it.id == id }) { playerText.unavailableModel }
                createStoredSession(id)
            }
        }, initial = true) { restored ->
            if (restored == null) publishState(PlayerScreenState.RomMissing) else publishSession(restored)
            dismiss()
        }
    }

    private fun createStoredSession(id: MachineId): PlayerSession {
        val bytes = library.load(id) ?: error(playerText.romMissing)
        val parsed = PlayerRomDecoder.decode(bytes, id) ?: error(playerText.romInvalid)
        return (PlayerSessionFactory.create(parsed, ramMode(id)) as? PlayerSessionCreationResult.Success)?.session
            ?: error(playerText.sessionError)
    }

    private fun <T> work(text: String, operation: () -> T, initial: Boolean = false, complete: (T) -> Unit) {
        val ticket = ++generation
        if (!initial) show(RomManagerState.Busy(text))
        executor.execute {
            val result = runCatching(operation)
            val listing = runCatching { library.entries(PlayerMachineCatalog.homeDefinitions.map { it.id }) }
            activity.runOnUiThread {
                if (activity.isDestroyed || ticket != generation) return@runOnUiThread
                listing.getOrNull()?.let { entries = it }
                result.fold(onSuccess = complete, onFailure = {
                    if (initial) publishState(PlayerScreenState.Failure(PlayerFailureKind.ROM_VALIDATION))
                    show(RomManagerState.Message(it.message ?: playerText.romError))
                })
            }
        }
    }
}
