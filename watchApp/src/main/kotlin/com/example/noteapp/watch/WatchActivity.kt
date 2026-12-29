package com.example.noteapp.watch

import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class WatchApplication : Application() {
    /** One for the screens and for what arrives, so that the screens know of it. */
    val shelf: WatchShelf by lazy { WatchShelf(File(filesDir, "notes")) }

    /** Never throws: with nothing to be had from the system, what is here stays as it is. */
    suspend fun takeIn() = trying("take in what the phone has sent") { shelf.takeIn(DataLayerPost(this)) }

    /** The phone sends by itself what has changed; this is for when it has missed something, such as a watch that is new. */
    suspend fun askThePhone() = trying("ask the phone") {
        for (node in Wearable.getNodeClient(this).connectedNodes.await()) {
            Wearable.getMessageClient(this).sendMessage(node.id, WatchPlace.PLEASE, null).await()
        }
    }

    private suspend fun trying(what: String, work: suspend () -> Unit) = withContext(Dispatchers.IO) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w("NoteApp", "Could not $what", e)
        } catch (e: com.google.android.gms.common.api.ApiException) {
            // No Google Play services, or no phone.
            Log.w("NoteApp", "Could not $what", e)
        }
        Unit
    }
}

class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WatchApplication
        setContent { WatchApp(app.shelf, onLeave = ::finish) }
    }

    override fun onStart() {
        super.onStart()
        val app = application as WatchApplication
        lifecycleScope.launch { app.takeIn(); app.askThePhone() }
    }
}

/** Called by the system, also with the app closed, when the phone has sent or removed something. */
class WatchPostService : WearableListenerService() {
    // The system calls this on a thread of its own, and keeps the service only until it returns.
    override fun onDataChanged(events: DataEventBuffer) = runBlocking { (application as WatchApplication).takeIn() }
}
