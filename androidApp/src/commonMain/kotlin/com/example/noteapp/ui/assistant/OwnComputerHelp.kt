package com.example.noteapp.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.noteapp.platform.copyText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

const val OWN_HELP_TAG: String = "own-help"
fun helpProgramTag(program: HelpProgram): String = "help-program-$program"
fun helpSystemTag(system: HelpSystem): String = "help-system-$system"
fun helpCopyTag(text: String): String = "help-copy-$text"

internal const val EXAMPLE_ADDRESS = "100.64.1.20"
internal const val EXAMPLE_NAME = "https://my-pc.tail1234.ts.net"
internal const val OLLAMA_PULL = "ollama pull gemma4"

/**
 * What answers on the person's computer.
 *
 * @property example what is typed into the app for it, with somebody else's numbers.
 * @property hasKey whether it asks who is there. Ollama does not.
 */
enum class HelpProgram(val title: String, val about: StringResource, val example: String, val hasKey: Boolean) {
    OLLAMA("Ollama", Res.string.help_ollama_about, EXAMPLE_ADDRESS, false),
    LM_STUDIO("LM Studio", Res.string.help_lmstudio_about, "$EXAMPLE_ADDRESS:1234", true),
    OPENCLAW("OpenClaw", Res.string.help_openclaw_about, EXAMPLE_NAME, true),
}

enum class HelpSystem(val title: String) { WINDOWS("Windows"), LINUX("Linux"), MAC("macOS") }

/** @param code what is typed as it stands: each is copied by itself. */
class HelpStep(val title: StringResource, val text: StringResource, val code: List<String> = emptyList(), val picture: HelpPicture? = null, val isHere: Boolean = false, val with: List<StringResource> = emptyList())
class HelpAnswer(val question: StringResource, val answer: StringResource)

/** The steps from nothing to the first answer, from what the programs' own instructions say (read in December 2026). */
object OwnComputerSteps {
    fun tailscale(program: HelpProgram, system: HelpSystem): List<HelpStep> = listOfNotNull(
        if (system == HelpSystem.LINUX) HelpStep(Res.string.help_tailscale_computer, Res.string.help_tailscale_linux, listOf("curl -fsSL https://tailscale.com/install.sh | sh", "sudo tailscale up"))
        else HelpStep(Res.string.help_tailscale_computer, if (system == HelpSystem.WINDOWS) Res.string.help_tailscale_windows else Res.string.help_tailscale_mac, picture = HelpPicture.TRAY.takeIf { system == HelpSystem.WINDOWS }),
        HelpStep(Res.string.help_tailscale_here, Res.string.help_tailscale_here_text, picture = HelpPicture.DEVICES, isHere = true),
        // OpenClaw is asked by its name, not by a number.
        HelpStep(Res.string.help_address, Res.string.help_address_text, picture = HelpPicture.ADDRESS, isHere = true).takeIf { program != HelpProgram.OPENCLAW },
    )

