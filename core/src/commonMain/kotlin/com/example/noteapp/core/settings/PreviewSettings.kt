package com.example.noteapp.core.settings

import kotlinx.serialization.Serializable

/** How big a note's picture is in the library's list. */
@Serializable
enum class PreviewSize { OFF, SMALL, LARGE }

/** Which page of a note its picture shows. */
@Serializable
enum class PreviewPage { FIRST, LAST_VIEWED, CHOSEN }

@Serializable
enum class PreviewShape { PAGE, SQUARE }

@Serializable
enum class SidebarSize { SMALL, MEDIUM, LARGE }

/** The small pictures of pages: a note's in the library, and each page's in the editor's sidebar. */
@Serializable
data class PreviewSettings(
    val size: PreviewSize = PreviewSize.SMALL,
    val page: PreviewPage = PreviewPage.FIRST,
    val shape: PreviewShape = PreviewShape.PAGE,
    /** Show paper light in a dark theme too. Otherwise it looks as it does in the note. */
    val alwaysLight: Boolean = false,
    val sidebarSize: SidebarSize = SidebarSize.MEDIUM,
    val sidebarTwoColumns: Boolean = false,
    val pageNumbers: Boolean = true,
    /** Whether the sidebar is open, where there is the width to leave it open. */
    val sidebarShown: Boolean = true,
)
