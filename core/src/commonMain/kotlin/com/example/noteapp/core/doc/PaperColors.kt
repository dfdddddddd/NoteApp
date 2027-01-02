package com.example.noteapp.core.doc

/** A paper colour that is offered by name. */
data class PaperChoice(val name: String, val color: ArgbColor)

object PaperColors {
    /** Light papers first, then the dark ones, which want a light pen. */
    val PRESETS: List<PaperChoice> = listOf(
        PaperChoice("White", ArgbColor.WHITE),
        PaperChoice("Ivory", ArgbColor.parse("#FFFBEF")),
        PaperChoice("Cream", ArgbColor.parse("#FAF0D7")),
        PaperChoice("Yellow", ArgbColor.parse("#FFF3B0")),
        PaperChoice("Peach", ArgbColor.parse("#FFE2CC")),
        PaperChoice("Pink", ArgbColor.parse("#FBDCE4")),
        PaperChoice("Lavender", ArgbColor.parse("#E8DFF6")),
        PaperChoice("Blue", ArgbColor.parse("#DAEAFA")),
        PaperChoice("Mint", ArgbColor.parse("#DBF1E2")),
        PaperChoice("Grey", ArgbColor.parse("#E4E6E9")),
        PaperChoice("Kraft", ArgbColor.parse("#D8BE98")),
        PaperChoice("Charcoal", ArgbColor.parse("#2B2D31")),
        PaperChoice("Navy", ArgbColor.parse("#1B2A41")),
        PaperChoice("Blackboard", ArgbColor.parse("#1F3A2E")),
        PaperChoice("Black", ArgbColor.BLACK),
    )

    /** Typed text nobody coloured, on dark paper. */
    val TEXT_ON_DARK: ArgbColor = ArgbColor.parse("#E3E2E6")

    /** A blue that can be read on white paper and on the same paper in the dark theme. */
    val INK_ON_BOTH: ArgbColor = ArgbColor.parse("#1976D2")

    /** The colour for text nobody coloured, on [paper]. */
    fun inkOn(paper: ArgbColor): ArgbColor = if (paper.isLightPaper) ArgbColor.BLACK else TEXT_ON_DARK
}

/** Whether black writing can be read on paper of this colour. */
val ArgbColor.isLightPaper: Boolean get() = ColorMath.contrastingInk(this) == ArgbColor.BLACK

/**
 * The same ruling on paper of another colour.
 *
 * White paper goes dark with a dark theme. Any other colour was asked for, and is shown as it was
 * picked; *Darken in dark theme* in the page's setup turns that back on. Paper is never see-through.
 */
fun BackgroundSpec.withPaperColor(color: ArgbColor): BackgroundSpec {
    val solid = color.withAlpha(0xFF)
    return copy(paperColor = solid, invertInDarkTheme = solid == ArgbColor.WHITE)
}