    fun program(program: HelpProgram, system: HelpSystem): List<HelpStep> = when (program) {
        HelpProgram.OLLAMA -> listOf(
            if (system == HelpSystem.LINUX) HelpStep(Res.string.help_ollama_install, Res.string.help_type_in_terminal, listOf("curl -fsSL https://ollama.com/install.sh | sh"))
            else HelpStep(Res.string.help_ollama_install, Res.string.help_ollama_install_text),
            HelpStep(Res.string.help_model, if (system == HelpSystem.WINDOWS) Res.string.help_ollama_model_windows else Res.string.help_ollama_model, listOf(OLLAMA_PULL), HelpPicture.PULL),
            when (system) {
                HelpSystem.WINDOWS -> HelpStep(Res.string.help_ollama_open, Res.string.help_ollama_open_windows, listOf("OLLAMA_HOST", "0.0.0.0"), HelpPicture.VARIABLE)
                HelpSystem.LINUX -> HelpStep(Res.string.help_ollama_open, Res.string.help_ollama_open_linux, listOf("sudo systemctl edit ollama.service", "[Service]\nEnvironment=\"OLLAMA_HOST=0.0.0.0:11434\"", "sudo systemctl daemon-reload", "sudo systemctl restart ollama"))
                HelpSystem.MAC -> HelpStep(Res.string.help_ollama_open, Res.string.help_ollama_open_mac, listOf("launchctl setenv OLLAMA_HOST \"0.0.0.0:11434\""))
            },
            HelpStep(Res.string.help_ollama_check, Res.string.help_ollama_check_text, listOf("http://$EXAMPLE_ADDRESS:11434"), HelpPicture.BROWSER, isHere = true),
        )
        HelpProgram.LM_STUDIO -> listOf(
            HelpStep(Res.string.help_lmstudio_install, if (system == HelpSystem.LINUX) Res.string.help_lmstudio_install_linux else Res.string.help_lmstudio_install_text),
            HelpStep(Res.string.help_model, Res.string.help_lmstudio_model, picture = HelpPicture.SEARCH),
            HelpStep(Res.string.help_lmstudio_server, if (system == HelpSystem.WINDOWS) Res.string.help_lmstudio_server_windows else Res.string.help_lmstudio_server_text, picture = HelpPicture.SERVER),
            HelpStep(Res.string.help_lmstudio_key, Res.string.help_lmstudio_key_text),
        )
        HelpProgram.OPENCLAW -> listOf(
            HelpStep(Res.string.help_openclaw_install, if (system == HelpSystem.WINDOWS) Res.string.help_openclaw_install_windows else Res.string.help_openclaw_install_text, listOf(if (system == HelpSystem.WINDOWS) "iwr -useb https://openclaw.ai/install.ps1 | iex" else "curl -fsSL https://openclaw.ai/install.sh | bash")),
            HelpStep(Res.string.help_openclaw_open, if (system == HelpSystem.LINUX) Res.string.help_openclaw_open_linux else Res.string.help_openclaw_open_text, listOfNotNull(
                "sudo tailscale set --operator=\$USER".takeIf { system == HelpSystem.LINUX },
                "openclaw config set gateway.http.endpoints.chatCompletions.enabled true",
                "openclaw config set gateway.bind loopback",
                "openclaw config set gateway.tailscale.mode serve",
                "openclaw gateway restart",
            )),
            HelpStep(Res.string.help_openclaw_address, Res.string.help_openclaw_address_text, listOf("tailscale serve status"), HelpPicture.SERVE),
            HelpStep(Res.string.help_openclaw_key, Res.string.help_openclaw_key_text, listOf("openclaw gateway auth-token --show")),
        )
    }

    fun noteApp(program: HelpProgram): List<HelpStep> = listOf(
        HelpStep(Res.string.help_enter, if (program.hasKey) Res.string.help_enter_key_text else Res.string.help_enter_text, picture = HelpPicture.NOTEAPP, isHere = true, with = listOf(Res.string.action_settings, Res.string.assistant_title, Res.string.assistant_own)),
        HelpStep(Res.string.help_choose, if (program == HelpProgram.OPENCLAW) Res.string.help_choose_openclaw else Res.string.help_choose_text, isHere = true, with = listOf(Res.string.assistant_find_models)),
        HelpStep(Res.string.help_try, Res.string.help_try_text, isHere = true, with = listOf(Res.string.assistant_menu, Res.string.assistant_summary)),
    )

    fun troubles(program: HelpProgram, system: HelpSystem): List<HelpAnswer> = listOfNotNull(
        HelpAnswer(Res.string.help_not_reached, Res.string.help_not_reached_text),
        HelpAnswer(Res.string.help_firewall, Res.string.help_firewall_text).takeIf { system == HelpSystem.WINDOWS && program != HelpProgram.OPENCLAW },
        HelpAnswer(Res.string.help_key_wrong, Res.string.help_key_wrong_text).takeIf { program.hasKey },
        HelpAnswer(Res.string.assistant_not_understood, Res.string.help_no_answerer_text).takeIf { program == HelpProgram.OPENCLAW },
        HelpAnswer(Res.string.help_no_models, Res.string.help_no_models_text).takeIf { program != HelpProgram.OPENCLAW },
        HelpAnswer(Res.string.help_blind, Res.string.help_blind_text),
        HelpAnswer(Res.string.help_slow, Res.string.help_slow_text),
    )

