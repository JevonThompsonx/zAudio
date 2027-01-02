package com.jsquared.zaudio.ui.screens.assistant

import androidx.compose.ui.text.input.KeyboardType
import com.jsquared.zaudio.ui.components.exactText
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import com.jsquared.zaudio.assistant.ZMedia
import com.jsquared.zaudio.assistant.AiServer
import com.jsquared.zaudio.assistant.AiException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.jsquared.zaudio.assistant.AssistantConfig
import com.jsquared.zaudio.assistant.AssistantSettings
import com.jsquared.zaudio.assistant.AiPlace
import com.jsquared.zaudio.assistant.Service
import com.jsquared.zaudio.assistant.ServiceKind
import com.jsquared.zaudio.assistant.isUnencryptedRemoteAddress
import com.jsquared.zaudio.localai.PhoneModel
import com.jsquared.zaudio.localai.PhoneModelInfo
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader

private const val NEEDS_BOTH = "Enter the address and the key."
private const val NEEDS_KEY_AGAIN = "This is another server. Enter its key."
private const val NO_TEXT_MODEL =
    "Saved. The server answers, but it has no text model ready, so it can only write down what was heard."
private const val CLEAR_TEXT_WARNING =
    "This address is outside your home network and does not use https. " +
        "Others on the way could read the key and what is sent."

