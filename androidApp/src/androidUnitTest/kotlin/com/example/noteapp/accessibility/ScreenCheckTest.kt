package com.example.noteapp.accessibility

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** That the check finds what it is there to find: one that never does would let every screen through. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenCheckTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun problemsOf(content: @Composable () -> Unit): List<String> {
        compose.setContent { Box(Modifier.size(600.dp).background(Color.White).padding(60.dp)) { content() } }
        return ScreenCheck.problems(compose)
    }

    private fun assertOnly(expected: String, found: List<String>) =
        assertTrue(found.isNotEmpty() && found.all { expected in it }, "wanted only '$expected', found $found")

    @Composable
    private fun Button(size: Int, name: String?, role: Role? = Role.Button) =
        Box(Modifier.size(size.dp).clickable(role = role) {}.semantics { if (name != null) contentDescription = name })

    @Test fun nothingIsWrongWithAGoodButton() = assertEquals(emptyList(), problemsOf { Row { Button(48, "One"); Button(48, "Two"); Text("Words", color = Color.Black) } })

    @Test fun aButtonWithoutAName() = assertTrue(problemsOf { Button(48, null) }.any { "no name" in it })

    @Test fun aButtonThatDoesNotSayItIsOne() = assertOnly("no role", problemsOf { Button(48, "One", role = null) })

    @Test fun smallButtonsSideBySide() = assertOnly("small", problemsOf { Row { Button(30, "One"); Button(30, "Two") } })

    @Test fun smallButtonsOneBelowTheOther() = assertOnly("small", problemsOf { Column { Button(30, "One"); Button(30, "Two") } })

    @Test fun aSmallButtonWithRoomAroundItIsFine() = assertEquals(emptyList(), problemsOf { Row { Button(30, "One"); Box(Modifier.size(20.dp)); Button(30, "Two") } })

    @Test fun faintWords() = assertOnly("faint", problemsOf { Text("Faint words here", color = Color(0xFF808080)) })

    @Test fun largeWordsMayBeFainter() = assertEquals(emptyList(), problemsOf { Text("Large", color = Color(0xFF808080), fontSize = 24.sp) })

    @Test fun aFaintPicture() = assertOnly("faint", problemsOf { AppIcon(Res.drawable.ic_add, "Add", tint = Color(0xFFBBBBBB)) })

    @Test fun wordsEndedWithDots() =
        assertOnly("cut (dots)", problemsOf { Text("Many more words than fit", Modifier.width(60.dp), color = Color.Black, maxLines = 1, overflow = TextOverflow.Ellipsis) })

    @Test fun wordsWithNoRoom() = assertOnly("cut (overflow", problemsOf { Text("Words", Modifier.size(100.dp, 6.dp), color = Color.Black, softWrap = false) })

    @Test fun aWordBrokenInTheMiddle() = assertOnly("broken word", problemsOf { Text("Incomprehensibilities", Modifier.width(50.dp), color = Color.Black) })
}