    fun toKnow(program: HelpProgram): List<StringResource> = listOfNotNull(
        when (program) {
            HelpProgram.OLLAMA -> Res.string.help_know_ollama
            HelpProgram.LM_STUDIO -> Res.string.help_know_lmstudio
            HelpProgram.OPENCLAW -> Res.string.help_know_openclaw
        },
        Res.string.help_know_openclaw_cloud.takeIf { program == HelpProgram.OPENCLAW },
        Res.string.help_know_tailscale,
        Res.string.help_know_home.takeIf { program != HelpProgram.OPENCLAW },
        Res.string.help_know_pictures,
    )
}

/** From nothing to a model on one's own computer that answers in a note, wherever one is. */
@Composable
fun OwnComputerHelpSheet(onDismiss: () -> Unit) = AppSheet(onDismiss) { OwnComputerHelp() }

@Composable
fun OwnComputerHelp() {
    var program by rememberSaveable { mutableStateOf(HelpProgram.OLLAMA) }
    var system by rememberSaveable { mutableStateOf(HelpSystem.WINDOWS) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).testTag(OWN_HELP_TAG), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetTitle(stringResource(Res.string.help_title))
        Text(stringResource(Res.string.help_about), style = MaterialTheme.typography.bodyMedium)
        HelpDrawing(HelpPicture.WAY, program)
        SheetHeading(stringResource(Res.string.help_which_program))
        ChoicePills(HelpProgram.entries.map { it to it.title }, program, { program = it }, tagOf = ::helpProgramTag)
        Text(stringResource(program.about), style = MaterialTheme.typography.bodyMedium)
        SheetHeading(stringResource(Res.string.help_which_system))
        ChoicePills(HelpSystem.entries.map { it to it.title }, system, { system = it }, tagOf = ::helpSystemTag)
        Text(stringResource(Res.string.help_open_there), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        val parts = listOf(
            stringResource(Res.string.help_part_tailscale) to OwnComputerSteps.tailscale(program, system),
            stringResource(Res.string.help_part_program, program.title) to OwnComputerSteps.program(program, system),
            stringResource(Res.string.help_part_noteapp) to OwnComputerSteps.noteApp(program),
        )
        var number = 0
        for ((name, steps) in parts) {
            Heading(name)
            for (step in steps) Step(++number, step, program)
        }
        Heading(stringResource(Res.string.help_part_trouble))
        for (trouble in OwnComputerSteps.troubles(program, system)) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(trouble.question), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(trouble.answer), style = MaterialTheme.typography.bodyMedium)
        }
        Heading(stringResource(Res.string.help_part_know))
        for (word in OwnComputerSteps.toKnow(program)) Text(stringResource(word), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 18.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Step(number: Int, step: HelpStep, program: HelpProgram) = Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("$number. ${stringResource(step.title)}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    Text(stringResource(if (step.isHere) Res.string.help_on_this_device else Res.string.help_on_the_computer), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    // Names of the app's own buttons are put in, so that they are called what they are called.
    Text(stringResource(step.text, *step.with.map { stringResource(it) }.toTypedArray()), style = MaterialTheme.typography.bodyMedium)
    for (code in step.code) Code(code)
    step.picture?.let { HelpDrawing(it, program) }
}

@Composable
private fun Code(text: String) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(appColors.field).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    var isCopied by remember(text) { mutableStateOf(false) }
    val label = stringResource(Res.string.help_title)
    SelectionContainer(Modifier.weight(1f).padding(vertical = 10.dp)) { Text(text, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace) }
    IconAction(if (isCopied) Res.drawable.ic_check else Res.drawable.ic_content_copy, stringResource(if (isCopied) Res.string.maths_copied else Res.string.help_copy, text), { copyText(label, text); isCopied = true }, Modifier.testTag(helpCopyTag(text)))
}
