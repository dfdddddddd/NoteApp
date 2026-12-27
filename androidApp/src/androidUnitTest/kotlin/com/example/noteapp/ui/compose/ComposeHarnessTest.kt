package com.example.noteapp.ui.compose

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proof that composition itself can be driven here.
 *
 * Both faults reported from a device after milestone 4 were in composition - a keyboard view that
 * could not take focus, and a canvas that Compose skipped on a keystroke - and no test in this
 * project could see either, because nothing in it composed anything. This is the floor of that
 * gap: if this passes, the real composables can be driven on the JVM too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class ComposeHarnessTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theHarnessComposesAndRecomposes() {
        var counter by mutableIntStateOf(0)
        compose.setContent {
            Text(text = "count $counter", modifier = Modifier.testTag("label"))
        }

        compose.onNodeWithTag("label").assertTextEquals("count 0")
        counter = 1
        compose.onNodeWithTag("label").assertTextEquals("count 1")
    }
}
