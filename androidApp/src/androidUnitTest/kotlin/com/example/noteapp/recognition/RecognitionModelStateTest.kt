package com.example.noteapp.recognition

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Test
import kotlin.test.assertEquals

class RecognitionModelStateTest {

    private class FakeModels(val downloaded: MutableSet<String> = mutableSetOf(), var succeed: Boolean = true) : RecognitionModels {
        var downloads = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun isDownloaded(tag: String) = tag in downloaded
        override suspend fun download(tag: String): Boolean {
            downloads++
            gate?.await()
            if (succeed) downloaded += tag
            return succeed
        }
        override suspend fun delete(tag: String) { downloaded -= tag }
    }

    private var mayDownload = true

    private fun state(models: FakeModels) =
        RecognitionModelState(models, CoroutineScope(Dispatchers.Unconfined), listOf("en", "cs")) { mayDownload }

    @Test
    fun refreshShowsWhichModelsAreOnTheDevice() {
        val s = state(FakeModels(mutableSetOf("cs")))
        s.refresh()
        assertEquals(mapOf("en" to ModelStatus.NOT_DOWNLOADED, "cs" to ModelStatus.DOWNLOADED), s.statuses.value)
    }

    @Test
    fun aDownloadThatWorksEndsDownloaded() {
        val m = FakeModels()
        val s = state(m)
        s.download("en")
        assertEquals(ModelStatus.DOWNLOADED, s.statuses.value["en"])
        assertEquals(1, m.downloads)
    }

    @Test
    fun aDownloadThatFailsSaysSoInsteadOfPretending() {
        val s = state(FakeModels(succeed = false))
        s.download("en")
        assertEquals(ModelStatus.FAILED, s.statuses.value["en"])
    }

    @Test
    fun aDownloadInProgressIsNotStartedTwice() {
        val m = FakeModels().apply { gate = CompletableDeferred() }
        val s = state(m)
        s.download("en")
        assertEquals(ModelStatus.DOWNLOADING, s.statuses.value["en"])
        s.download("en")
        assertEquals(1, m.downloads)
        m.gate!!.complete(Unit)
        assertEquals(ModelStatus.DOWNLOADED, s.statuses.value["en"])
    }

    @Test
    fun aModelAlreadyHereIsNotDownloadedAgain() {
        val m = FakeModels(mutableSetOf("en"))
        val s = state(m)
        s.refresh()
        s.download("en")
        assertEquals(0, m.downloads)
    }

    @Test
    fun refreshDoesNotOverwriteADownloadUnderway() {
        val m = FakeModels().apply { gate = CompletableDeferred() }
        val s = state(m)
        s.download("en")
        s.refresh()
        assertEquals(ModelStatus.DOWNLOADING, s.statuses.value["en"])
    }

    @Test
    fun removingAModelMakesItNotDownloaded() {
        val s = state(FakeModels(mutableSetOf("en")))
        s.refresh()
        s.delete("en")
        assertEquals(ModelStatus.NOT_DOWNLOADED, s.statuses.value["en"])
    }

    @Test
    fun aFailedDownloadCanBeRetried() {
        val m = FakeModels(succeed = false)
        val s = state(m)
        s.download("en")
        m.succeed = true
        s.download("en")
        assertEquals(ModelStatus.DOWNLOADED, s.statuses.value["en"])
    }

    @Test
    fun aModelThatIsNeededIsFetchedUnaskedUnlessThatCostsSomething() {
        val m = FakeModels()
        mayDownload = false
        val s = state(m)
        s.ensure("en")
        assertEquals(0, m.downloads)
        assertEquals(ModelStatus.NOT_DOWNLOADED, s.statuses.value["en"])
        mayDownload = true
        s.ensure("en")
        assertEquals(ModelStatus.DOWNLOADED, s.statuses.value["en"])
        s.ensure("en")
        assertEquals(1, m.downloads)
    }

    @Test
    fun whoeverNeedsTheModelWaitsForTheDownloadAlreadyUnderway() = kotlinx.coroutines.runBlocking {
        val m = FakeModels().apply { gate = CompletableDeferred() }
        val s = state(m)
        s.download("en")
        var got: Boolean? = null
        val waiter = CoroutineScope(Dispatchers.Unconfined).launch { got = s.obtain("en") }
        assertEquals(null, got)
        m.gate!!.complete(Unit)
        waiter.join()
        assertEquals(true, got)
        assertEquals(1, m.downloads)
    }

    @Test
    fun aFailureIsStillShownAfterLookingAgain() {
        val s = state(FakeModels(succeed = false))
        s.download("en")
        s.refresh()
        assertEquals(ModelStatus.FAILED, s.statuses.value["en"])
    }
}
