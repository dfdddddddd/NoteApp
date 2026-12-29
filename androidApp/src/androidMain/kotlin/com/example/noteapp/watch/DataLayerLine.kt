package com.example.noteapp.watch

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

/**
 * The Wearable Data Layer. What is put into it stays there, and the system brings it to the watch over
 * Bluetooth or Wi-Fi when it can; the app need not be running for that. Only an app with the same id that
 * is signed with the same key can read it there.
 */
class DataLayerLine(private val context: Context) : WatchLine {
    private val data get() = Wearable.getDataClient(context)

    override suspend fun hasWatch(): Boolean =
        Wearable.getCapabilityClient(context).getCapability(WatchPlace.CAPABILITY, CapabilityClient.FILTER_ALL).await().nodes.isNotEmpty()

    override suspend fun there(): WatchLine.There {
        val notes = HashMap<String, WatchNote>()
        val pages = HashMap<WatchPlace.Page, String>()
        val items = data.getDataItems(at(WatchPlace.ROOT + "/"), DataClient.FILTER_PREFIX).await()
        try {
            for (item in items) {
                val map = DataMapItem.fromDataItem(item).dataMap
                when (val place = WatchPlace.parse(item.uri.path.orEmpty())) {
                    // One that cannot be read is listed all the same, so that it is replaced or removed.
                    is WatchPlace.Note -> notes[place.note] = WatchNote.decode(place.note, map.getString(WatchPlace.NOTE_KEY).orEmpty())
                        ?: WatchNote(place.note, "", 0, emptyList(), isWhole = false)
                    is WatchPlace.Page -> pages[place] = map.getString(WatchPlace.MARK_KEY).orEmpty()
                    null -> Unit
                }
            }
        } finally {
            items.release()
        }
        return WatchLine.There(notes, pages)
    }

    override suspend fun put(note: WatchNote) = put(WatchPlace.Note(note.id)) { it.dataMap.putString(WatchPlace.NOTE_KEY, note.encode()) }

    override suspend fun put(note: String, page: WatchPage, picture: ByteArray) = put(WatchPlace.Page(note, page.id)) {
        it.dataMap.putString(WatchPlace.MARK_KEY, page.mark)
        it.dataMap.putAsset(WatchPlace.PICTURE_KEY, Asset.createFromBytes(picture))
    }

    private suspend fun put(place: WatchPlace, fill: (PutDataMapRequest) -> Unit) {
        // Urgent, or the system may keep it back for half an hour, and a person who has just chosen a note looks for it.
        data.putDataItem(PutDataMapRequest.create(place.path).also(fill).asPutDataRequest().setUrgent()).await()
    }

    override suspend fun remove(place: WatchPlace) {
        data.deleteDataItems(at(place.path), DataClient.FILTER_LITERAL).await()
        if (place is WatchPlace.Note) data.deleteDataItems(at(place.path + "/"), DataClient.FILTER_PREFIX).await()
    }

    /** On whichever device it was put. */
    private fun at(path: String): Uri = Uri.Builder().scheme("wear").authority("*").path(path).build()
}
