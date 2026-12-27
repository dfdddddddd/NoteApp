package com.example.noteapp.export

import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.ExportResolution
import com.example.noteapp.core.export.PageSelection
import com.example.noteapp.platform.File

/** What the person chose on the export sheet. */
data class ExportOptions(
    val format: ExportFormat = ExportFormat.PDF,
    val selection: PageSelection = PageSelection.All,
    /** Resolution of a picture export, in dots per inch. */
    val dpi: Int = ExportResolution.DEFAULT_DPI,
    /** False for a picture on a transparent ground (PNG only; a JPEG has no transparency). */
    val includePaper: Boolean = true,
    val jpegQuality: Int = 90,
    /** Whether a text export starts with the note's title. */
    val includeTitle: Boolean = true,
    /** A folder name under the staging directory, to keep this note's files apart in a batch. */
    val stagingGroup: String = "",
)

/** One file an export produced, staged and ready to share or save. */
class StagedExport(val fileName: String, val mimeType: String, val file: File)

/** What an export produced, and what it could not do exactly. */
class ExportOutcome(
    val files: List<StagedExport>,
    /** Things the person should be told - a picture drawn smaller than asked, a fallback taken. */
    val warnings: List<String> = emptyList(),
    /** Set instead of files when there was nothing to export, and why. */
    val nothingToExport: String? = null,
)
