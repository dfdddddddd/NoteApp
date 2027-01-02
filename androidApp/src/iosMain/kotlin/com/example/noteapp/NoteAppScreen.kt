package com.example.noteapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import com.example.noteapp.core.platform.SealedBoxes
import com.example.noteapp.di.AppleFolders
import com.example.noteapp.di.startApp
import com.example.noteapp.language.AppLanguage
import com.example.noteapp.language.InChosenLanguage
import com.example.noteapp.platform.AppScreen
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.UrlRef
import com.example.noteapp.recognition.InkReader
import com.example.noteapp.ui.note.ink.PencilVibration
import com.example.noteapp.ui.note.ink.listenToPencil
import platform.Foundation.NSURL
import platform.UIKit.UIViewController

/** The app, as the Swift that starts it sees it: see `iosApp/iosApp/NoteAppMain.swift`. */
class NoteAppScreen(boxes: SealedBoxes, reader: InkReader?, private val vibration: PencilVibration) {
    private var pending by mutableStateOf<FileRef?>(null)
    private var invite by mutableStateOf<String?>(null)

    init {
        val folders = AppleFolders.ofThisDevice()
        AppLanguage.startWith(folders.kept / "language")
        startApp(folders, boxes, reader)
    }

    fun makeScreen(): UIViewController = ComposeUIViewController {
        InChosenLanguage { AppWindow(pending, onImportHandled = { pending = null }, invite, onInviteHandled = { invite = null }) }
    }.also {
        AppScreen.root = it
        listenToPencil(it.view, vibration)
    }

    /** A `.inknote` that was tapped in Files, in a mail or in another app, or an invitation the camera has read. */
    fun open(url: NSURL) { if (url.isFileURL()) pending = UrlRef(url) else invite = url.absoluteString }
}
