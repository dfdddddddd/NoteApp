package com.example.noteapp.platform

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/** What there is here and not everywhere. */
expect object Features {
    /** Colours taken from the wallpaper. */
    val systemColours: Boolean

    /** Something that reads handwriting. What another device has read is found everywhere. */
    val handwriting: Boolean

    /** Google Play services, which fetch the models there and can be missing or switched off. */
    val playServices: Boolean

    /** Bars of the system's own, which can be hidden. */
    val fullscreen: Boolean

    /** Recording sound beside the writing. */
    val recording: Boolean

    /** Cloud services to sync with. */
    val sync: Boolean

    /** Can be on mobile data, which costs. A computer that is on a phone's hotspot does not know it. */
    val mobileData: Boolean

    /** Signs in to a service in a browser beside the app, which can be closed without a word. */
    val browserBeside: Boolean

    /** Other apps to hand something to. Where there are none it is saved where the person says. */
    val sharing: Boolean

    /** Has a mouse first of all, whose pointer shows what a click will do. A pen has a pointer of its own. */
    val mouse: Boolean

    /** The hidden speed test. */
    val speedTest: Boolean

    /** Can be written on with an Apple Pencil, which is tapped and squeezed. */
    val pencil: Boolean
}

@Composable
expect fun systemColours(dark: Boolean): ColorScheme?

/** Going back: the system's gesture or button, or Esc on a keyboard. */
@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Says something in a line that goes away by itself, over whatever is on the screen. */
@Composable
expect fun rememberNotice(): (text: String) -> Unit

/** False while the screen is only made anew, for another language: then nobody has left. */
@Composable
expect fun rememberIsLeaving(): () -> Boolean

/** The hidden speed test, where [Features.speedTest] says there is one. */
@Composable
expect fun SpeedTest(onBack: () -> Unit)

/** Puts text where other apps can paste it from. [secret] keeps it out of what the system shows of it. */
expect fun copyText(label: String, text: String, secret: Boolean = false)

/** The clipboard that is shared with other apps, for pictures. */
interface PictureBoard {
    val hasPicture: Boolean

    /** Something that tells what is there now from what was there before; null when that cannot be said. */
    val token: String?

    /** The picture that is there, or null when it cannot be read. */
    suspend fun picture(): ByteArray?

    /** Offers a picture, and answers with its [token]. */
    suspend fun offer(bytes: ByteArray, extension: String): String?
}

@Composable
expect fun rememberPictureBoard(): PictureBoard
