package com.example.noteapp

import android.app.Application
import android.content.Context
import android.os.Looper
import com.example.noteapp.language.AppText
import org.robolectric.Shadows.shadowOf

/** The app without its library: only what [com.example.noteapp.language.appText] needs to find its words. */
class TestApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppText.startWith(this)
    }

    /**
     * What is still queued when a test ends is thrown away by Robolectric. Compose has one queue for
     * the process and marks it as on its way, so it would wait for that for ever, and no later test in
     * the same process would see a screen change. So the queue is worked off first.
     */
    override fun onTerminate() {
        shadowOf(Looper.getMainLooper()).idle()
        super.onTerminate()
    }
}
