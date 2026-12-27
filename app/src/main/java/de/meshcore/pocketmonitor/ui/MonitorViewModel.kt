package de.meshcore.pocketmonitor.ui

import de.meshcore.pocketmonitor.protocol.GpsQuery
import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import de.meshcore.pocketmonitor.tcp.TcpEndpoint
import de.meshcore.pocketmonitor.CompanionReceiveService
import de.meshcore.pocketmonitor.PocketMonitorApplication
import de.meshcore.pocketmonitor.protocol.PrivateRetryOptions
import de.meshcore.pocketmonitor.protocol.TracePath
import de.meshcore.pocketmonitor.protocol.TraceRoute
import de.meshcore.pocketmonitor.protocol.TraceSeriesOptions
import de.meshcore.pocketmonitor.protocol.PrivateRoute
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.GroupSend
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.meshcore.pocketmonitor.protocol.ChannelDecoding
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.RadioChannel
import de.meshcore.pocketmonitor.protocol.RoomServer
import de.meshcore.pocketmonitor.protocol.RepeaterAdmin
import de.meshcore.pocketmonitor.protocol.RepeaterSort
import de.meshcore.pocketmonitor.rx.CompanionHistory
import de.meshcore.pocketmonitor.rx.DEFAULT_HISTORY_AGE_DAYS
import de.meshcore.pocketmonitor.rx.HistoryChannel
import de.meshcore.pocketmonitor.rx.HISTORY_DAY_MS
import de.meshcore.pocketmonitor.rx.KnownCompanion
import de.meshcore.pocketmonitor.rx.LegacyJournalImport
import de.meshcore.pocketmonitor.rx.MessageCursor
import de.meshcore.pocketmonitor.rx.RADIO_RETENTION_DAYS_KEY
import de.meshcore.pocketmonitor.rx.radioRetentionRange
import de.meshcore.pocketmonitor.security.ServerCredentialTarget
import de.meshcore.pocketmonitor.security.ServerKind
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import de.meshcore.pocketmonitor.ble.CompanionDevice
import de.meshcore.pocketmonitor.ble.CompanionScanner
import de.meshcore.pocketmonitor.rx.JournalSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ScanState(
    val devices: List<CompanionDevice> = emptyList(),
    val selected: CompanionDevice? = null,
    val scanning: Boolean = false,
    val message: String? = null,
)

internal class MonitorViewModel(application: Application) : AndroidViewModel(application) {
    private val scanner = CompanionScanner(application)
    private val history = CompanionHistory.get(application)
    private val preferences = application.getSharedPreferences("conversation_preferences", Context.MODE_PRIVATE)
    private val livePreferences = application.getSharedPreferences("live_preferences", Context.MODE_PRIVATE)
    private val app = application as PocketMonitorApplication
    private val connection = app.connection
    val serverPasswords = app.serverPasswords
    private var terminal: CliTerminalState? = null
    private val repeaterTerminals = mutableMapOf<ServerCredentialTarget, CliTerminalState>()
    private val mutableCompanions = MutableStateFlow<List<KnownCompanion>>(emptyList())
    val companions = mutableCompanions.asStateFlow()
    private val mutableSelectedCompanion = MutableStateFlow<String?>(null)
    val selectedCompanion = mutableSelectedCompanion.asStateFlow()
    private val mutableHistoryError = MutableStateFlow<String?>(null)
    val historyError = mutableHistoryError.asStateFlow()
    private val mutableHistoryReady = MutableStateFlow(false)
    val historyReady = mutableHistoryReady.asStateFlow()
    private val mutableHistoryCleanup = MutableStateFlow(HistoryCleanupState())
    val historyCleanup = mutableHistoryCleanup.asStateFlow()
    private val mutableRadioRetentionDays = MutableStateFlow(savedRadioRetentionDays())
    val radioRetentionDays = mutableRadioRetentionDays.asStateFlow()
    private val mutableRestoreRevision = MutableStateFlow(0)
    val restoreRevision = mutableRestoreRevision.asStateFlow()
    private val mutableScan = MutableStateFlow(ScanState())
    val scan = mutableScan.asStateFlow()
    val connectionStatus = connection.status
    private val tcpPreferences = application.getSharedPreferences("tcp_connection", Context.MODE_PRIVATE)
    val tcpHost get() = tcpPreferences.getString("host", "").orEmpty()
    val tcpPort get() = tcpPreferences.getInt("port", TcpEndpoint.DEFAULT_PORT)
    val tcpAutoReconnect = connection.tcpAutoReconnect
    private val mutableTcpError = MutableStateFlow<String?>(null)
    val tcpError = mutableTcpError.asStateFlow()
    val discover = connection.discover
    val traces = connection.traces
    val traceSeries = connection.traceSeries
    val traceHistory = history.traceHistory

