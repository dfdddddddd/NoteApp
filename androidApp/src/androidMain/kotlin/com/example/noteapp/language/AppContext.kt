package com.example.noteapp.language

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources

/** For what takes a context to find its words with. */
fun appContext(): Context = AppLanguages.localised(AppText.context)

internal fun appResources(): Resources = appContext().resources

/** Where [appText] reads from: the application's own context, which lives exactly as long as the process. */
object AppText {
    @SuppressLint("StaticFieldLeak")
    internal lateinit var context: Context
        private set

    /** First thing in the application, before anything can want to say something. */
    fun startWith(application: Context) {
        context = application
    }
}
