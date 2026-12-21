package com.digihori.pgp.player.android

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerLanguageTest {
    @Test fun languageChangeUpdatesLabelsWithoutChangingStoredLayout() {
        val original = Locale.getDefault()
        try {
            val layout = PlayerHomeLayout.fromId("tiles")
            Locale.setDefault(Locale.JAPAN)
            assertEquals("タイル", layout.label)
            assertEquals("表示", playerText.display)
            assertEquals("未割当", playerControllerStrings.unassigned)
            Locale.setDefault(Locale.US)
            assertEquals("Tiles", layout.label)
            assertEquals("Display", playerText.display)
            assertEquals("Unassigned", playerControllerStrings.unassigned)
            assertEquals("tiles", layout.id)
            Locale.setDefault(Locale.UK)
            assertEquals("Enlarge display", playerText.enlarge)
        } finally {
            Locale.setDefault(original)
        }
    }
}