    fun startTraceSeries(session: String, route: TraceRoute, name: String?, options: TraceSeriesOptions) =
        connection.startTraceSeries(session, route, name, options)

    fun cancelTraceSeries() = connection.cancelTraceSeries()
    val groupSender = connection.groupSender
    val privateSender = connection.privateSender
    val privatePath = connection.privatePath
    val roomMemberships = connection.roomMemberships
    val repeaterAdmin = connection.repeaterAdmin
    val liveRepeaters = connection.liveRepeaters
    private val mutablePrivateOptionsRevision = MutableStateFlow(0L)
    val privateOptionsRevision = mutablePrivateOptionsRevision.asStateFlow()

    fun liveRepeaterSort(): RepeaterSort {
        val saved = livePreferences.getString("repeater_sort", null)
        return RepeaterSort.entries.firstOrNull { it.name == saved } ?: RepeaterSort.RECENT
    }

    fun saveLiveRepeaterSort(sort: RepeaterSort) {
        livePreferences.edit { putString("repeater_sort", sort.name) }
    }

    fun sendPrivate(session: String, companion: String, key: String, text: String,
                    options: PrivateRetryOptions, completed: (String?) -> Unit) {
        connection.sendPrivate(session, companion, key, text, options) { error ->
            viewModelScope.launch { completed(error) }
        }
    }

    fun loginServer(
        session: String,
        target: ServerCredentialTarget,
        password: String,
        save: Boolean,
        completed: (String?) -> Unit,
        storageError: (String) -> Unit,
    ) {
        val current = connectionStatus.value
        if (current.management?.session != session || current.contacts.journalName != target.companion) {
            completed("Companion ist nicht mehr verbunden.")
            return
        }
        val command = when (target.kind) {
            ServerKind.ROOM -> RoomServer.login(target.server, password)
            ServerKind.REPEATER -> RepeaterAdmin.login(target.server, password)
        }
        if (command == null) {
            completed("Ungültiges Passwort.")
            return
        }
        val authenticated: (() -> Unit)? = if (save && password.isNotEmpty()) {
            {
                viewModelScope.launch {
                    try {
                        serverPasswords.save(target, password)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        storageError("Anmeldung bestätigt. Passwort konnte nicht gespeichert werden.")
                    }
                }
            }
        } else null
        val action = when (target.kind) {
            ServerKind.ROOM -> CompanionAction.LoginRoom(target.server, command, authenticated)
            ServerKind.REPEATER -> CompanionAction.Repeater.Login(
                target.server, command, repeaterRoutingOptions(target.companion, target.server),
            )
        }
        manageCompanion(session, action) { result ->
            if (target.kind == ServerKind.REPEATER && result.isSuccess) authenticated?.invoke()
            completed(result.exceptionOrNull()?.message)
        }
    }

    fun logoutRoom(session: String, key: String, completed: (String?) -> Unit) {
        manageCompanion(session, CompanionAction.LogoutRoom(key)) { completed(it.exceptionOrNull()?.message) }
    }

    fun sendRoom(session: String, companion: String, key: String, text: String,
                 options: PrivateRetryOptions, completed: (String?) -> Unit) {
        connection.sendRoom(session, companion, key, text, options) { error ->
            viewModelScope.launch { completed(error) }
        }
    }

    fun resetPrivatePath(session: String, companion: String, key: String, completed: (String?) -> Unit) {
        manageCompanion(session, CompanionAction.ResetPrivatePath(key)) { result ->
            if (result.isSuccess) {
                val saved = privateRetryOptions(companion, key)
                savePrivateRetryOptions(companion, key, saved.copy(manualRouting = false))
            }
            completed(result.exceptionOrNull()?.message)
        }
    }

    fun groupScope(companion: String, channel: String) = history.groupScope(companion, channel)

    fun groupRepeats(id: Long) = history.groupRepeats(id)

    fun groupReceptionPaths(companion: String, messageId: Long) = history.groupReceptionPaths(companion, messageId)

    fun groupRepeaterNames(companion: String) = history.groupRepeaterNames(companion)

    fun sendGroup(session: String, companion: String, channel: String, text: String, scope: String,
                  completed: (String?) -> Unit) {
        connection.sendGroup(session, companion, channel, text, scope) { error ->
            viewModelScope.launch { completed(error) }
        }
    }

