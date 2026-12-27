package com.example.noteapp.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.luminance
import org.junit.Test
import kotlin.test.assertTrue

class AppColorsTest {

    @Test
    fun theLibrarysPanelIsDarkerThanTheNotesBesideItByDayAndByNight() {
        for (dark in listOf(false, true)) {
            val scheme = if (dark) darkColorScheme() else lightColorScheme()
            val colors = AppColors.of(scheme, dark)
            assertTrue(colors.side.luminance() < colors.ground.luminance(), "dark: $dark")
            assertTrue((colors.ground.luminance() + 0.05f) / (colors.side.luminance() + 0.05f) > 1.05f, "dark: $dark - nobody would see it")
        }
    }
}
