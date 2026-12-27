package com.example.noteapp.recognition

import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.math.reading.InkMathRecognizer
import com.example.noteapp.core.math.reading.SymbolModel
import com.example.noteapp.core.recognition.InkStroke
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reads handwritten maths on the device itself, with the network that comes with the app. Nothing is sent anywhere.
 * The network is loaded when it is first needed and then kept: about two megabytes.
 */
class MathsReader(
    private val load: () -> ByteArray,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    private val turn = Mutex()
    private var recognizer: InkMathRecognizer? = null

    suspend fun read(ink: List<InkStroke>, corrections: List<SignCorrection> = emptyList()): MathReading? = withContext(work) {
        val ready = turn.withLock { recognizer ?: InkMathRecognizer(SymbolModel.read(load())).also { recognizer = it } }
        ready.read(ink, corrections)
    }

    companion object { const val MODEL: String = "maths/symbols.safetensors" }
}
