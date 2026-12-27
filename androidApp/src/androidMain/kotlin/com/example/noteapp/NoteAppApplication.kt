package com.example.noteapp

import android.app.Application
import android.content.Context
import com.example.noteapp.language.AppText
import com.example.noteapp.storage.StorageStartup

class NoteAppApplication : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppText.startWith(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Chooses where the library lives and starts the dependency container with it - at once when
        // the library is already where it belongs, otherwise after the person has chosen or the notes
        // have moved. See StorageStartup. Android's own auto-backup stays off: a note library quickly
        // exceeds its 25 MB quota, and sync (milestone 9) is what gets notes off the device.
        StorageStartup.begin(this)
    }
}
