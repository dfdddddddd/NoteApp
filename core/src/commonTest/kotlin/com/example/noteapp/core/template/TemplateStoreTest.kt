package com.example.noteapp.core.template

import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.newFakeFileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplateStoreTest {
    private val fileSystem = newFakeFileSystem()
    private val path = "/library/templates.json".toPath()
    private fun store(seed: Int = 1) = TemplateStore(fileSystem, path, Random(seed))
    private val mine = PageTemplate("ignored", "My form", background = BackgroundSpec.GRID_5MM)

    @Test
    fun withNothingSavedThePickerOffersTheBuiltIns() {
        val store = store()
        assertEquals(BuiltInTemplates.ALL, store.all())
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun aSavedTemplateGetsItsOwnIdAndSurvivesARestart() {
        val saved = store().save(mine)

        assertTrue(saved.id.startsWith(TemplateStore.USER_PREFIX))
        assertFalse(saved.isBuiltIn)
        val reloaded = store(seed = 2).also { it.load() }
        assertEquals(listOf(saved), reloaded.userTemplates.value)
        assertEquals(BuiltInTemplates.ALL + saved, reloaded.all())
    }

    @Test
    fun savingTwiceMakesTwoTemplates() {
        val store = store()
        val a = store.save(mine)
        val b = store.save(mine)
        assertTrue(a.id != b.id)
        assertEquals(2, store.userTemplates.value.size)
    }

    @Test
    fun aBlankNameBecomesAnUntitledOneAndALongNameIsCut() {
        val store = store()
        assertEquals(TemplateStore.DEFAULT_NAME, store.save(mine.copy(name = "   ")).name)
        assertEquals(PageTemplate.MAX_NAME_LENGTH, store.save(mine.copy(name = "x".repeat(500))).name.length)
    }

    @Test
    fun renamingAndDeletingWork() {
        val store = store()
        val saved = store.save(mine)

        assertTrue(store.rename(saved.id, "Renamed"))
        assertEquals("Renamed", store.userTemplates.value.single().name)
        assertTrue(store.delete(saved.id))
        assertTrue(store.userTemplates.value.isEmpty())
        assertTrue(store(seed = 3).also { it.load() }.userTemplates.value.isEmpty(), "the delete was not saved")
    }

    @Test
    fun aBuiltInCannotBeDeletedOrRenamed() {
        val store = store()
        assertFalse(store.delete(BuiltInTemplates.GRID.id))
        assertFalse(store.rename(BuiltInTemplates.GRID.id, "Mine now"))
        assertEquals(BuiltInTemplates.ALL, store.all())
    }

    @Test
    fun deletingSomethingThatIsNotThereIsNotAnError() {
        assertFalse(store().delete("user:nothing"))
    }

    @Test
    fun theListIsCappedKeepingTheNewest() {
        val store = store()
        repeat(TemplateStore.MAX_USER_TEMPLATES + 5) { store.save(mine.copy(name = "t$it")) }

        val names = store.userTemplates.value.map { it.name }
        assertEquals(TemplateStore.MAX_USER_TEMPLATES, names.size)
        assertEquals("t${TemplateStore.MAX_USER_TEMPLATES + 4}", names.last())
        assertFalse("t0" in names)
    }

    // ------------------------------------------------------------------ a damaged file

    @Test
    fun aFileThatDoesNotParseIsMovedAsideNotDeleted() {
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) { writeUtf8("{ this is not json") }

        val loaded = store().load()

        assertTrue(loaded.isEmpty())
        assertTrue(fileSystem.exists("/library/templates.json.damaged".toPath()), "the damaged file was destroyed")
        assertEquals("{ this is not json", fileSystem.read("/library/templates.json.damaged".toPath()) { readUtf8() })
    }

    @Test
    fun oneBadEntryDoesNotTakeTheOthersWithIt() {
        val good = store().save(mine)
        val text = fileSystem.read(path) { readUtf8() }
        // Put a nonsense entry in front of the good one.
        fileSystem.write(path) { writeUtf8(text.replace("\"templates\": [", "\"templates\": [ {\"id\": 5, \"name\": [] },")) }

        val loaded = store(seed = 9).load()

        assertEquals(listOf(good), loaded)
    }

    @Test
    fun aFileClaimingABuiltInIdIsNotTrusted() {
        val store = store()
        store.save(mine)
        val text = fileSystem.read(path) { readUtf8() }
        val forged = text.replace(Regex("\"id\": \"user:[A-Za-z0-9]+\""), "\"id\": \"builtin:grid\"")
        fileSystem.write(path) { writeUtf8(forged) }

        assertTrue(store(seed = 4).load().isEmpty(), "a user file shadowed a built-in")
    }

    @Test
    fun aTemplateWrittenByANewerVersionWithExtraFieldsStillLoads() {
        val saved = store().save(mine)
        val text = fileSystem.read(path) { readUtf8() }
        fileSystem.write(path) { writeUtf8(text.replace("\"name\": \"My form\"", "\"name\": \"My form\", \"futureField\": 42")) }

        assertEquals(listOf(saved), store(seed = 5).load())
    }

    @Test
    fun noPartialFileIsLeftBehindBySaving() {
        store().save(mine)
        assertFalse(fileSystem.exists("/library/templates.json.tmp".toPath()))
    }
}