/** The two server forms. A saved key is never put back into the form. */
class AssistantServersState(
    private val settings: AssistantSettings,
    private val scope: CoroutineScope,
    /** Gives the name of the text model, or null when the server has none ready. */
    private val checkAi: suspend (Service) -> String?,
    private val checkZmedia: suspend (Service) -> Unit,
) {
    data class ServiceForm(
        val address: String = "",
        val key: String = "",
        val busy: Boolean = false,
        val error: String? = null,
        val savedMessage: String? = null,
    )

    private val forms = ServiceKind.entries.associateWith { kind ->
        MutableStateFlow(ServiceForm(address = saved(kind)?.url.orEmpty()))
    }

    fun form(kind: ServiceKind): StateFlow<ServiceForm> = forms.getValue(kind)

    fun setAddress(kind: ServiceKind, value: String) =
        forms.getValue(kind).update { it.copy(address = value, error = null, savedMessage = null) }

    fun setKey(kind: ServiceKind, value: String) =
        forms.getValue(kind).update { it.copy(key = value, error = null, savedMessage = null) }

    fun save(kind: ServiceKind) = scope.launch {
        val form = forms.getValue(kind)
        if (form.value.busy) return@launch
        val typed = form.value
        form.value = typed.copy(busy = true, error = null, savedMessage = null)
        try {
            val service = serviceFrom(kind, typed)
            val message = when (kind) {
                ServiceKind.AI -> checkAi(service)?.let { "Saved. It answers with $it." } ?: NO_TEXT_MODEL
                ServiceKind.ZMEDIA -> {
                    checkZmedia(service)
                    "Saved. It works."
                }
            }
            settings.save(kind, service)
            form.value = ServiceForm(address = service.url, savedMessage = message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            form.value = typed.copy(error = e.message ?: "It could not be saved.", savedMessage = null)
        }
    }

    fun remove(kind: ServiceKind) = scope.launch {
        settings.save(kind, null)
        forms.getValue(kind).value = ServiceForm()
    }

    fun setPlace(place: AiPlace) = scope.launch { settings.setPlace(place) }

    private fun saved(kind: ServiceKind): Service? = when (kind) {
        ServiceKind.AI -> settings.state.value.ai
        ServiceKind.ZMEDIA -> settings.state.value.zmedia
    }

    /** An empty key keeps the saved one, but only for the very same server. */
    private fun serviceFrom(kind: ServiceKind, typed: ServiceForm): Service {
        val url = Service.address(typed.address)
        val target = url.toHttpUrlOrNull() ?: throw AiException(NEEDS_BOTH)
        val key = typed.key.trim()
        if (key.isNotEmpty()) return Service(url, key)
        val before = saved(kind) ?: throw AiException(NEEDS_BOTH)
        val old = before.url.toHttpUrlOrNull()
        val same = old != null && old.scheme == target.scheme && old.host == target.host && old.port == target.port
        if (!same) throw AiException(NEEDS_KEY_AGAIN)
        return Service(url, before.key)
    }
}

@Composable
fun AssistantServersScreen(
    settings: AssistantSettings,
    phone: PhoneModel,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(settings, phone) {
        AssistantServersState(
            settings = settings,
            scope = scope,
            checkAi = { service ->
                val server = AiServer(service)
                server.textModel()
            },
            checkZmedia = { service ->
                ZMedia(service).check()
            },
        )
    }
    val aiForm by state.form(ServiceKind.AI).collectAsStateWithLifecycle()
    val zmForm by state.form(ServiceKind.ZMEDIA).collectAsStateWithLifecycle()
    val config by settings.state.collectAsStateWithLifecycle()
    val phoneState by phone.state.collectAsStateWithLifecycle()

    var forget by remember { mutableStateOf<ServiceKind?>(null) }
    var keyVisibleAi by remember { mutableStateOf(false) }
    var keyVisibleZm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "AI and servers",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Answers from a model can be wrong. Everything also works without one.")

                SectionHeader(title = "Where AI may run")
                Panel(tone = PanelTone.QUIET) {
                    AiPlaceRow("On this phone first, then my AI server", "Tries this phone first, then your server.", AiPlace.AUTO, config.place, state)
                    AiPlaceRow("Only on this phone", "Nothing is sent for AI. \u201CWhere was I?\u201D needs the server and stays off.", AiPlace.PHONE_ONLY, config.place, state)
                    AiPlaceRow("Only my AI server", "Always uses your server. Saves battery.", AiPlace.SERVER, config.place, state)
                }

                SectionHeader(title = "On this phone")
                if (!phoneState.supported) {
                    Text(phoneState.unsupportedReason ?: "No model can run on this phone. Your server can still help.")
                } else {
                    phoneState.models.forEach { model ->
                        ModelCard(model, model.id == phoneState.chosenId, phone)
                    }
                }

                SectionHeader(title = "Your servers")
                ServerForm(
                    name = "AI server",
                    note = "Optional. Writes down what was heard for \u201CWhere was I?\u201D and answers when the phone cannot. Paid models stay off.",
                    form = aiForm,
                    onAddress = { state.setAddress(ServiceKind.AI, it) },
                    onKey = { state.setKey(ServiceKind.AI, it) },
                    keyVisible = keyVisibleAi,
                    onToggleKey = { keyVisibleAi = !keyVisibleAi },
                    busy = aiForm.busy,
                    onSave = { state.save(ServiceKind.AI) },
                    onRemove = { forget = ServiceKind.AI },
                    saved = config.ai != null,
                )
                Spacer(modifier = Modifier.height(12.dp))
                ServerForm(
                    name = "zMedia",
                    note = "Optional. Finds new books and fetches them into your library.",
                    form = zmForm,
                    onAddress = { state.setAddress(ServiceKind.ZMEDIA, it) },
                    onKey = { state.setKey(ServiceKind.ZMEDIA, it) },
                    keyVisible = keyVisibleZm,
                    onToggleKey = { keyVisibleZm = !keyVisibleZm },
                    busy = zmForm.busy,
                    onSave = { state.save(ServiceKind.ZMEDIA) },
                    onRemove = { forget = ServiceKind.ZMEDIA },
                    saved = config.zmedia != null,
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    forget?.let { kind ->
        QuestionDialog(
            title = if (kind == ServiceKind.AI) "Forget the AI server?" else "Forget zMedia?",
            text = "Its address and key are removed from this phone.",
            confirm = "Forget",
            onConfirm = { state.remove(kind) },
            onDismiss = { forget = null },
        )
    }
}

@Composable
private fun QuestionDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AiPlaceRow(
    title: String,
    note: String,
    place: AiPlace,
    selected: AiPlace,
    state: AssistantServersState,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(place == selected, role = Role.RadioButton) { state.setPlace(place) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = place == selected, onClick = null)
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ServerForm(
    name: String,
    note: String,
    form: AssistantServersState.ServiceForm,
    onAddress: (String) -> Unit,
    onKey: (String) -> Unit,
    keyVisible: Boolean,
    onToggleKey: () -> Unit,
    busy: Boolean,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    saved: Boolean,
) {
    Panel(tone = PanelTone.QUIET) {
        Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(8.dp))
        AppTextField(value = form.address, onValueChange = onAddress, label = "Address")
        Spacer(modifier = Modifier.height(8.dp))
        if (isUnencryptedRemoteAddress(form.address)) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(CLEAR_TEXT_WARNING, color = MaterialTheme.colorScheme.error)
        }
        AppTextField(
            value = form.key,
            onValueChange = onKey,
            label = if (saved) "Key (empty keeps the saved one)" else "Key",
            keyboardOptions = exactText(KeyboardType.Password),
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = onToggleKey) {
                    Icon(
                        if (keyVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (keyVisible) "Hide key" else "Show key",
                    )
                }
            },
        )
        if (form.error != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(form.error, color = MaterialTheme.colorScheme.error)
        }
        if (form.savedMessage != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(form.savedMessage, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (saved) {
                QuietButton(label = "Forget", onClick = onRemove, enabled = !busy)
            }
            PrimaryButton(label = "Save and test", onClick = onSave, enabled = !busy)
        }
        if (busy) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ModelCard(model: PhoneModelInfo, chosen: Boolean, phone: PhoneModel) {
    var asking by remember { mutableStateOf(false) }
    if (asking) {
        QuestionDialog(
            title = "Remove ${model.name}?",
            text = "It can be downloaded again later.",
            confirm = "Remove",
            onConfirm = { phone.remove(model.id) },
            onDismiss = { asking = false },
        )
    }
    Panel(tone = PanelTone.QUIET) {
        Text(model.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(model.credit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(model.purpose, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val size = if (model.bytes >= 1_000_000_000) "${"%.1f".format(model.bytes / 1_000_000_000.0)} GB" else "${model.bytes / 1_000_000} MB"
        Text(size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model.tooBig) Text("This phone may not have enough memory for it.", color = MaterialTheme.colorScheme.error)
        if (model.error != null) Text(model.error, color = MaterialTheme.colorScheme.error)
        Spacer(modifier = Modifier.height(8.dp))
        if (model.downloading) {
            LinearProgressIndicator(progress = { model.progress }, modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(4.dp))
            Text("${model.downloadedBytes / 1_000_000} MB / ${model.bytes / 1_000_000} MB")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                model.installed -> {
                    QuietButton(label = "Remove", onClick = { asking = true })
                    if (chosen) {
                        Text("In use", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp))
                    } else {
                        QuietButton(label = "Use this", onClick = { phone.choose(model.id) })
                    }
                }
                model.downloading -> {
                    QuietButton(label = "Cancel", onClick = { phone.cancelDownload(model.id) })
                }
                else -> {
                    PrimaryButton(label = if (model.downloadedBytes > 0) "Resume" else "Download", onClick = { phone.download(model.id) })
                }
            }
        }
    }
}
