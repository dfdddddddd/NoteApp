package com.example.noteapp.core.workspace

import kotlinx.serialization.Serializable

/**
 * The limits on a workspace, in one place.
 *
 * These are product decisions rather than arithmetic, which is why they are a value with defaults
 * rather than constants: a tablet and a phone want different answers, the tests want to reach the
 * edges without building twenty tabs, and a user setting can be wired to any of them later without
 * touching a call site.
 */
@Serializable
data class WorkspacePolicy(
    /**
     * How many panes may share the screen.
     *
     * Four is a 2x2 on a tablet and is already more than the spec's "split screen" asks for. The
     * limit exists because each visible pane is a live editor with its own render caches, so panes
     * cost what tabs do not.
     */
    val maxLeaves: Int = 4,
    /**
     * Tabs in one strip.
     *
     * Generous, because a background tab costs a row in a list and a held-open note. The cap is
     * here so that a stuck "open" gesture cannot grow the session file without bound.
     */
    val maxTabsPerPane: Int = 24,
    /** Closed tabs remembered for reopening. */
    val maxClosedTabs: Int = 10,
    /**
     * The least of a split's axis one child may take.
     *
     * Keeps a dragged divider from leaving a pane too narrow to show a tab strip, and - with
     * [minPaneDp] - is why a divider cannot be used to hide a pane instead of closing it.
     */
    val minFraction: Float = 0.2f,
    /**
     * The narrowest a pane may be, in density-independent pixels.
     *
     * A pane holds a page of paper and a tab strip, so below some width it stops being a view of
     * a note and becomes a sliver; that width is the only reason [splitFits] ever says no.
     *
     * 180 dp is about half a phone in portrait, which is the smallest split anyone has asked for
     * and is still wide enough for a column of a page at a readable zoom. It used to be 320 - the
     * narrowest phone Android ships - which sounds defensible until you notice it makes a
     * side-by-side split impossible on the very device the app is built for.
     */
    val minPaneDp: Float = 180f,
) {
    fun clampFraction(fraction: Float): Float =
        fraction.coerceIn(minFraction, 1f - minFraction)

    /**
     * Whether a pane measuring [paneExtentDp] along the split's axis can become two.
     *
     * The app asks this before offering or performing a split, so a pane too narrow to halve
     * simply has no split to offer rather than a split that produces two useless columns. The
     * decision is here, in shared code, so the menu's enabled state, the drop zones and the
     * keyboard shortcut cannot disagree about it.
     *
     * The question is about *that pane*, not about the window, and this is the second version of
     * it. The first asked whether the window could hold `panes + 1` of the minimum along the axis,
     * which is only the same question while every pane is a column of the window: split a window
     * in half horizontally and then try to halve the lower half vertically, and the old form
     * demanded three minimum *widths* of the window for a split that in fact needed two of them
     * from a pane as wide as the window itself. So a 2x2 was unreachable on any device. A pane's
     * measured size has every ancestor split already accounted for in it, which is why nothing
     * here counts panes any more.
     */
    fun splitFits(paneExtentDp: Float): Boolean = paneExtentDp >= minPaneDp * 2f
}
