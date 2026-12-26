package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.meshcore.pocketmonitor.R
import de.meshcore.pocketmonitor.ble.ContactStatus
import de.meshcore.pocketmonitor.ble.ManagementStatus
import de.meshcore.pocketmonitor.protocol.AutoAddContactType
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.ContactCategory
import de.meshcore.pocketmonitor.protocol.DiscoverInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContactOverview(
    status: ContactStatus,
    management: ManagementStatus?,
    model: MonitorViewModel,
    modifier: Modifier = Modifier,
) {
    var category by remember { mutableStateOf(ContactCategory.CHAT) }
    var adding by remember { mutableStateOf(false) }
    var selectedKey by remember(management?.session, status.journalName) { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<CompanionContact?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    val contacts = remember(status.book) {
        status.book?.list?.contacts.orEmpty().sortedBy { it.displayName.lowercase() }
    }
    val virtualKey = remember(status.book, status.journalName) {
        status.journalName?.let(model::virtualContactKey)
    }
    val groups = remember(contacts) {
        ContactCategory.entries.associateWith { group -> contacts.filter(group::contains) }
    }
    val ready = management?.available == true && !management.busy
    val canChange = ready && status.canRefresh && !status.loading
    val onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit = { action, completed ->
        if (management == null) completed(Result.failure(IllegalStateException("Kein Companion verbunden.")))
        else model.manageCompanion(management.session, action, completed)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { settingsOpen = true }, enabled = management != null) {
                Text("Kontakteinstellungen")
            }
            TextButton(onClick = model::refreshContacts, enabled = canChange) { Text("Aktualisieren") }
            if (category != ContactCategory.OTHER) {
                TextButton(onClick = { adding = true }, enabled = canChange) { Text("Kontakt hinzufügen") }
            }
        }
        if (management == null) {
            Text("Verbinde einen Companion, um seine Kontakte zu verwalten.")
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ContactCategory.entries.forEach { option ->
                    val count = groups.getValue(option).size
                    if (option != ContactCategory.OTHER || count > 0 || category == option) {
                        FilterChip(
                            selected = category == option,
                            onClick = { category = option },
                            label = { Text("${option.label} $count") },
                        )
                    }
                }
            }
            if (status.loading) Text("Kontaktliste wird geladen …")
            status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (status.book != null) {
                val rows = groups.getValue(category)
                if (rows.isEmpty()) Text("Keine Kontakte in dieser Kategorie.")
                key(category) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(rows, key = { it.publicKey }) { contact ->
                            HorizontalDivider()
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(role = Role.Button) { selectedKey = contact.publicKey }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(contact.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${if (contact.publicKey == virtualKey) "Gerätekontakt" else contact.typeLabel} · ${contact.publicKey.take(12)}",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                if (contact.isFavorite) {
                                    Icon(painterResource(R.drawable.ic_contact_star), contentDescription = "Favorit",
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val contact = contacts.firstOrNull { it.publicKey == selectedKey }
    val removing = deleting
    when {
        adding -> AddContactDialog(category, canChange, onChange) { adding = false }
        removing != null -> RemoveContactDialog(removing, canChange, onChange) { deleting = null }
        contact != null -> ContactDetailsDialog(
            contact, canChange, onChange,
            onRemove = { deleting = contact },
            onDismiss = { selectedKey = null },
        )
        settingsOpen && management != null -> ContactSettingsDialog(management, onChange) { settingsOpen = false }
    }
}

@Composable
private fun ContactDetailsDialog(
    contact: CompanionContact,
    enabled: Boolean,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var answers by remember(contact.publicKey) { mutableStateOf(emptyMap<DiscoverInfo, String>()) }
    var reading by remember(contact.publicKey) { mutableStateOf(false) }
    var pending by remember(contact.publicKey) { mutableStateOf(false) }
    var error by remember(contact.publicKey) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(contact.displayName, Modifier.weight(1f))
                IconToggleButton(
                    checked = contact.isFavorite,
                    enabled = enabled && !pending,
                    onCheckedChange = { favorite ->
                        pending = true
                        error = null
                        onChange(CompanionAction.SetContactFavorite(contact.publicKey, favorite)) { result ->
                            pending = false
                            result.onFailure { error = it.message ?: "Favoritenmarkierung konnte nicht bestätigt werden." }
                        }
                    },
                ) {
                    Icon(
                        painterResource(if (contact.isFavorite) R.drawable.ic_contact_star else R.drawable.ic_contact_star_outline),
                        contentDescription = "Favorit",
                        tint = if (contact.isFavorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(contact.typeLabel)
                Text(contact.publicKey, style = MaterialTheme.typography.bodySmall)
                if (ContactCategory.REPEATER.contains(contact)) {
                    RepeaterInfoActions(answers[DiscoverInfo.OWNER], answers[DiscoverInfo.REGIONS], enabled && !pending) { info ->
                        pending = true
                        reading = true
                        answers = answers - info
                        error = null
                        onChange(CompanionAction.ReadContactInfo(contact.publicKey, info)) { result ->
                            pending = false
                            reading = false
                            result.onSuccess { text -> if (text != null) answers = answers + (info to text) }
                                .onFailure { error = it.message ?: "Abruf fehlgeschlagen." }
                        }
                    }
                }
                if (pending) Text(if (reading) "Repeater wird abgefragt …" else "Favoritenmarkierung wird abgeglichen …")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !pending) { Text("Schließen") } },
        dismissButton = { TextButton(onClick = onRemove, enabled = enabled && !pending) { Text("Löschen") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContactSettingsDialog(
    status: ManagementStatus,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var initialRead by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf<CompanionAction?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = status.available && !status.busy && status.canReadContactSettings && pending == null
    val enabled = ready && !initialRead

    fun run(action: CompanionAction) {
        if (!ready || pending != null) return
        initialRead = false
        pending = action
        error = null
        onChange(action) { result ->
            pending = null
            result.onFailure { error = it.message ?: "Kontakteinstellung konnte nicht bestätigt werden." }
        }
    }

    LaunchedEffect(ready) {
        if (ready && initialRead) run(CompanionAction.ReadContactSettings)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Companion-Kontakteinstellungen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                status.autoAddConfig?.let { config ->
                    val allTypes = status.autoAddAll
                    if (allTypes != null) {
                        ContactSettingSwitch("Alle Kontakttypen aufnehmen", allTypes, enabled) {
                            run(CompanionAction.SetAutoAddAll(it))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AutoAddContactType.entries.forEach { type ->
                                FilterChip(
                                    selected = allTypes || config.includes(type),
                                    onClick = { run(CompanionAction.SetAutoAddType(type, !config.includes(type))) },
                                    enabled = enabled && !allTypes,
                                    label = { Text(type.label) },
                                )
                            }
                        }
                        if (!allTypes) {
                            Text("Ohne ausgewählten Typ erfolgt die Aufnahme manuell.", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (pending == null) {
                        Text("Aufnahmemodus konnte nicht gelesen werden.")
                    }
                    if (config.wireHopLimit != null) {
                        AutoAddHopField(config.maxHops, enabled) { run(CompanionAction.SetAutoAddMaxHops(it)) }
                    } else {
                        Text("Die Hop-Grenze ist auf dieser Companion-Firmware nicht verfügbar.")
                    }
                    HorizontalDivider()
                    Column {
                        ContactSettingSwitch("Ältere löschen", config.overwriteOldest, enabled) {
                            run(CompanionAction.SetOverwriteOldest(it))
                        }
                        Text("Bei voller Kontaktliste ersetzt der Companion den ältesten Kontakt ohne Stern.")
                    }
                }
                when {
                    !status.available -> Text("Companion erneut verbinden.")
                    !status.canReadContactSettings -> Text("Auf dieser Companion-Firmware nicht verfügbar.")
                    pending == CompanionAction.ReadContactSettings -> Text("Einstellung wird gelesen …")
                    pending != null -> Text("Warte auf Bestätigung des Companion …")
                    initialRead -> Text("Warte auf den Companion …")
                    status.autoAddConfig == null && error == null -> Text("Aktuelle Einstellungen unbekannt.")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
        dismissButton = {
            TextButton(onClick = { run(CompanionAction.ReadContactSettings) }, enabled = ready) { Text("Neu lesen") }
        },
    )
}

@Composable
private fun ContactSettingSwitch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(
            checked = checked, onCheckedChange = onChange, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun AutoAddHopField(maxHops: Int?, enabled: Boolean, onSave: (Int?) -> Unit) {
    var input by remember(maxHops) { mutableStateOf(maxHops?.toString().orEmpty()) }
    val focusManager = LocalFocusManager.current
    val hops = input.toIntOrNull()
    val valid = input.isEmpty() || (hops != null && hops in 0..CompanionManagement.MAX_AUTO_ADD_HOPS)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            label = { Text("Maximale Hops") },
            placeholder = { Text("Unbegrenzt") },
            supportingText = { Text("Leer = unbegrenzt, 0 = nur direkt, sonst 1–63.") },
            singleLine = true, enabled = enabled, isError = !valid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
                focusManager.clearFocus()
                onSave(hops)
            },
            enabled = enabled && valid && hops != maxHops,
        ) { Text("Speichern") }
    }
}

@Composable
private fun AddContactDialog(
    category: ContactCategory, enabled: Boolean,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit, onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var publicKey by remember { mutableStateOf("") }
    val action = CompanionAction.AddContact(publicKey, name, category)
    val valid = CompanionManagement.addContact(action) != null
    ContactChangeDialog("Kontakt hinzufügen · ${category.label}", "Hinzufügen", enabled && valid, action, onChange, onDismiss) {
        OutlinedTextField(
            name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            publicKey, { publicKey = it }, label = { Text("Öffentlicher Schlüssel") }, singleLine = true,
            supportingText = { Text("64 Hex-Zeichen") }, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RemoveContactDialog(
    contact: CompanionContact, enabled: Boolean,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit, onDismiss: () -> Unit,
) {
    ContactChangeDialog("Kontakt löschen?", "Löschen", enabled, CompanionAction.RemoveContact(contact.publicKey),
        onChange, onDismiss) {
        Text(contact.displayName, style = MaterialTheme.typography.titleSmall)
        Text(contact.publicKey, style = MaterialTheme.typography.bodySmall)
        Text("Der Kontakt wird aus dem Kontaktbuch des Companions entfernt.")
    }
}

@Composable
private fun ContactChangeDialog(
    title: String, confirm: String, enabled: Boolean, action: CompanionAction,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(title) },
        confirmButton = {
            TextButton(onClick = {
                focusManager.clearFocus()
                saving = true
                error = null
                onChange(action) { result ->
                    saving = false
                    result.fold(onSuccess = { onDismiss() }, onFailure = { error = it.message })
                }
            }, enabled = enabled && !saving) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Abbrechen") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content()
                if (saving) Text("Kontaktbuch wird abgeglichen …")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}
