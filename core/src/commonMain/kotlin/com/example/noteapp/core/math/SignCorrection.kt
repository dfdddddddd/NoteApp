package com.example.noteapp.core.math

import kotlinx.serialization.Serializable

/** What a person said of some strokes that were read as maths. It counts for more than anything the recogniser thinks. */
@Serializable
data class SignCorrection(
    val strokeIds: List<String>,
    /** The sign they are, as LaTeX. Null when it was only said that they are one sign, or that they are not. */
    val sign: String? = null,
    /** They are not one sign, but several. */
    val apart: Boolean = false,
)

/** What was put right in the maths of one note, by the strokes it was said of. Stored in `index/maths.json`. */
@Serializable
data class NoteMaths(val version: Int = 1, val corrections: List<SignCorrection> = emptyList()) {

    /** What was said earlier of any of the same strokes no longer counts, or the two could contradict each other. */
    fun with(correction: SignCorrection): NoteMaths = without(correction.strokeIds).let { it.copy(corrections = it.corrections + correction) }

    fun without(strokeIds: Collection<String>): NoteMaths = strokeIds.toSet().let { gone -> copy(corrections = corrections.filter { it.strokeIds.none(gone::contains) }) }

    /** Only what is about [strokeIds]. */
    fun about(strokeIds: Collection<String>): List<SignCorrection> = strokeIds.toSet().let { here -> corrections.filter { here.containsAll(it.strokeIds) } }
}
