package com.varuna.rustify.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryTabIndexTest {
    @Test
    fun yandex_tab_uses_its_visible_index_when_optional_tabs_are_hidden() {
        val visible = listOf(
            LibraryTab.PLAYLISTS,
            LibraryTab.ALBUMS,
            LibraryTab.ARTISTS,
            LibraryTab.TRACKS,
            LibraryTab.LOCAL,
            LibraryTab.YANDEX
        )

        assertEquals(5, visibleLibraryTabIndex(visible, LibraryTab.YANDEX))
    }

    @Test
    fun hidden_selected_tab_falls_back_to_first_visible_tab() {
        val visible = listOf(
            LibraryTab.PLAYLISTS,
            LibraryTab.ALBUMS,
            LibraryTab.ARTISTS,
            LibraryTab.TRACKS,
            LibraryTab.LOCAL
        )

        assertEquals(0, visibleLibraryTabIndex(visible, LibraryTab.YANDEX))
    }
}
