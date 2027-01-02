package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.ui.counted
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.activity.result.contract.ActivityResultContracts
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsProviderLists
import com.jsquared.zaudio.data.api.AbsProviderOption
import com.jsquared.zaudio.data.api.AbsSearchBook
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.screens.coverUrlFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Cover from a web address, a picture on the phone, a server search result, or removed. */
@Composable
internal fun CoverEditPanel(
    item: AbsLibraryItem,
    title: String,
    author: String,
    isPodcast: Boolean,
    baseUrl: String?,
    authHeaders: Map<String, String>,
    coverVersion: Int,
    providers: AbsProviderLists?,
    canUpdate: Boolean,
    busy: Boolean,
    onUseAddress: (String) -> Unit,
    onUsePhoto: (Uri) -> Unit,
    onUseSearchResult: (String) -> Unit,
    onSearchCovers: suspend (provider: String, title: String, author: String) -> List<String>,
    onRemoveCover: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val coverProviders = if (isPodcast) providers?.podcasts.orEmpty() else providers?.booksCovers.orEmpty()
    var address by remember { mutableStateOf("") }
    var coverProvider by remember(coverProviders) { mutableStateOf(coverProviders.firstOrNull()?.value.orEmpty()) }
    var results by remember { mutableStateOf<List<String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUsePhoto(uri)
    }
    val base = coverUrlFor(item, baseUrl)
    val shownUrl = base?.let { if (coverVersion == 0) it else it + (if (it.contains('?')) "&" else "?") + "v=$coverVersion" }
    val addressProblem = if (address.isBlank()) null else webAddressProblem(address)

    Panel(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = "Cover")
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverImage(
                coverUrl = shownUrl,
                authHeaders = authHeaders,
                contentDescription = "Current cover",
                modifier = Modifier.size(120.dp),
            )
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(
                    label = "Picture from this phone",
                    icon = Icons.Rounded.AddPhotoAlternate,
                    enabled = canUpdate && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                )
                QuietButton(
                    label = "Remove cover",
                    icon = Icons.Rounded.Delete,
                    enabled = canUpdate && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRemoveCover,
                )
            }
        }
        AppTextField(
            value = address,
            onValueChange = { address = it },
            label = "Picture from a web address",
            modifier = Modifier.fillMaxWidth(),
        )
        addressProblem?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        QuietButton(
            label = "Use this address",
            icon = Icons.Rounded.Link,
            enabled = canUpdate && !busy && address.isNotBlank() && addressProblem == null,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onUseAddress(address.trim()) },
        )

        if (coverProviders.isNotEmpty()) {
            Text(
                text = "Search the server's sources: ${coverProviders.firstOrNull { it.value == coverProvider }?.text ?: coverProvider}",
                style = MaterialTheme.typography.bodyMedium,
            )
            QuietButton(
                label = "Search covers",
                icon = Icons.Rounded.Search,
                enabled = canUpdate && !busy && !searching && coverProvider.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        searching = true
                        searchError = null
                        try {
                            results = onSearchCovers(coverProvider, title, author)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            searchError = e.message ?: "The cover search did not work."
                        } finally {
                            searching = false
                        }
                    }
                },
            )
            searchError?.let { message ->
                ErrorBanner(
                    message = message,
                    onRetry = {
                        scope.launch {
                            searching = true
                            searchError = null
                            try {
                                results = onSearchCovers(coverProvider, title, author)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                searchError = e.message ?: "The cover search did not work."
                            } finally {
                                searching = false
                            }
                        }
                    },
                )
            }
            results?.let { links ->
                if (links.isEmpty()) {
                    Text(text = "No covers found.", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = "The pictures are on other sites, and this phone only talks to your own server. Your server gets the one you choose.",
                    style = MaterialTheme.typography.bodySmall,
                )
                links.take(12).forEachIndexed { index, link ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Cover ${index + 1} from ${link.substringAfter("://").substringBefore("/")}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        QuietButton(
                            label = "Use this cover",
                            enabled = canUpdate && !busy,
                            modifier = Modifier.weight(1f),
                            onClick = { onUseSearchResult(link) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compare a book with a metadata source: the present value, what the source has, and a tick for
 * each field to take. Nothing changes until the form is applied, and then the save step asks again.
 */
@Composable
internal fun MatchPanel(
    draft: EditDraft,
    providers: List<AbsProviderOption>,
    enabled: Boolean,
    onSearch: suspend (provider: String, title: String, author: String) -> List<AbsSearchBook>,
    onApply: (EditDraft, String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var provider by remember(providers) { mutableStateOf(providers.firstOrNull()?.value.orEmpty()) }
    var title by remember { mutableStateOf(draft.title) }
    var author by remember { mutableStateOf(draft.authors.split(",").firstOrNull()?.trim().orEmpty()) }
    var results by remember { mutableStateOf<List<AbsSearchBook>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<AbsSearchBook?>(null) }
    var chosen by remember { mutableStateOf<Set<MatchField>>(emptySet()) }

    fun search() {
        scope.launch {
            searching = true
            searchError = null
            try {
                results = onSearch(provider, title.trim(), author.trim())
                picked = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchError = e.message ?: "The search did not work."
            } finally {
                searching = false
            }
        }
    }

    Panel(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = "Match with a source")
        if (providers.isEmpty()) {
            Text(text = "The server offers no book sources.", style = MaterialTheme.typography.bodyMedium)
            return@Panel
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Source: ${providers.firstOrNull { it.value == provider }?.text ?: provider}",
                style = MaterialTheme.typography.bodyMedium,
            )
            providers.take(6).forEach { option ->
                QuietButton(
                    label = option.text.ifBlank { option.value },
                    enabled = enabled && !searching && option.value != provider,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { provider = option.value },
                )
            }
            AppTextField(value = title, onValueChange = { title = it }, label = "Title", modifier = Modifier.fillMaxWidth())
            AppTextField(value = author, onValueChange = { author = it }, label = "Author", modifier = Modifier.fillMaxWidth())
            PrimaryButton(
                label = if (searching) "Searching\u2026" else "Search",
                icon = Icons.Rounded.Search,
                enabled = enabled && !searching && title.isNotBlank() && provider.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { search() },
            )
            searchError?.let { message -> ErrorBanner(message = message, onRetry = { search() }) }

            results?.let { found ->
                if (found.isEmpty()) {
                    Text(text = "Nothing found for these words.", style = MaterialTheme.typography.bodyMedium)
                }
                found.forEach { book ->
                    val line = listOfNotNull(book.title, book.author, book.publishedYear).joinToString(" \u00B7 ")
                    QuietButton(
                        label = "Compare: $line",
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            picked = book
                            chosen = matchRows(draft, book).filter { it.differs }.map { it.field }.toSet()
                        },
                    )
                }
            }

            picked?.let { book ->
                Text(text = "Tick what to take. Present is what this item has now.", style = MaterialTheme.typography.bodyMedium)
                matchRows(draft, book).forEach { row ->
                    val isOn = row.field in chosen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = isOn,
                                enabled = enabled && row.differs,
                                role = Role.Checkbox,
                                onValueChange = { on ->
                                    chosen = if (on) chosen + row.field else chosen - row.field
                                },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Checkbox(checked = isOn, onCheckedChange = null, enabled = enabled && row.differs)
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text(text = row.field.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (row.differs) "Present: ${row.present.ifBlank { "(empty)" }}" else "Same as now",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(text = "Found: ${row.found}", style = MaterialTheme.typography.bodySmall, maxLines = 4)
                        }
                    }
                }
                PrimaryButton(
                    label = "Take ${counted(chosen.size, "field")}",
                    enabled = enabled && chosen.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val form = applyMatch(draft, book, chosen)
                        val cover = if (wantsCover(chosen, book)) book.cover else null
                        onApply(form, cover)
                        picked = null
                    },
                )
            }
        }
    }
}
