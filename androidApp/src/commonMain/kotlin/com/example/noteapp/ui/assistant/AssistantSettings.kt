package com.example.noteapp.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantKind
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.assistant.AssistantProvider
import com.example.noteapp.core.assistant.AssistantWay
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.PillButton
import com.example.noteapp.ui.components.RowLine
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val ASSISTANT_ADDRESS_TAG: String = "assistant-address"
const val ASSISTANT_KEY_TAG: String = "assistant-key"
const val ASSISTANT_FIND_MODELS_TAG: String = "assistant-find-models"
const val ASSISTANT_STATUS_TAG: String = "assistant-status"
const val ASSISTANT_ADD_TAG: String = "assistant-add"
const val ASSISTANT_HELP_TAG: String = "assistant-help"
const val ASSISTANT_NAME_TAG: String = "assistant-name"
const val ASSISTANT_MODEL_NAME_TAG: String = "assistant-model-name"
const val ASSISTANT_REMOVE_TAG: String = "assistant-remove"
const val ASSISTANT_REMOVE_YES_TAG: String = "assistant-remove-yes"
fun assistantKindTag(kind: AssistantKind): String = "assistant-kind-$kind"
fun assistantProviderTag(id: String): String = "assistant-provider-$id"
/** [name] is empty for one that is not in the list. */
fun assistantKnownTag(name: String): String = "assistant-known-$name"
fun assistantWayTag(way: AssistantWay): String = "assistant-way-$way"
fun assistantModelTag(model: String): String = "assistant-model-$model"

/** Some services have hundreds. */
private const val MODELS_SHOWN = 30

