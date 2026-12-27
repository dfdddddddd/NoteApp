package com.example.noteapp.core.math

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okio.FileSystem
import okio.Path

/** Something to be written by hand, so that what reads it can be told what it says. */
data class MathPrompt(val id: String, val level: Level, val latex: String) {
    enum class Level { SCHOOL, UPPER_SCHOOL, UNIVERSITY, WORKING }
}

/**
 * What a person is asked to write: every digit, the usual letters and signs, and each way two things
 * can stand to each other, from school to university. An id stays with its text for good, because
 * samples are kept by it: what changes gets a new one.
 */
object MathPrompts {
    val ALL: List<MathPrompt> = buildList {
        fun level(level: MathPrompt.Level, letter: Char, vararg latex: String) = latex.forEachIndexed { i, text -> add(MathPrompt("$letter${(i + 1).toString().padStart(2, '0')}", level, text)) }
        level(
            MathPrompt.Level.SCHOOL, 'a',
            "3x+5=20", "7-4=3", "12\\cdot 6=72", "x=-8", "\\frac{1}{2}+\\frac{3}{4}", "2(x-9)=10", "x^2=49", "\\sqrt{81}=9",
            "0.75\\cdot 40=30", "a^2+b^2=c^2", "5x-3\\le 17", "\\frac{x+1}{3}=\\frac{2x}{5}", "20\\%", "S=\\pi r^2", "4:2+8", "(a+b)^2=a^2+2ab+b^2",
        )
        level(
            MathPrompt.Level.UPPER_SCHOOL, 'b',
            "x_{1,2}=\\frac{-b\\pm\\sqrt{b^2-4ac}}{2a}", "\\sin^2 x+\\cos^2 x=1", "\\log_2 8=3", "y=kx+q", "|x-3|>2", "\\sqrt[3]{27}", "\\alpha+\\beta+\\gamma=180^{\\circ}",
            "F=ma", "v=\\frac{\\Delta s}{\\Delta t}", "E=\\frac{1}{2}mv^2", "a_n=a_1+(n-1)d", "\\binom{n}{k}=\\frac{n!}{k!(n-k)!}", "x\\in(-1;5]", "\\vec{u}\\cdot\\vec{v}=0",
            "\\lambda=\\frac{h}{p}", "\\begin{cases}2x+y=7\\\\x-y=2\\end{cases}",
        )
        level(
            MathPrompt.Level.UNIVERSITY, 'c',
            "\\int_0^1 x^2\\,dx=\\frac{1}{3}", "\\frac{dy}{dx}=2x", "\\lim_{x\\to 0}\\frac{\\sin x}{x}=1", "\\sum_{n=1}^{\\infty}\\frac{1}{n^2}=\\frac{\\pi^2}{6}",
            "f'(x)=e^{-x^2}", "\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}", "\\frac{\\partial f}{\\partial x}+\\frac{\\partial f}{\\partial y}", "\\int\\frac{1}{x}\\,dx=\\ln|x|+C",
            "e^{i\\varphi}=\\cos\\varphi+i\\sin\\varphi", "\\oint\\vec{E}\\cdot\\mathrm{d}\\vec{S}=\\frac{Q}{\\varepsilon_0}", "\\begin{vmatrix}a&b\\\\c&d\\end{vmatrix}=ad-bc", "\\nabla\\cdot\\vec{B}=0",
        )
        level(
            MathPrompt.Level.WORKING, 'd',
            "3x+5=20\\\\3x=15\\\\x=5",
            "2(x-1)=x+4\\\\2x-2=x+4\\\\x=6",
            "x^2-5x+6=0\\\\(x-2)(x-3)=0\\\\x_1=2,x_2=3",
            "\\int_0^2 3x^2\\,dx=[x^3]_0^2\\\\=8-0\\\\=8",
        )
    }
}

/** One stroke of a sample, in the units it was written in, to a hundredth, and the milliseconds since the sample's first point. */
@Serializable
data class SampleStroke(val x: List<Float>, val y: List<Float>, val t: List<Long>)

/** What was written for a [MathPrompt]. It says nothing of who wrote it, or when. */
@Serializable
data class MathSample(val id: String, val latex: String, val strokes: List<SampleStroke>) {
    fun ink(): List<InkStroke> = strokes.mapIndexed { i, stroke -> InkStroke("$id-$i", stroke.x.toFloatArray(), stroke.y.toFloatArray(), stroke.t.toLongArray()) }
}

/** All samples in one text, to be handed to whoever compares recognisers. */
@Serializable
data class MathSampleSet(val version: Int = 1, val samples: List<MathSample>)

/** The samples on this device, a file for each. A new one takes the place of the one before it. */
class MathSampleStore(private val files: FileSystem, private val root: Path) {

    fun written(): Set<String> = MathPrompts.ALL.map { it.id }.filterTo(LinkedHashSet()) { files.exists(path(it)) }

    /** Null for one that was never written, or cannot be read. */
    fun load(prompt: MathPrompt): MathSample? = runCatching {
        NoteJson.decodeFromString(MathSample.serializer(), files.read(path(prompt.id)) { readUtf8() })
    }.getOrNull()?.takeIf { it.latex == prompt.latex }

    /** Keeps what was written for [prompt]; with nothing written, there is no sample. */
    fun save(prompt: MathPrompt, strokes: List<InkStroke>) {
        val path = path(prompt.id)
        if (strokes.isEmpty()) return files.delete(path, mustExist = false)
        val start = strokes.minOf { it.timeMillis.firstOrNull() ?: 0 }
        val sample = MathSample(prompt.id, prompt.latex, strokes.map { s -> SampleStroke(s.x.map(::hundredths), s.y.map(::hundredths), s.timeMillis.map { it - start }) })
        files.createDirectories(root)
        val partial = root / "${prompt.id}.tmp"
        files.write(partial) { writeUtf8(NoteJson.encodeToString(sample)) }
        files.atomicMove(partial, path)
    }

    /** The text of the one file that all of them go out in. */
    fun export(): String = NoteJson.encodeToString(MathSampleSet.serializer(), set())

    fun set(): MathSampleSet = MathSampleSet(samples = MathPrompts.ALL.mapNotNull(::load))

    fun deleteAll() = files.deleteRecursively(root, mustExist = false)

    private fun path(id: String) = root / "$id.json"
    private fun hundredths(value: Float) = (value * 100).roundToInt() / 100f
}
