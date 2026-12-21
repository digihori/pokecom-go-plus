package com.digihori.pgp.player.android

import com.digihori.pgp.controller.ui.ControllerStrings
import com.digihori.pgp.player.PlayerStrings
import java.util.Locale

private val japanese = PlayerStrings(true)
private val english = PlayerStrings(false)

// Re-evaluate after Android recreates the activity for a language change.
internal val playerText: PlayerStrings
    get() = if (Locale.getDefault().language == "ja") japanese else english

internal val playerControllerStrings: ControllerStrings
    get() = if (playerText.japanese) ControllerStrings() else ControllerStrings(
        title = "Game controller",
        enable = "Enable controller input",
        disconnected = "Disconnected",
        selectDevice = "Choose a controller",
        instructions = "Select a button, then assign a pocket computer key. Inputs here only test the controls.",
        positions = "If the printed ABXY labels differ, use the button positions shown.",
        saveHelp = "The left stick uses the D-pad assignments. Each right stick direction can be assigned separately. Changes are saved automatically.",
        assignment = { "Assign $it" },
        close = "Close", unavailable = "Unavailable", unassigned = "Unassigned",
        unassignedShort = "—", unavailableShort = "N/A",
        pressed = "Pressed", released = "Released",
        buttonLabel = { english.controllerButton(it.name, it.label) },
    )
