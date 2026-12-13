package de.meshcore.pocketmonitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.meshcore.pocketmonitor.R
import de.meshcore.pocketmonitor.ble.ContactStatus
import de.meshcore.pocketmonitor.ble.ManagementStatus
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.ContactCategory
import java.text.Collator

@Composable
internal fun RepeaterAdminView(
    status: ContactStatus,
    management: ManagementStatus?,
    model: MonitorViewModel,
    modifier: Modifier = Modifier,
) {
    val companion = status.journalName
    if (companion == null || management == null) {
        Text("Verbinde einen Companion, um Repeater zu verwalten.", modifier)
        return
    }

    val repeaters = remember(status.book) {
        val names = Collator.getInstance().apply { strength = Collator.SECONDARY }
        status.book?.list?.contacts.orEmpty().filter(ContactCategory.REPEATER::contains)
            .sortedWith(compareByDescending<CompanionContact> { it.isFavorite }
                .thenBy(names) { it.displayName }
                .thenBy { it.publicKey })
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val selected = repeaters.firstOrNull { it.publicKey == selectedKey }
    val back = { selectedKey = null }
    BackHandler(enabled = selected != null, onBack = back)
    if (selected != null) {
        key(selected.publicKey) {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = back) { Text("‹ Repeater-Liste") }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(selected.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(selected.publicKey, style = MaterialTheme.typography.bodySmall)
                    status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    RepeaterAdminControls(
                        selected.publicKey, companion, management.session,
                        management.available && !management.busy && !status.loading && status.canRefresh,
                        model, repeaters,
                    )
                }
            }
        }
    } else {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (status.loading) Text("Kontaktliste wird geladen …")
            status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (repeaters.isEmpty()) {
                if (status.book != null && !status.loading) Text("Keine Repeater in der Kontaktliste.")
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Repeater suchen") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                val needle = query.trim()
                val matches = remember(repeaters, needle) {
                    repeaters.filter {
                        it.displayName.contains(needle, ignoreCase = true) ||
                            it.publicKey.contains(needle, ignoreCase = true)
                    }
                }
                if (matches.isEmpty()) Text("Keine passenden Repeater.")
                LazyColumn(Modifier.weight(1f), state = listState) {
                    items(matches, key = { it.publicKey }) { repeater ->
                        HorizontalDivider()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { selectedKey = repeater.publicKey }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(repeater.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(repeater.publicKey.take(12), style = MaterialTheme.typography.bodySmall)
                            }
                            if (repeater.isFavorite) {
                                Icon(
                                    painterResource(R.drawable.ic_contact_star),
                                    contentDescription = "Favorit",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
