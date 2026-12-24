package com.varuna.rustify.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryTabIndexTest {
    private fun visibleIndex(tabs: List<LibraryTab>, selected: LibraryTab): Int =
        tabs.indexOf(selected).takeIf { it >= 0 } ?: 0

    @Test
    fun filtered_tabs_use_visible_position_not_enum_ordinal() {
        val visible = listOf(
            LibraryTab.PLAYLISTS,
            LibraryTab.ALBUMS,
            LibraryTab.ARTISTS,
            LibraryTab.TRACKS,
            LibraryTab.LOCAL,
            LibraryTab.YANDEX
        )

        assertEquals(5, visibleIndex(visible, LibraryTab.YANDEX))
        assertEquals(6, LibraryTab.YANDEX.ordinal)
    }

    @Test
    fun hidden_selected_tab_uses_first_visible_position() {
        val visible = listOf(
            LibraryTab.PLAYLISTS,
            LibraryTab.ALBUMS,
            LibraryTab.ARTISTS,
            LibraryTab.TRACKS,
            LibraryTab.LOCAL
        )

        assertEquals(0, visibleIndex(visible, LibraryTab.YANDEX))
    }
}