    init {
        viewModelScope.launch {
            connectionStatus.collect { status ->
                if (terminal?.session != status.management?.session) terminal = null
                repeaterTerminals.entries.removeAll { it.value.session != status.management?.session }
            }
        }
        viewModelScope.launch {
            connection.companion.collect { companion ->
                if (companion != null) {
                    mutableSelectedCompanion.value = companion.id
                    mutableCompanions.value = listOf(companion) + companions.value.filter { it.id != companion.id }
                }
            }
        }
        viewModelScope.launch {
            val known = withContext(Dispatchers.IO) {
                try {
                    LegacyJournalImport(history, File(application.filesDir, "rx")).run(System.currentTimeMillis())
                    pruneHistory()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mutableHistoryError.value = "Historie konnte nicht vollständig vorbereitet werden: ${e.message}"
                }
                try {
                    history.knownCompanions()
                } catch (e: android.database.sqlite.SQLiteException) {
                    mutableHistoryError.value = "Historie konnte nicht geöffnet werden: ${e.message}"
                    emptyList()
                }
            }
            val connected = connection.companion.value?.takeIf { connectionStatus.value.active }
            mutableCompanions.value = listOfNotNull(connected) + known.filter { it.id != connected?.id }
            mutableSelectedCompanion.value = connected?.id ?: known.firstOrNull()?.id
            mutableHistoryReady.value = true
            while (true) {
                delay(60_000)
                try {
                    withContext(Dispatchers.IO) { pruneHistory() }
                } catch (e: android.database.sqlite.SQLiteException) {
                    mutableHistoryError.value = "Historie konnte nicht bereinigt werden: ${e.message}"
                }
            }
        }
    }

    private fun savedRadioRetentionDays(): Int =
        livePreferences.getInt(RADIO_RETENTION_DAYS_KEY, DEFAULT_HISTORY_AGE_DAYS)

    private fun pruneHistory() = synchronized(history) {
        // Read the limit and prune under the same lock used to restore the database and its settings.
        history.prune(radioRetentionDays = savedRadioRetentionDays())
    }

    fun setRadioRetentionDays(days: Int) {
        require(days in radioRetentionRange)
        livePreferences.edit { putInt(RADIO_RETENTION_DAYS_KEY, days) }
        mutableRadioRetentionDays.value = days
    }

    suspend fun refreshRestoredHistory() {
        val known = withContext(Dispatchers.IO) { history.knownCompanions() }
        mutableCompanions.value = known
        mutableSelectedCompanion.value = known.firstOrNull()?.id
        mutableHistoryError.value = null
        mutableRadioRetentionDays.value = savedRadioRetentionDays()
        mutablePrivateOptionsRevision.value++
        mutableRestoreRevision.value++
    }

    suspend fun databaseSizeBytes(): Long? = withContext(Dispatchers.IO) {
        try {
            history.databaseSizeBytes()
        } catch (_: SQLiteException) {
            null
        }
    }

    fun deleteOldMessages(days: Int) {
        if (!historyReady.value || mutableHistoryCleanup.value.running) return
        val cutoff = System.currentTimeMillis() - days * HISTORY_DAY_MS
        mutableHistoryCleanup.value = HistoryCleanupState(running = true)
        viewModelScope.launch {
            mutableHistoryCleanup.value = try {
                val result = withContext(Dispatchers.IO) { history.deleteMessagesBefore(cutoff) }
                val deleted = when (result.deletedMessages) {
                    0 -> "Keine passenden Nachrichten gefunden."
                    1 -> "1 Nachricht gelöscht."
                    else -> "${result.deletedMessages} Nachrichten gelöscht."
                }
                HistoryCleanupState(
                    message = if (result.compacted) "$deleted Datenbank verdichtet."
                        else "$deleted Datenbank konnte nicht vollständig verdichtet werden.",
                    error = !result.compacted,
                )
            } catch (_: SQLiteException) {
                HistoryCleanupState(message = "Alte Nachrichten konnten nicht gelöscht werden.", error = true)
            }
        }
    }

    fun selectHistory(id: String) {
        if (!connectionStatus.value.active) mutableSelectedCompanion.value = id
    }

    fun startScan() {
        if (connectionStatus.value.active || scan.value.scanning) return
        mutableScan.value = ScanState(scanning = true)
        scanner.start(onDevice = { device ->
            val state = mutableScan.value
            val devices = state.devices
            if (devices.none { it.address == device.address }) {
                mutableScan.value = state.copy(devices = devices + device, selected = state.selected ?: device)
            }
        }, onDone = { error ->
            val state = mutableScan.value
            mutableScan.value = state.copy(scanning = false, message = error ?:
                if (state.devices.isEmpty()) "Keine Geräte mit Companion-Dienst gefunden." else null)
        })
    }

