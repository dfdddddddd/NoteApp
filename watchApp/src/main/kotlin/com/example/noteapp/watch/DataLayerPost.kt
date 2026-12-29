package com.example.noteapp.watch

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import java.io.InputStream
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What the phone has put into the Wearable Data Layer: see DataLayerLine of the phone app. For one [WatchShelf.takeIn]. */
class DataLayerPost(context: Context) : Post {
    private val data = Wearable.getDataClient(context)
    private val pictures = HashMap<WatchPlace.Page, Asset>()

    override suspend fun items(): List<Post.Item> {
        val all = Uri.Builder().scheme("wear").authority("*").path(WatchPlace.ROOT + "/").build()
        val items = data.getDataItems(all, DataClient.FILTER_PREFIX).await()
        try {
            return items.mapNotNull { item ->
                val map = DataMapItem.fromDataItem(item).dataMap
                when (val place = WatchPlace.parse(item.uri.path.orEmpty())) {
                    is WatchPlace.Note -> WatchNote.decode(place.note, map.getString(WatchPlace.NOTE_KEY).orEmpty())?.let { Post.Item.Note(it) }
                    is WatchPlace.Page -> {
                        map.getAsset(WatchPlace.PICTURE_KEY)?.let { pictures[place] = it }
                        Post.Item.Page(place, map.getString(WatchPlace.MARK_KEY).orEmpty())
                    }
                    null -> null
                }
            }
        } finally {
            items.release()
        }
    }

    override suspend fun picture(item: Post.Item.Page): InputStream? {
        val asset = pictures[item.place] ?: return null
        // With the phone out of reach it may never come. It is asked for again when the app is opened next.
        return withTimeoutOrNull(PATIENCE_MILLIS) { data.getFdForAsset(asset).await().inputStream }
    }

    private companion object { const val PATIENCE_MILLIS = 30_000L }
}
