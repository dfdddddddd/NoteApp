package com.example.noteapp.language

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ChosenLanguageTest {
    private val before = Locale.getDefault()

    @AfterTest fun putBack() { AppLanguage.choose(null); Locale.setDefault(before) }

    /** The settings are where a language is chosen: they stay open, and are drawn in it. */
    @Test
    fun whatWasOpenStaysOpenInAnotherLanguage() = runTest(UnconfinedTestDispatcher()) {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        lateinit var open: MutableState<Boolean>
        val drawnIn = mutableListOf<String?>()
        val composition = Composition(Nothing, recomposer)
        composition.setContent {
            InChosenLanguage {
                open = rememberSaveable { mutableStateOf(false) }
                androidx.compose.runtime.remember { drawnIn += AppLanguage.chosen }
            }
        }
        open.value = true
        for (tag in listOf("cs", null, "en")) {
            AppLanguage.choose(tag)
            Snapshot.sendApplyNotifications()
            clock.sendFrame(0)
            assertTrue(open.value, "after choosing $tag")
        }
        assertEquals(listOf(null, "cs", null, "en"), drawnIn)
        composition.dispose()
        recomposer.close()
    }

    /** Draws nothing: what is remembered is all there is to see. */
    private object Nothing : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
}