/** Who answers questions about notes: nobody, the person's own computer, Claude, or a provider they add. Each says what goes where. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantSettings(service: AssistantService) = Column(Modifier.padding(horizontal = 8.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val plan by service.plan.collectAsState()
    var isHelpOpen by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(Res.string.assistant_about), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(Res.string.assistant_who), style = MaterialTheme.typography.bodyLarge)
    @Composable
    fun choice(isChosen: Boolean, name: String, about: String, tag: String, choose: (AssistantPlan) -> AssistantPlan) = Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).selectable(isChosen, role = Role.RadioButton) { service.update(choose) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(isChosen, null, Modifier.padding(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    for ((kind, name, about) in listOf(
        Triple(AssistantKind.OFF, Res.string.assistant_off, Res.string.assistant_off_about),
        Triple(AssistantKind.OWN_COMPUTER, Res.string.assistant_own, Res.string.assistant_own_about),
        Triple(AssistantKind.CLAUDE, Res.string.assistant_claude, Res.string.assistant_claude_about),
    )) Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { choice(plan.kind == kind, stringResource(name), stringResource(about), assistantKindTag(kind)) { it.copy(kind = kind) } }
        if (kind == AssistantKind.OWN_COMPUTER) IconAction(Res.drawable.ic_help, stringResource(Res.string.help_open), { isHelpOpen = true }, Modifier.testTag(ASSISTANT_HELP_TAG))
    }
    if (isHelpOpen) OwnComputerHelpSheet { isHelpOpen = false }
    for (provider in plan.providers) key(provider.id) {
        val host = provider.api?.substringAfter("://")?.substringBefore('/')
        choice(
            plan.provider?.id == provider.id,
            provider.name.ifBlank { host ?: stringResource(Res.string.assistant_other) },
            if (host == null) stringResource(Res.string.assistant_provider_unset) else stringResource(Res.string.assistant_provider_about, host),
            assistantProviderTag(provider.id),
        ) { it.copy(kind = AssistantKind.PROVIDER, providerId = provider.id) }
    }
    var isAdding by remember { mutableStateOf(false) }
    PillButton(stringResource(Res.string.assistant_add), { isAdding = !isAdding }, Modifier.heightIn(min = 44.dp).testTag(ASSISTANT_ADD_TAG), active = isAdding, onCard = true)
    if (isAdding) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (known in AssistantProvider.KNOWN + AssistantProvider("", "")) PillButton(
            known.name.ifEmpty { stringResource(Res.string.assistant_other) }, { service.add(known); isAdding = false },
            Modifier.heightIn(min = 44.dp).testTag(assistantKnownTag(known.name)), onCard = true,
        )
    }
    if (plan.kind != AssistantKind.OFF) { RowLine(); key(plan.kind, plan.provider?.id) { Reach(service, plan) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reach(service: AssistantService, plan: AssistantPlan) {
    val kind = plan.kind
    val provider = plan.provider
    if (kind == AssistantKind.PROVIDER && provider == null) return
    var address by remember { mutableStateOf(provider?.address ?: plan.address) }
    var typedKey by remember { mutableStateOf(service.key(plan)) }
    var models by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf<AssistantFailed?>(null) }
    var isLooking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    @Composable
    fun field(value: String, label: String, tag: String, type: KeyboardType, hint: String? = null, about: String? = null, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it); failed = null }, Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = true,
        supportingText = about?.let { { Text(it) } },
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    )
    if (kind == AssistantKind.OWN_COMPUTER) field(address, stringResource(Res.string.assistant_address), ASSISTANT_ADDRESS_TAG, KeyboardType.Uri, stringResource(Res.string.together_server_hint)) { address = it; models = null; service.update { plan -> plan.copy(address = it) } }
    // Of a service from the list all this is known.
    if (provider != null && !remember { AssistantProvider.KNOWN.any { it.address == provider.address } }) {
        var name by remember { mutableStateOf(provider.name) }
        field(name, stringResource(Res.string.new_note_name), ASSISTANT_NAME_TAG, KeyboardType.Text) { name = it; service.update { plan -> plan.withProvider { one -> one.copy(name = it.trim()) } } }
        field(address, stringResource(Res.string.assistant_api_address), ASSISTANT_ADDRESS_TAG, KeyboardType.Uri, "https://api.example.com/v1", stringResource(Res.string.assistant_api_address_about)) { address = it; models = null; service.update { plan -> plan.withProvider { one -> one.copy(address = it) } } }
        Text(stringResource(Res.string.assistant_way), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (way in AssistantWay.entries) PillButton(
                stringResource(if (way == AssistantWay.OPENAI) Res.string.assistant_way_openai else Res.string.assistant_way_claude),
                { models = null; failed = null; service.update { plan -> plan.withProvider { it.copy(way = way) } } },
                Modifier.heightIn(min = 44.dp).testTag(assistantWayTag(way)), active = way == provider.way, onCard = true,
            )
        }
    }
    field(typedKey, stringResource(if (kind == AssistantKind.OWN_COMPUTER) Res.string.assistant_key_optional else Res.string.assistant_key), ASSISTANT_KEY_TAG, KeyboardType.Password) { typedKey = it; models = null; service.setKey(it, plan) }

    val isAddressRight = when (kind) { AssistantKind.OWN_COMPUTER -> AssistantPlan.baseOf(address) != null; AssistantKind.PROVIDER -> AssistantPlan.apiOf(address) != null; else -> true }
    val canLook = isAddressRight && (kind == AssistantKind.OWN_COMPUTER || typedKey.isNotBlank()) && !isLooking
    if (!isAddressRight && address.isNotBlank()) Text(stringResource(if (provider != null) Res.string.assistant_bad_address else Res.string.together_bad_server), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    if (canLook || isLooking) PillButton(stringResource(if (isLooking) Res.string.assistant_looking else Res.string.assistant_find_models), {
        if (canLook) {
            isLooking = true; failed = null
            scope.launch {
                try {
                    models = service.reach().models().also { found ->
                        // Of many kinds of models the first is as likely one that draws or speaks.
                        val suggested = if (provider == null) found.firstOrNull().orEmpty() else found.singleOrNull()
                        if (suggested != null && service.plan.value.model !in found) service.update { it.withModel(suggested) }
                    }
                } catch (trouble: AssistantFailed) { failed = trouble } finally { isLooking = false }
            }
        }
    }, Modifier.heightIn(min = 44.dp).testTag(ASSISTANT_FIND_MODELS_TAG), onCard = true)

    val found = models.orEmpty()
    // Not everybody has a list of models to be asked for.
    if (provider != null) field(provider.model, stringResource(Res.string.assistant_model_name), ASSISTANT_MODEL_NAME_TAG, KeyboardType.Text, about = stringResource(Res.string.assistant_model_name_about)) { service.update { plan -> plan.withModel(it.trim()) } }
    val words = failed?.words() ?: when {
        models?.isEmpty() == true -> stringResource(Res.string.assistant_no_models)
        plan.model.isBlank() || !plan.isReady -> stringResource(Res.string.assistant_not_ready)
        found.isNotEmpty() && plan.model !in found -> stringResource(Res.string.assistant_model_unlisted, plan.model)
        else -> stringResource(Res.string.assistant_ready, plan.model)
    }
    Text(words, Modifier.testTag(ASSISTANT_STATUS_TAG), color = if (failed != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    // What is being typed looks for it.
    val fitting = if (provider == null || plan.model in found) found.sortedBy { provider != null && it != plan.model } else found.filter { it.contains(plan.model, ignoreCase = true) }
    if (found.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (model in fitting.take(MODELS_SHOWN)) PillButton(model, { service.update { it.withModel(model) } }, Modifier.heightIn(min = 44.dp).testTag(assistantModelTag(model)), active = model == plan.model, onCard = true)
    }
    if (fitting.size > MODELS_SHOWN) Text(stringResource(Res.string.assistant_more_models, fitting.size - MODELS_SHOWN), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (provider != null) {
        var isRemoving by remember { mutableStateOf(false) }
        PillButton(stringResource(Res.string.action_remove), { isRemoving = true }, Modifier.heightIn(min = 44.dp).testTag(ASSISTANT_REMOVE_TAG), onCard = true)
        if (isRemoving) AppDialog(
            onDismissRequest = { isRemoving = false },
            confirmButton = { TextButton({ isRemoving = false; service.remove(provider) }, Modifier.testTag(ASSISTANT_REMOVE_YES_TAG)) { Text(stringResource(Res.string.action_remove)) } },
            dismissButton = { TextButton({ isRemoving = false }) { Text(stringResource(Res.string.action_cancel)) } },
            text = { Text(stringResource(Res.string.assistant_remove_about)) },
        )
    }
}
