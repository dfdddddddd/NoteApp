package com.example.noteapp.ui.system

import androidx.compose.runtime.Composable

/** Keeps the system's bars hidden while a sheet, a dialog or a menu is open. Call it anywhere in its content. */
@Composable
expect fun KeepFullscreen()

/** Keeps what is on screen out of screenshots and out of the list of open apps, where that can be done. */
@Composable
expect fun SecureScreen(active: Boolean)

/** Asks for the display's fastest rate while this is on screen. */
@Composable
expect fun HighRefreshRateEffect()