    fun stopScan() {
        scanner.stop()
        mutableScan.value = scan.value.copy(scanning = false)
    }

    fun permissionDenied() {
        mutableScan.value = scan.value.copy(message = "BLE-Scan-Berechtigung fehlt. Bitte in den App-Einstellungen erlauben.")
    }

    fun select(device: CompanionDevice) {
        mutableScan.value = scan.value.copy(selected = device)
    }

    fun connect(): Boolean {
        if (!historyReady.value || connectionStatus.value.active) return false
        val device = scan.value.selected ?: return false
        stopScan()
        return try {
            CompanionReceiveService.start(getApplication(), device)
            true
        } catch (_: SecurityException) {
            permissionDenied()
            false
        } catch (_: IllegalStateException) {
            mutableScan.value = scan.value.copy(message = "Hintergrundempfang konnte nicht gestartet werden.")
            false
        }
    }

    fun connectTcp(endpoint: TcpEndpoint): Boolean {
        if (!historyReady.value || connectionStatus.value.active) return false
        stopScan()
        mutableTcpError.value = null
        tcpPreferences.edit {
            putString("host", endpoint.host)
            putInt("port", endpoint.port)
        }
        return try {
            CompanionReceiveService.start(getApplication(), endpoint)
            true
        } catch (_: SecurityException) {
            mutableTcpError.value = "TCP-Hintergrundempfang ist nicht erlaubt."
            false
        } catch (_: IllegalStateException) {
            mutableTcpError.value = "TCP-Hintergrundempfang konnte nicht gestartet werden."
            false
        }
    }

    fun setTcpAutoReconnect(enabled: Boolean) = connection.setTcpAutoReconnect(enabled)

    fun disconnect() = CompanionReceiveService.stop(getApplication())

    fun watchPrivatePath(session: String, key: String, watching: Boolean) =
        connection.watchPrivatePath(session, key, watching)

    fun refreshContacts() = connection.refreshContacts()

    fun sendDiscover() = connection.sendDiscover()

    fun sendTrace(session: String, path: TracePath) =
        connection.sendTrace(session, path)

    fun cliTerminal(session: String): CliTerminalState =
        terminal?.takeIf { it.session == session } ?: CliTerminalState(session).also { terminal = it }

    fun repeaterCliTerminal(session: String, target: ServerCredentialTarget): CliTerminalState =
        repeaterTerminals[target]?.takeIf { it.session == session } ?: CliTerminalState(session).also {
            repeaterTerminals[target] = it
        }

    suspend fun readGpsDiagnostics(session: String, queries: Set<GpsQuery>) =
        connection.readGpsDiagnostics(session, queries)

    suspend fun readHf(session: String, refresh: Boolean) = connection.readHf(session, refresh)

    fun manageCompanion(session: String, action: CompanionAction, completed: (Result<String?>) -> Unit) {
        connection.manage(session, action) { result ->
            viewModelScope.launch { completed(result) }
        }
    }

    fun refreshChannels() = connection.refreshChannels()

    val historyRevision: Long get() = history.revision

    fun unreadSnapshot() = history.unreadSnapshot()

    suspend fun markMessagesRead(companion: String, channel: String, ids: List<Long>) =
        withContext(Dispatchers.IO) { history.markRead(companion, channel, ids) }

    suspend fun markAllChannelMessagesRead(companion: String) =
        withContext(Dispatchers.IO) { history.markAllChannelMessagesRead(companion) }

    fun historyChannels(companion: String, kind: ConversationKind) =
        history.channels(companion, private = kind == ConversationKind.PRIVATE, rooms = kind == ConversationKind.ROOM)

    suspend fun deleteArchivedChannel(companion: String, identity: String) =
        withContext(Dispatchers.IO) { history.deleteArchivedChannel(companion, identity) }

    fun conversationOrder(kind: ConversationKind): ConversationOrder {
        val saved = preferences.getString(kind.orderKey, null)
        return ConversationOrder.entries.firstOrNull { it.name == saved } ?: ConversationOrder.ALPHABETICAL
    }

    fun saveConversationOrder(kind: ConversationKind, order: ConversationOrder) {
        preferences.edit { putString(kind.orderKey, order.name) }
    }

