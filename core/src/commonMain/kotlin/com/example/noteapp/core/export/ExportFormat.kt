package com.example.noteapp.core.export

/**
 * What a note can be exported as.
 *
 * [INKNOTE] is the note itself (the package the library already exports); the rest are documents
 * and pictures made *from* a note, which cannot be opened back into one. The list is the choice
 * the export sheet offers, in the order it offers it.
 */
enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val label: String,
    /** Whether one export is one file per page rather than one file for the note. */
    val filePerPage: Boolean,
    /** Whether the output is a picture of the page, so a resolution applies. */
    val isPicture: Boolean,
) {
    PDF("pdf", "application/pdf", "PDF", filePerPage = false, isPicture = false),
    PNG("png", "image/png", "PNG image", filePerPage = true, isPicture = true),
    JPEG("jpg", "image/jpeg", "JPEG image", filePerPage = true, isPicture = true),
    DOCX(
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "Word document",
        filePerPage = false,
        isPicture = false,
    ),
    TXT("txt", "text/plain", "Plain text", filePerPage = false, isPicture = false),
    ;

    /** Whether this format carries the page's *look* (paper, ink, pictures), not just its words. */
    val carriesLayout: Boolean get() = this == PDF || isPicture
}
