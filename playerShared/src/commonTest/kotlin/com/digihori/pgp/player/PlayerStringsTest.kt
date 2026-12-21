package com.digihori.pgp.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerStringsTest {
    @Test fun displayMenuAndHelpFollowLanguage() {
        val ja = PlayerStrings(true)
        val en = PlayerStrings(false)
        assertEquals(listOf("表示", "全画面表示", "液晶を拡大"), listOf(ja.display, ja.fullScreen, ja.enlarge))
        assertEquals(listOf("Display", "Full screen", "Enlarge display"), listOf(en.display, en.fullScreen, en.enlarge))
        assertEquals("PLAYER_HELP.md", ja.document("PLAYER_HELP"))
        assertEquals("PLAYER_HELP.en.md", en.document("PLAYER_HELP"))
        assertEquals("一時停止中", ja.cpuState("PAUSED"))
        assertEquals("PAUSED", en.cpuState("PAUSED"))
        assertEquals("A / Down", en.controllerButton("SOUTH", "A / 下"))
    }
}