    fun privateRetryOptions(companion: String, contact: String): PrivateRetryOptions =
        readRoutingOptions(privateRetryKey(companion, contact), PrivateRetryOptions())

    fun repeaterRoutingOptions(companion: String, contact: String): PrivateRetryOptions =
        readRoutingOptions("repeater_routing/$companion/$contact", PrivateRetryOptions(pathAttempts = 1, floodAttempts = 1))

    private fun readRoutingOptions(key: String, defaults: PrivateRetryOptions): PrivateRetryOptions {
        val route = PrivateRoute.create(
            preferences.getInt("$key/route_width", 1),
            preferences.getString("$key/route_hops", null)?.split(',').orEmpty(),
        )
        val savedScope = preferences.getString("$key/flood_scope", null)
        val scope = when (savedScope) {
            GroupSend.UNSCOPED -> savedScope
            GroupSend.DEFAULT, null -> GroupSend.DEFAULT
            else -> CompanionManagement.namedScope(savedScope) ?: GroupSend.DEFAULT
        }
        return PrivateRetryOptions(
            pathAttempts = preferences.getInt("$key/path", defaults.pathAttempts)
                .takeIf { it in 1..PrivateRetryOptions.MAX_ATTEMPTS } ?: defaults.pathAttempts,
            floodAttempts = preferences.getInt("$key/flood", defaults.floodAttempts)
                .takeIf { it in 1..PrivateRetryOptions.MAX_ATTEMPTS } ?: defaults.floodAttempts,
            resetPathForFlood = preferences.getBoolean("$key/reset_path", defaults.resetPathForFlood),
            floodScope = scope,
            manualRouting = route != null && preferences.getBoolean("$key/manual", false),
            manualRoute = route,
        )
    }

    fun savePrivateRetryOptions(companion: String, contact: String, options: PrivateRetryOptions) =
        saveRoutingOptions(privateRetryKey(companion, contact), options)

    fun saveRepeaterRoutingOptions(companion: String, contact: String, options: PrivateRetryOptions) =
        saveRoutingOptions("repeater_routing/$companion/$contact", options)

    private fun saveRoutingOptions(key: String, options: PrivateRetryOptions) {
        preferences.edit {
            putInt("$key/path", options.pathAttempts)
            putInt("$key/flood", options.floodAttempts)
            putBoolean("$key/reset_path", options.resetPathForFlood)
            putString("$key/flood_scope", options.floodScope)
            putBoolean("$key/manual", options.manualRouting)
            putInt("$key/route_width", options.manualRoute?.width ?: 1)
            putString("$key/route_hops", options.manualRoute?.hops?.joinToString(","))
        }
        mutablePrivateOptionsRevision.value++
    }

    private fun privateRetryKey(companion: String, contact: String): String =
        "private_retry/$companion/$contact"

    suspend fun markConversationReadThrough(companion: String, channel: String, through: Long) =
        withContext(Dispatchers.IO) { history.markReadThrough(companion, channel, through) }

    fun virtualContactKey(companion: String) = connection.virtualContactKey(companion)

    fun channelMessages(
        companion: String, channel: String, before: MessageCursor?, limit: Int, includeUnreadThrough: Boolean = false,
        roomSenderNames: Map<String, String> = emptyMap(),
        virtualContactKey: String? = null, countPages: Boolean = false,
    ) = history.messages(companion, channel, before, limit, includeUnreadThrough, roomSenderNames,
        connection.channelDecoding(companion) ?: ChannelDecoding.default, virtualContactKey, countPages)

    // Called by the live view's single IO reader.
    private var publicChannels: Pair<String, List<HistoryChannel>>? = null
    private var publicDecoding = ChannelDecoding.default
    private var publicRevision = -1L

    fun channelDecoding(companion: String): ChannelDecoding {
        connection.channelDecoding(companion)?.let { return it }
        val revision = history.configRevision
        if (publicRevision == revision && publicChannels?.first == companion) return publicDecoding
        val channels = history.channels(companion, currentOnly = true)
        val config = companion to channels
        if (config != publicChannels) {
            val restored = channels.mapNotNull { RadioChannel.restorePublic(it.name, it.identity) }
            publicDecoding = if (restored.isEmpty()) ChannelDecoding.default else ChannelDecoding(restored)
            publicChannels = config
        }
        publicRevision = revision
        return publicDecoding
    }

    fun journalSnapshot(companion: String, previous: JournalSnapshot?, before: Long?): JournalSnapshot =
        history.journal(companion, previous, before, connection.historyError)

    override fun onCleared() {
        scanner.stop()
    }
}
