package com.example.noteapp.language

import android.icu.text.PluralRules
import androidx.test.core.app.ApplicationProvider
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.export.PageRange
import com.example.noteapp.core.template.BuiltInTemplates
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/** What keeps a language whole: a text missing or misspelt in one file fails here, not on a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class LanguagesTest {

    private class Texts(val single: Map<String, String>, val counted: Map<String, Map<String, String>>)

    private val res = File("src/commonMain/composeResources")
    private val english = read(File(res, "values/strings.xml"))
    private val translations: Map<String, Texts> = res.listFiles()!!
        .filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        .associate { it.name.removePrefix("values-") to read(File(it, "strings.xml")) }

    private fun read(file: File): Texts {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        fun Element.all(tag: String) = getElementsByTagName(tag).let { found -> (0 until found.length).map { found.item(it) as Element } }
        return Texts(
            root.all("string").associate { it.getAttribute("name") to it.textContent },
            root.all("plurals").associate { set -> set.getAttribute("name") to set.all("item").associate { it.getAttribute("quantity") to it.textContent } },
        )
    }

    /** `%1$s` and the like, sorted, because a translation may use them in another order. */
    private fun marks(text: String) = Regex("%(\\d+\\$)?[a-z]").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun theLanguagesOfferedAreTheOnesTranslated() {
        val offered = AppLanguages.offered(ApplicationProvider.getApplicationContext())
        assertEquals((translations.keys + "en").toSet(), offered.toSet())
        assertTrue("cs" in offered)
    }

    @Test
    fun everyLanguageSaysEverythingWithTheSameBlanksToFill() {
        for ((language, texts) in translations) {
            assertEquals(english.single.keys, texts.single.keys, language)
            assertEquals(english.counted.keys, texts.counted.keys, language)
            for ((name, text) in texts.single) {
                assertTrue(text.isNotBlank(), "$language: $name is empty")
                assertEquals(marks(english.single.getValue(name)), marks(text), "$language: $name")
            }
        }
    }

    @Test
    fun everyCountHasTheFormsItsLanguageNeeds() {
        for ((language, texts) in translations + ("en" to english)) {
            val needed = PluralRules.forLocale(Locale.forLanguageTag(language)).keywords
            for ((name, forms) in texts.counted) {
                assertEquals(needed, forms.keys, "$language: $name")
                val marks = marks(english.counted.getValue(name).getValue("other"))
                assertTrue(forms.filterKeys { it != "one" }.values.all { marks(it) == marks }, "$language: $name")
            }
        }
    }

    @Test
    fun namesTheCoreGivesInEnglishAllHaveAText() {
        assertEquals(emptyList(), PaperColors.PRESETS.map { it.name }.filter { it !in PAPER_NAMES })
        val said = BuiltInTemplates.ALL.flatMap { template ->
            listOf(template.name, template.description) + template.texts.flatMap { box -> box.paragraphs.map { it.text } }
        }
        assertEquals(emptyList(), said.filter { it.isNotBlank() && it !in TEMPLATE_WORDS })
    }

    @Test
    @Config(qualifiers = "cs")
    fun coreNamesAndCountsComeOutInCzech() {
        assertEquals("Krémová", PaperColors.PRESETS.single { it.name == "Cream" }.shownName())
        val planner = BuiltInTemplates.ALL.single { it.name == "Weekly planner" }.inAppLanguage()
        assertEquals("Týdenní plán", planner.name)
        assertTrue(planner.texts.any { box -> box.paragraphs.any { it.text == "Pondělí" } })
        assertEquals("Poznámka nemá stránku 12.", (PageRange.parse("12", 10) as PageRange.Result.Invalid).message())
        assertEquals("„5-2“ jde pozpátku.", (PageRange.parse("5-2", 10) as PageRange.Result.Invalid).message())
        assertEquals(
            listOf("1 stránka", "3 stránky", "5 stránek"),
            listOf(1, 3, 5).map { appCount(Res.plurals.note_page_count, it) },
        )
        assertEquals("Němčina", AppLanguages.nameOf("de"))
    }

    /** A template the person made is theirs: `Grid` they typed must not turn into `Čtverečkovaný`. */
    @Test
    @Config(qualifiers = "cs")
    fun aTemplateOfTheirOwnKeepsItsWords() {
        val own = BuiltInTemplates.ALL.single { it.name == "Weekly planner" }.copy(id = "mine")
        assertEquals(own, own.inAppLanguage())
    }

    @Test
    fun aLanguageIsListedUnderItsOwnName() {
        assertEquals("English", AppLanguages.ownName("en"))
        assertEquals("Čeština", AppLanguages.ownName("cs"))
    }

    /** Text written straight into the code would stay English in every language. */
    @Test
    fun noTextIsWrittenIntoTheCode() {
        val found = File("src").walk().filter { "Test" !in it.path }.filter { it.extension == "kt" && it.name !in setOf("CoreNames.kt", "Graphics.skiko.kt", "DesktopFolders.kt") }.flatMap { file ->
            literals(file.readText()).filter { (line, text) -> reads(text) && !NOT_SHOWN.containsMatchIn(line) }
                .map { (_, text) -> "${file.name}: $text" }
        }.toSet()
        assertEquals(emptySet(), found - KNOWN)
        assertEquals(emptySet(), KNOWN - found, "no longer there, so no longer to be excused")
    }

    @Test
    fun theGuardSeesTextAndOnlyText() {
        fun caught(code: String) = literals(code).any { (line, text) -> reads(text) && !NOT_SHOWN.containsMatchIn(line) }
        assertTrue(caught("""Text("Settings")"""))
        assertTrue(caught("""Text("${'$'}{notes.size} notes left")"""))
        assertTrue(caught("""message = "could not save it" """))
        assertFalse(caught("""// Text("Settings")"""))
        assertFalse(caught("""/* "Two words" */ val key = "page-size" """))
        assertFalse(caught("""Text("${'$'}{spacing} mm")"""))
    }

    private fun reads(text: String): Boolean {
        val bare = text.replace(Regex("""\$\{[^}]*\}|\$\w+"""), "#")
        return Regex("""^[^\w#]*[A-Z][a-z]{2,}|[A-Za-z#]+ +[a-z]{3,}""").containsMatchIn(bare)
    }

    /** Each string in [code] with the line it begins on; comments are passed over. */
    private fun literals(code: String): List<Pair<String, String>> {
        val token = Regex("(?s)//[^\n]*|/\\*.*?\\*/|\"\"\".*?\"\"\"|'(?:\\\\.|[^'\\\\])[^']*'|\"((?:\\\\.|\\$\\{[^}]*\\}|[^\"\\\\])*)\"")
        return token.findAll(code).filter { it.value.startsWith('"') && !it.value.startsWith("\"\"\"") }.map { match ->
            val start = code.lastIndexOf('\n', match.range.first) + 1
            val end = code.indexOf('\n', match.range.first).let { if (it < 0) code.length else it }
            code.substring(start, end) to match.groupValues[1]
        }.toList()
    }

    private companion object {
        /** Lines whose text is for a log, a developer or another program. */
        val NOT_SHOWN = Regex("""Log\.|@Suppress|@Deprecated|error\(|check\(|checkNotNull\(|require\(|requireNotNull\(|Exception\(|label = "[a-z]+[A-Z]""")

        /** Names undo steps go by, which nothing shows; the app's own name; a log entry. */
        val KNOWN = setOf(
            "MathSamplesScreen.kt: NoteApp-maths-samples.json",
            "NoteTextController.kt: Delete PDF page", "NoteTextController.kt: Delete recording",
            "NoteTextController.kt: Delete table", "NoteTextController.kt: Delete text box",
            "NoteTextController.kt: Superscript", "NoteTextController.kt: Subscript",
            "NoteEditorViewModel.kt: Text colour", "NoteEditorViewModel.kt: Text size",
            "LibrarySidebar.kt: NoteApp \${AppInfo.VERSION}", "LibraryLocation.kt: NoteApp",
            "BrowserAnswer.kt: Content-Type", "BrowserAnswer.kt: Cache-Control", "BrowserProvider.kt: consent select_account",
            "LowLatencyCanvasSurface.kt: NoteAppInk", "SecretBox.kt: AndroidKeyStore", "KeystoreCiphers.kt: AndroidKeyStore",
            // Folders on an iPad, which are called the same in every language, and a setting of Apple's.
            "AppleModule.kt: Notes", "AppleModule.kt: Sync setup", "AppleModule.kt: NoteApp", "Dates.ios.kt: AppleLanguages", "Pencil.kt: PencilVibration",
            // Two people who are made up, in a picture of the help, and a function of Windows.
            "GuidePictures.kt: Anna", "GuidePictures.kt: Petr", "Awake.desktop.kt: SetThreadExecutionState",
            // The help about one's own computer: what other programs call their buttons, what they print, and what is typed into a terminal.
            "HelpPictures.kt: pulling manifest", "HelpPictures.kt: Ollama is running", "HelpPictures.kt: \$ tailscale serve status", "HelpPictures.kt: \$EXAMPLE_NAME (tailnet only)",
            "HelpPictures.kt: |-- / proxy http://127.0.0.1:41873", "HelpPictures.kt: Terminal", "HelpPictures.kt: NoteApp", "HelpPictures.kt: Tailscale", "HelpPictures.kt: Log in…",
            "HelpPictures.kt: Exit", "HelpPictures.kt: Vision", "HelpPictures.kt: Download", "HelpPictures.kt: Status: Running", "HelpPictures.kt: Server Settings",
            "HelpPictures.kt: Serve on Local Network", "HelpPictures.kt: Require Authentication", "HelpPictures.kt: Manage Tokens", "HelpPictures.kt: Just-in-Time Model Loading",
            "OwnComputerHelp.kt: ollama pull gemma4", "OwnComputerHelp.kt: Ollama", "OwnComputerHelp.kt: OpenClaw", "OwnComputerHelp.kt: Windows", "OwnComputerHelp.kt: Linux",
            "OwnComputerHelp.kt: curl -fsSL https://tailscale.com/install.sh | sh", "OwnComputerHelp.kt: sudo tailscale up",
            "OwnComputerHelp.kt: curl -fsSL https://ollama.com/install.sh | sh", "OwnComputerHelp.kt: sudo systemctl edit ollama.service",
            "OwnComputerHelp.kt: [Service]\\nEnvironment=\\\"OLLAMA_HOST=0.0.0.0:11434\\\"", "OwnComputerHelp.kt: sudo systemctl daemon-reload",
            "OwnComputerHelp.kt: sudo systemctl restart ollama", "OwnComputerHelp.kt: launchctl setenv OLLAMA_HOST \\\"0.0.0.0:11434\\\"",
            "OwnComputerHelp.kt: iwr -useb https://openclaw.ai/install.ps1 | iex", "OwnComputerHelp.kt: curl -fsSL https://openclaw.ai/install.sh | bash",
            "OwnComputerHelp.kt: sudo tailscale set --operator=\\\$USER", "OwnComputerHelp.kt: openclaw config set gateway.http.endpoints.chatCompletions.enabled true",
            "OwnComputerHelp.kt: openclaw config set gateway.bind loopback", "OwnComputerHelp.kt: openclaw config set gateway.tailscale.mode serve",
            "OwnComputerHelp.kt: openclaw gateway restart", "OwnComputerHelp.kt: tailscale serve status", "OwnComputerHelp.kt: openclaw gateway auth-token --show",
            "LowLatencyCanvasSurface.kt: pointer down: tool=\${event.getToolType(0)} handled=\$handled",
        )
    }
}
