package de.meshcore.pocketmonitor.ble

import de.meshcore.pocketmonitor.protocol.GpsQuery
import de.meshcore.pocketmonitor.protocol.GpsSky
import de.meshcore.pocketmonitor.protocol.GpsSnapshot
import de.meshcore.pocketmonitor.protocol.HfQuery
import de.meshcore.pocketmonitor.protocol.HfSample
import de.meshcore.pocketmonitor.protocol.HfSession
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.core.content.edit
import de.meshcore.pocketmonitor.backup.CompanionSetup
import de.meshcore.pocketmonitor.backup.CompanionSetupTransfer
import de.meshcore.pocketmonitor.backup.SetupRestoreProgress
import de.meshcore.pocketmonitor.backup.SetupRestoreResult
import de.meshcore.pocketmonitor.protocol.GroupSend
import de.meshcore.pocketmonitor.protocol.GroupSendStatus
import de.meshcore.pocketmonitor.protocol.PrivateRetry
import de.meshcore.pocketmonitor.protocol.RoomAccess
import de.meshcore.pocketmonitor.protocol.RoomLoginExchange
import de.meshcore.pocketmonitor.protocol.RepeaterAccess
import de.meshcore.pocketmonitor.protocol.RepeaterAdmin
import de.meshcore.pocketmonitor.protocol.RepeaterAdminExchange
import de.meshcore.pocketmonitor.protocol.RepeaterAdminReply
import de.meshcore.pocketmonitor.protocol.RepeaterAdminRequest
import de.meshcore.pocketmonitor.protocol.RepeaterCli
import de.meshcore.pocketmonitor.protocol.RepeaterNeighbourPage
import de.meshcore.pocketmonitor.protocol.RepeaterNeighbourQuery
import de.meshcore.pocketmonitor.protocol.RepeaterPathStep
import de.meshcore.pocketmonitor.protocol.RepeaterRouting
import de.meshcore.pocketmonitor.protocol.RepeaterStatus
import de.meshcore.pocketmonitor.protocol.RoomServer
import de.meshcore.pocketmonitor.protocol.PrivateRetryOptions
import de.meshcore.pocketmonitor.protocol.PrivateRoute
import de.meshcore.pocketmonitor.protocol.PrivateSend
import de.meshcore.pocketmonitor.protocol.PrivateSendReceipt
import de.meshcore.pocketmonitor.protocol.PrivateSendStatus
import de.meshcore.pocketmonitor.protocol.PrivateSendStep
import de.meshcore.pocketmonitor.protocol.HeardRepeater
import de.meshcore.pocketmonitor.protocol.RepeaterAttribution
import de.meshcore.pocketmonitor.protocol.RepeaterWindow
import de.meshcore.pocketmonitor.protocol.ChannelDecoding
import de.meshcore.pocketmonitor.protocol.ChannelChange
import de.meshcore.pocketmonitor.protocol.ChannelQuery
import de.meshcore.pocketmonitor.protocol.ChannelReference
import de.meshcore.pocketmonitor.protocol.reference
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionAutoAddConfig
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.CompanionOtherParams
import de.meshcore.pocketmonitor.protocol.CompanionGps
import de.meshcore.pocketmonitor.protocol.CompanionPosition
import de.meshcore.pocketmonitor.protocol.CompanionProtocol
import de.meshcore.pocketmonitor.protocol.VirtualContact
import de.meshcore.pocketmonitor.protocol.CompanionRead
import de.meshcore.pocketmonitor.protocol.CompanionProtocol.Command
import de.meshcore.pocketmonitor.protocol.ContactListResult
import de.meshcore.pocketmonitor.protocol.ContactListTransfer
import de.meshcore.pocketmonitor.protocol.DiscoverCommandReply
import de.meshcore.pocketmonitor.protocol.DiscoverInfoExchange
import de.meshcore.pocketmonitor.protocol.DiscoverPath
import de.meshcore.pocketmonitor.protocol.canWriteDiscovered
import de.meshcore.pocketmonitor.protocol.discoverSaveError
import de.meshcore.pocketmonitor.protocol.matchesDiscovered
import de.meshcore.pocketmonitor.protocol.DiscoverReply
import de.meshcore.pocketmonitor.protocol.DiscoverSearches
import de.meshcore.pocketmonitor.protocol.FloodScope
import de.meshcore.pocketmonitor.protocol.PendingReply
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.MessageSyncQueue
import de.meshcore.pocketmonitor.protocol.MessageSyncStep
import de.meshcore.pocketmonitor.protocol.QueuedMessage
import de.meshcore.pocketmonitor.protocol.ChannelSlot
import de.meshcore.pocketmonitor.protocol.TelemetryMetric
import de.meshcore.pocketmonitor.protocol.TelemetryQuery
import de.meshcore.pocketmonitor.protocol.TraceCommand
import de.meshcore.pocketmonitor.protocol.TracePath
import de.meshcore.pocketmonitor.protocol.TracePhase
import de.meshcore.pocketmonitor.protocol.TraceResponse
import de.meshcore.pocketmonitor.protocol.TraceRun
import de.meshcore.pocketmonitor.protocol.TraceRadio
import de.meshcore.pocketmonitor.protocol.TraceRoute
import de.meshcore.pocketmonitor.protocol.TraceSchedule
import de.meshcore.pocketmonitor.protocol.TraceSeriesOptions
import de.meshcore.pocketmonitor.protocol.TraceSeriesProgress
import de.meshcore.pocketmonitor.protocol.TraceSeriesStatus
import de.meshcore.pocketmonitor.rx.RxFrame
import de.meshcore.pocketmonitor.rx.isJournalable
import de.meshcore.pocketmonitor.rx.CompanionHistory
import de.meshcore.pocketmonitor.rx.KnownCompanion
import de.meshcore.pocketmonitor.rx.HistoryChannel
import de.meshcore.pocketmonitor.rx.ReceptionWriter
import de.meshcore.pocketmonitor.tcp.CompanionTcpFrames
import de.meshcore.pocketmonitor.tcp.CompanionTcpTransport
import de.meshcore.pocketmonitor.tcp.TcpEndpoint
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ConnectionStatus(
    val message: String = "Getrennt",
    val active: Boolean = false,
    val error: Boolean = false,
    val contacts: ContactStatus = ContactStatus(),
    val management: ManagementStatus? = null,
    val channelError: String? = null,
    val channelManagement: ChannelManagementStatus? = null,
    val syncingMessages: Boolean = false,
    val messageSyncError: String? = null,
    val batteryMv: Int? = null,
    val noiseFloorDbm: Int? = null,
    val uptimeSeconds: Long? = null,
    val firmwareLabel: String? = null,
    val temperaturesDeciC: List<Int> = emptyList(),
    val discoverUnavailable: String? = "Zuerst einen Companion verbinden.",
    val traceSender: TraceSender? = null,
    val tcp: Boolean = false,
    val companionName: String? = null,
)

internal enum class TraceWait(val message: String) {
    Uncertain("Companion-Befehlsstatus unklar. Erneut verbinden."),
    Mtu("BLE-MTU für TRACE zu klein."),
    Window("Das TRACE-Funkzeitfenster läuft noch."),
    Busy("Bitte den laufenden Companion-Vorgang abwarten."),
}

internal enum class DiscoverWait(val message: String) {
    Command("Ein Companion-Befehl läuft …"),
    Group("Kanalnachricht wird gesendet …"),
    Private("Private Nachricht wird an den Companion übergeben …"),
    Path("Warte auf den Kontaktpfad …"),
    Trace("Warte auf die TRACE-Sendebestätigung …"),
    Contacts("Warte auf die Kontaktliste …"),
    Channels("Warte auf Kanal- und Scope-Daten …"),
    Telemetry("Warte auf Akku- und Funkwerte …"),
    Messages("Nachrichten werden abgeglichen …"),
}

internal data class TraceSender(val session: String, val mtu: Int, val unavailable: String?)

internal data class ChannelManagementStatus(
    val session: String,
    val companion: String,
    val channels: List<ChannelReference>,
    val hasFreeSlot: Boolean,
    val busy: Boolean,
)

internal data class ManagementStatus(
    val session: String,
    val scopeName: String?,
    val cliTextLimit: Int?,
    val repeaterCliTextLimit: Int?,
    val busy: Boolean,
    val available: Boolean,
    val position: CompanionPosition?,
    val advertLocationEnabled: Boolean?,
    val canSetAdvertLocation: Boolean,
    val gps: CompanionGps,
    val multiAcks: Boolean?,
    val canSetMultiAcks: Boolean,
    val pathHashWidth: Int?,
    val canSetPathHashWidth: Boolean,
    val canReadContactSettings: Boolean,
    val autoAddAll: Boolean?,
    val autoAddConfig: CompanionAutoAddConfig?,
    val hf: Map<HfQuery, HfSample>,
)

private class SetupExchange(val reply: CompanionRead) {
    val result = CompletableDeferred<ByteArray>()
}

private class ManagementTransaction(
    val action: CompanionAction,
    val completed: (Result<String?>) -> Unit,
) {
    var reply: CompanionRead? = null
    var verifyingScope: ByteArray? = null
    var verifyingOtherParam = false
    var expectedAutoAdd: CompanionAutoAddConfig? = null
    var cliPrefix: String? = null
    var channelChange: ChannelChange? = null
    var verifyingChannel = false
    val discoverPath = (action as? CompanionAction.ReadAnonInfo)?.let { DiscoverPath(it) }
    var discoverWriteAccepted = false
    var infoExchange: DiscoverInfoExchange? = null
    var repeaterExchange: RepeaterAdminExchange? = null
    var repeaterCommand: RepeaterCommand? = null
}

private class RepeaterCommand(
    val bytes: ByteArray, val request: RepeaterAdminRequest, val routing: RepeaterRouting,
) {
    var verifyingPath = false

    fun routeMismatch(flood: Boolean): String? = when {
        !routing.unexpectedRoute(flood) -> null
        flood -> "Der Companion hat den Repeater-Befehl über Flood statt Direct angenommen."
        else -> "Der Companion hat den Repeater-Befehl über Direct statt Flood angenommen."
    }
}

internal data class GroupSender(
    val session: String,
    val companion: String,
    val channels: Set<String>,
    val scopes: List<String>,
    val maxBytes: Int,
    val busy: Boolean,
)

internal data class LiveRepeaterSnapshot(val companion: String, val rows: List<HeardRepeater>)

internal data class PrivatePathSnapshot(val session: String, val key: String, val contact: CompanionContact?)

private class ContactByKeyQuery(val key: String) : CompanionRead(PrivateSend.readContact(key), CompanionProtocol.CONTACT)

internal data class PrivateSender(
    val session: String,
    val companion: String,
    val contacts: List<CompanionContact>,
    val repeaters: List<CompanionContact>,
    val firmwareVersion: Int,
    val pathHashWidth: Int,
    val textLimit: Int,
    val busy: Boolean,
)

internal data class RoomMembership(
    val pending: Boolean = false, val access: RoomAccess? = null, val error: String? = null,
)

internal data class RepeaterAdminState(
    val access: RepeaterAccess,
    val status: RepeaterStatus? = null,
    val receivedAtMs: Long? = null,
    val neighbours: RepeaterNeighbourPage? = null,
)

private class PrivateTransmission(
    val id: Long, val key: String, val wireTime: Long, val text: ByteArray, val options: PrivateRetryOptions,
    val room: Boolean,
) {
    val retry = PrivateRetry(options)
    var status = PrivateSendStatus.WAITING
    var timer: Runnable? = null
    var pathRevision = 0
    var scopeApplied = false
}

private enum class PrivateStage { READ_PATH, SET_PATH, RESET_PATH, VERIFY_DIRECT, VERIFY_FLOOD, SET_SCOPE, RESTORE_SCOPE, SEND }
private class PrivateCommand(
    val stage: PrivateStage,
    bytes: ByteArray,
    val pathRevision: Int,
    val expectedFlood: Boolean?,
    val afterRestore: (() -> Unit)?,
) {
    val reply = CompanionRead(bytes, when (stage) {
        PrivateStage.SEND -> PrivateSend.SENT
        PrivateStage.READ_PATH, PrivateStage.VERIFY_DIRECT, PrivateStage.VERIFY_FLOOD -> CompanionProtocol.CONTACT
        else -> CompanionProtocol.OK
    })
    val earlyAcks = mutableSetOf<Long>()
}

private enum class GroupStage { PREPARE, SEND, RESTORE }

private class GroupTransaction(
    val id: Long,
    val scope: String,
    val command: ByteArray,
    val completed: (String?) -> Unit,
) {
    var stage = GroupStage.PREPARE
    lateinit var reply: CompanionRead
    var status = GroupSendStatus.FAILED
    var error: String? = null
}

internal class ChannelCatalog(
    val journalName: String,
    val slots: List<ChannelSlot>,
    scope: FloodScope?,
    val complete: Boolean,
) {
    val liveDecoding = ChannelDecoding(slots.mapNotNull { it.channel.forLiveDiagnostics() }, scope)
}

@SuppressLint("MissingPermission") // Runtime permissions come from the activity; revocation is handled below.
internal class CompanionConnection(private val context: Context, private val history: CompanionHistory) {
    private val thread = HandlerThread("Companion").apply { start() }
    private val handler = Handler(thread.looper)
    private val virtualContacts = context.getSharedPreferences("virtual_contacts", Context.MODE_PRIVATE)
    fun virtualContactKey(companion: String): String? = virtualContacts.getString(companion, null)

    private val discoverPaths = context.getSharedPreferences("discover_pending_paths", Context.MODE_PRIVATE)
    private val installedPrivateRoutes = context.getSharedPreferences("installed_private_routes", Context.MODE_PRIVATE)
    private val mutableStatus = MutableStateFlow(ConnectionStatus())
    val status = mutableStatus.asStateFlow()
    private val mutableGroupSender = MutableStateFlow<GroupSender?>(null)
    val groupSender = mutableGroupSender.asStateFlow()
    private val mutablePrivateSender = MutableStateFlow<PrivateSender?>(null)
    val privateSender = mutablePrivateSender.asStateFlow()
    private val mutableRoomMemberships = MutableStateFlow<Map<String, RoomMembership>>(emptyMap())
    val roomMemberships = mutableRoomMemberships.asStateFlow()
    private val mutableRepeaterAdmin = MutableStateFlow<Map<String, RepeaterAdminState>>(emptyMap())
    val repeaterAdmin = mutableRepeaterAdmin.asStateFlow()
    private val mutablePrivatePath = MutableStateFlow<PrivatePathSnapshot?>(null)
    val privatePath = mutablePrivatePath.asStateFlow()
    private val mutableLiveRepeaters = MutableStateFlow<LiveRepeaterSnapshot?>(null)
    val liveRepeaters = mutableLiveRepeaters.asStateFlow()
    private val searches = DiscoverSearches()
    val discover = searches.history
    private val discoverCooldownTimer = object : Runnable {
        override fun run() {
            val remainingMs = searches.updateCooldown(SystemClock.elapsedRealtime())
            if (remainingMs > 0) handler.postDelayed(this, remainingMs)
        }
    }
    private val mutableTraces = MutableStateFlow<List<TraceRun>>(emptyList())
    val traces = mutableTraces.asStateFlow()
    private val mutableTraceSeries = MutableStateFlow<TraceSeriesProgress?>(null)
    val traceSeries = mutableTraceSeries.asStateFlow()
    private var traceSeriesJob: Job? = null

    private val mutableCompanion = MutableStateFlow<KnownCompanion?>(null)
    val companion = mutableCompanion.asStateFlow()

    @Volatile
    var historyError: String? = null
        private set

    @Volatile
    private var channelCatalog: ChannelCatalog? = null

    fun channelDecoding(journalName: String): ChannelDecoding? =
        channelCatalog?.takeIf { it.journalName == journalName }?.liveDecoding

    private val setupDispatcher = handler.asCoroutineDispatcher("Companion-Verwaltung")
    private var restoringHistory = false

    suspend fun withDisconnectedHistory(block: suspend () -> Unit) = withContext(setupDispatcher) {
        check(target == null && !restoringHistory) { "Für die App-Wiederherstellung zuerst den Companion trennen." }
        restoringHistory = true
        try {
            traceSeriesJob?.join()
            previousWriter?.join()
            withContext(Dispatchers.Main) { block() }
        } finally {
            restoringHistory = false
        }
    }

    fun reloadRestoredPreferences() {
        mutableTcpAutoReconnect.value = tcpPreferences.getBoolean("auto_reconnect", false)
    }

    suspend fun captureSetup(session: String, includeIdentity: Boolean): CompanionSetup =
        withContext(setupDispatcher) {
            val connection = checkNotNull(current) { "Companion ist getrennt." }
            connection.withSetup(session, restore = false) { transfer, identity ->
                transfer.capture(identity, includeIdentity)
            }
        }

    suspend fun restoreSetup(
        session: String,
        setup: CompanionSetup,
        restoreIdentity: Boolean,
        onProgress: (SetupRestoreProgress) -> Unit,
    ): SetupRestoreResult =
        withContext(setupDispatcher) {
            val connection = checkNotNull(current) { "Companion ist getrennt." }
            connection.withSetup(session, restore = true) { transfer, identity ->
                transfer.restore(setup, identity, restoreIdentity, onProgress)
            }
        }

    private var current: Session? = null
    private var previousWriter: Job? = null
    // A previous writer can report a failed dequeue after its session disconnected.
    private val failedQueueCommits = mutableSetOf<String>()
    private sealed interface Target {
        val name: String

        data class Ble(val device: CompanionDevice) : Target {
            override val name get() = device.name
        }

        data class Tcp(val endpoint: TcpEndpoint) : Target {
            override val name get() = endpoint.toString()
        }
    }

    private var target: Target? = null
    private var onStopped: (() -> Unit)? = null
    private var connectedOnce = false
    private var expectedTcpIdentity: String? = null
    private val tcpPreferences = context.getSharedPreferences("tcp_connection", Context.MODE_PRIVATE)
    private val mutableTcpAutoReconnect = MutableStateFlow(tcpPreferences.getBoolean("auto_reconnect", false))
    val tcpAutoReconnect = mutableTcpAutoReconnect.asStateFlow()
    private var retryDelaySeconds = 2L
    private val reconnect = Runnable { target?.let(::startSession) }

    fun connect(device: CompanionDevice, stopped: () -> Unit) = connect(Target.Ble(device), stopped)

    fun connect(endpoint: TcpEndpoint, stopped: () -> Unit) = connect(Target.Tcp(endpoint), stopped)

    private fun connect(request: Target, stopped: () -> Unit) {
        handler.post {
            if (restoringHistory) {
                stopped()
            } else if (target == null) {
                target = request
                onStopped = stopped
                connectedOnce = false
                expectedTcpIdentity = null
                retryDelaySeconds = 2
                startSession(request)
            }
        }
    }

    fun setTcpAutoReconnect(enabled: Boolean) {
        mutableTcpAutoReconnect.value = enabled
        tcpPreferences.edit { putBoolean("auto_reconnect", enabled) }
        handler.post {
            if (target !is Target.Tcp) return@post
            if (!tcpAutoReconnect.value && current == null) {
                handler.removeCallbacks(reconnect)
                mutableStatus.value = mutableStatus.value.copy(message = "Getrennt", active = false)
                stopReceiving()
            }
        }
    }

    private fun startSession(target: Target) {
        channelCatalog = null
        historyError = null
        val session = Session(target)
        current = session
        session.start()
    }

    fun disconnect() {
        handler.post {
            handler.removeCallbacks(reconnect)
            val session = current
            if (session != null) {
                session.finish("Getrennt")
            } else if (target != null) {
                mutableStatus.value = ConnectionStatus(tcp = target is Target.Tcp)
                stopReceiving()
            }
        }
    }

    private fun stopReceiving() {
        target = null
        val stopped = onStopped
        onStopped = null
        stopped?.invoke()
    }

    fun refreshContacts() {
        handler.post { current?.refreshContacts() }
    }

    suspend fun readGpsDiagnostics(session: String, queries: Set<GpsQuery>) = withContext(setupDispatcher) {
        current?.readGpsDiagnostics(session, queries)
    }

    suspend fun readHf(session: String, refresh: Boolean) = withContext(setupDispatcher) {
        current?.readHf(session, refresh)
    }

    fun manage(session: String, action: CompanionAction, completed: (Result<String?>) -> Unit) {
        handler.post {
            val connection = current
            if (connection == null) completed(Result.failure(IllegalStateException("Companion ist getrennt.")))
            else connection.manage(session, action, completed)
        }
    }

    fun watchPrivatePath(session: String, key: String, watching: Boolean) {
        handler.post { current?.watchPrivatePath(session, key, watching) }
    }

    fun refreshChannels() {
        handler.post { current?.refreshChannels() }
    }

    fun sendTrace(session: String, path: TracePath) {
        handler.post { current?.sendTrace(session, path) }
    }

    fun startTraceSeries(session: String, route: TraceRoute, name: String?, options: TraceSeriesOptions) {
        handler.post { current?.startTraceSeries(session, route, name, options) }
    }

    fun cancelTraceSeries() {
        handler.post { current?.cancelTraceSeries() }
    }

    fun sendDiscover() {
        handler.post { current?.sendDiscover() }
    }

    fun sendPrivate(session: String, companion: String, key: String, text: String,
                    options: PrivateRetryOptions, completed: (String?) -> Unit) {
        handler.post {
            val connection = current
            if (connection == null) completed("Companion ist getrennt.")
            else connection.sendPrivate(session, companion, key, text, options, completed)
        }
    }

    fun sendRoom(session: String, companion: String, key: String, text: String,
                 options: PrivateRetryOptions, completed: (String?) -> Unit) {
        handler.post {
            val connection = current
            if (connection == null) {
                completed("Companion ist getrennt.")
                return@post
            }
            connection.manage(session, CompanionAction.ReadRoomClock(key)) { result ->
                val clock = result.getOrNull()?.toLongOrNull()
                if (clock == null) completed(result.exceptionOrNull()?.message ?: "Companion-Uhrzeit fehlt.")
                else connection.sendPrivate(session, companion, key, text, options, completed, roomClock = clock)
            }
        }
    }

    fun sendGroup(session: String, companion: String, channel: String, text: String, scope: String,
                  completed: (String?) -> Unit) {
        handler.post {
            val connection = current
            if (connection == null) completed("Companion ist nicht verbunden.")
            else connection.sendGroup(session, companion, channel, text, scope, completed)
        }
    }

    // connectGatt delivers all callbacks on this same handler.
    private inner class Session(private val target: Target) : BluetoothGattCallback() {
        private val discoverSession = UUID.randomUUID().toString()
        private var journalName: String? = null
        private var selfName: ByteArray? = null
        private val displayName: String
            get() = if (isTcp) selfName?.decodeToString()?.takeUnless(String::isBlank) ?: target.name else target.name
        private var selfPosition: CompanionPosition? = null
        private var otherParams: CompanionOtherParams? = null
        private var gps = CompanionGps.UNKNOWN
        private var group: GroupTransaction? = null
        private var roomLogin: RoomLoginExchange? = null
        private var roomAuthenticated: (() -> Unit)? = null
        private var roomLoginTimeout: Runnable? = null
        private var privateTx: PrivateTransmission? = null
        private var privateCommand: PrivateCommand? = null
        private var watchedPrivateKey: String? = null
        private var privatePathPending = false
        private var privatePathQuery: ContactByKeyQuery? = null
        private val refreshPrivatePath = Runnable { guarded { refreshPrivatePathWhenIdle() } }
        private var privateCommandTimeout: Runnable? = null
        private var sendableContacts = emptyList<CompanionContact>()
        private val stalePrivatePrefixes = mutableSetOf<String>()
        private var repeaterAttribution = RepeaterAttribution(emptyList())
        private val repeaterWindow = RepeaterWindow()
        private var repeaterPublishPending = false
        private val publishRepeaters = Runnable { publishRepeaterWindow() }
        private var groupBlocked = false
        private val writer = ReceptionWriter(history, previousWriter, onIdentified = { identified ->
            handler.post {
                if (current === this) {
                    mutableCompanion.value = identified
                    // Identification runs after the previous writer has drained and this
                    // companion has been registered. Never wait on the handler itself.
                    if (identified.id == journalName) {
                        if (failedQueueCommits.remove(identified.id)) {
                            val message = "Vorheriger Nachrichtenabruf konnte nicht gespeichert werden. Erneut verbinden."
                            historyError = message
                            finish(message, error = true)
                        } else {
                            syncQueue.writerReady = true
                            handler.post(resumeMessageSync)
                        }
                    }
                }
            }
        }, onError = { message ->
            handler.post {
                if (current === this) {
                    historyError = message
                    finish(message, error = true)
                } else if (syncQueue.hasPendingCommits) {
                    journalName?.let(failedQueueCommits::add)
                }
            }
        })
        private val isTcp = target is Target.Tcp
        private var tcpTransport: CompanionTcpTransport? = null
        private var transportReady = false
        private var gatt: BluetoothGatt? = null
        private lateinit var rx: BluetoothGattCharacteristic
        private var mtu = 23
        private var pending: PendingReply? = null
        private var contactTransfer: ContactListTransfer? = null
        private var contactCompletion: ((ContactListResult) -> Unit)? = null
        private var management: ManagementTransaction? = null
        private var setupActive = false
        private var setupExchange: SetupExchange? = null
        private var setupIdentityChanging = false
        private var pendingIdentityFrames: MutableList<RxFrame>? = null
        private var cliSequence = 0
        private var repeaterCliSequence = Random.nextInt(RepeaterCli.PREFIX_COUNT)
        private var pendingRepeaterCli: ManagementTransaction? = null
        private var repeaterCliTimeout: Runnable? = null
        private var firmwareVersion: Int? = null
        private var pathHashWidth: Int? = null
        private var autoAddConfig: CompanionAutoAddConfig? = null
        private val canReadContactSettings get() =
            (firmwareVersion ?: 0) >= CompanionManagement.AUTO_ADD_MIN_VERSION
        private val canSetMultiAcks get() = (firmwareVersion ?: 0) >= CompanionManagement.MULTI_ACKS_MIN_VERSION &&
            mtu >= CompanionManagement.OTHER_PARAMS_INFO_SIZE + 3
        private val canSetPathHashWidth get() = (firmwareVersion ?: 0) >= PrivateRoute.MULTIBYTE_MIN_VERSION &&
            mtu >= CompanionManagement.PATH_HASH_INFO_SIZE + 3
        private var channelSlots = 0
        private var nextSlot = 0
        private var scopeQueried = false
        private var clockQuery: CompanionRead? = null
        private var initialMetadataPending = true
        private var channelQuery: ChannelQuery? = null
        private val configuredSlots = mutableListOf<ChannelSlot>()
        private val emptyChannelSlots = sortedSetOf<Int>()
        private var channelReadFailed = false
        private var defaultScope: FloodScope? = null
        private var scopeReadable = false
        private var telemetryQuery: TelemetryQuery? = null
        private val unavailableMetrics = mutableSetOf<TelemetryMetric>()
        private val pollTelemetry = Runnable { pollTelemetryWhenIdle() }
        private var discoverReply: DiscoverCommandReply? = null
        private var traceCommand: TraceCommand? = null
        private var traceTimer: Runnable? = null
        private var traceGuard: Runnable? = null
        private var traceHoldUntil = 0L
        private var traceDeadline = 0L
        private var traceTag = Random.nextInt().toUInt()
        private var cancelledTrace: UInt? = null
        private var traceRadio = TraceRadio()
        private var traceRadioRead = TraceRadio()
        private var traceDisconnect: String? = null
        private var discoverDisabled: String? = null
        private var commandChannelUncertain = false
        private var timeout: Runnable? = null
        private val syncQueue = MessageSyncQueue()
        private val messageSync get() = syncQueue.step
        private var messageSyncWarning: String? = null
        private var initialTelemetryPending = true
        private val resumeMessageSync = Runnable { guarded { startMessageSync() } }
        private var contactsByPrefix = emptyMap<String, List<CompanionContact>>()

        fun start() = guarded {
            waitFor("Verbinde mit ${target.name} …", 20_000)
            when (target) {
                is Target.Ble -> {
                    gatt = target.device.device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE,
                        BluetoothDevice.PHY_LE_1M_MASK, handler)
                    if (gatt == null) finish("GATT-Verbindung konnte nicht gestartet werden.", error = true, retry = true)
                }
                is Target.Tcp -> {
                    tcpTransport = CompanionTcpTransport(
                        target.endpoint,
                        callbacks = { handler.post(it) },
                        onConnected = {
                            guarded {
                                // Use the full firmware frame budget in checks expressed as ATT MTUs.
                                mtu = CompanionTcpFrames.MAX_PAYLOAD + 3
                                startProtocol()
                            }
                        },
                        onWritten = { writeCompleted(null) },
                        onFrame = ::receive,
                        onClosed = { message, retry -> transportClosed(message, error = true, retry = retry) },
                    ).also { it.start() }
                }
            }
        }

        private fun startProtocol() {
            transportReady = true
            send(Command.APP_START)
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = guarded {
            when {
                status != BluetoothGatt.GATT_SUCCESS ->
                    transportClosed("BLE-Verbindung beendet (GATT $status).", error = true, retry = true)
                newState == BluetoothProfile.STATE_DISCONNECTED ->
                    transportClosed("Companion hat die Verbindung getrennt.", error = false, retry = true)
                newState == BluetoothProfile.STATE_CONNECTED -> {
                    waitFor("Handle BLE-MTU aus …", 10_000)
                    if (!gatt.requestMtu(CompanionProtocol.REQUESTED_MTU)) {
                        finish("BLE-MTU-Anfrage konnte nicht gestartet werden.", error = true)
                    }
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = guarded {
            if (status != BluetoothGatt.GATT_SUCCESS || mtu <= 23) {
                finish("Keine für Companion-Frames geeignete BLE-MTU (MTU $mtu, GATT $status).", error = true)
                return@guarded
            }
            this.mtu = mtu
            waitFor("Suche Companion-GATT-Dienst …", 15_000)
            if (!gatt.discoverServices()) finish("GATT-Dienstsuche konnte nicht gestartet werden.", error = true)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = guarded {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish("GATT-Dienstsuche fehlgeschlagen (GATT $status).", error = true)
                return@guarded
            }
            val service = gatt.getService(CompanionProtocol.service)
            val write = service?.getCharacteristic(CompanionProtocol.radioRx)
            val notify = service?.getCharacteristic(CompanionProtocol.radioTx)
            val cccd = notify?.getDescriptor(CompanionProtocol.cccd)
            if (write == null || notify == null || cccd == null ||
                write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 ||
                notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0
            ) {
                finish("Companion-GATT-Dienst oder benötigte Merkmale fehlen.", error = true)
                return@guarded
            }
            rx = write
            waitFor("Aktiviere Notifications · ggf. BLE-PIN bestätigen …", 60_000)
            if (!gatt.setCharacteristicNotification(notify, true) || !gatt.writeNotificationSubscription(cccd)) {
                finish("Companion-Notifications konnten nicht aktiviert werden.", error = true)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
            guarded {
                if (descriptor.uuid != CompanionProtocol.cccd ||
                    descriptor.characteristic.uuid != CompanionProtocol.radioTx) return@guarded
                if (status == BluetoothGatt.GATT_SUCCESS) startProtocol()
                else finish("Notification-Abo fehlgeschlagen (GATT $status).", error = true)
            }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int,
        ) {
            if (characteristic.uuid == CompanionProtocol.radioRx) {
                writeCompleted(status.takeUnless { it == BluetoothGatt.GATT_SUCCESS })
            }
        }

        private fun writeCompleted(status: Int?) = guarded {
            clockQuery?.let { query ->
                if (status != null) {
                    finish("Zeitabgleich unbestätigt. Erneut verbinden.", error = true)
                } else {
                    query.acknowledgeWrite()
                    clockProgress(query)
                }
                return@guarded
            }
            setupExchange?.let { exchange ->
                if (status == null) {
                    exchange.reply.acknowledgeWrite()
                    exchange.reply.result?.let(exchange.result::complete)
                } else {
                    exchange.result.completeExceptionally(IllegalStateException("Companion-Schreibbestätigung fehlt."))
                    finish("Setup-Befehl unbestätigt. Companion erneut verbinden.", error = true)
                }
                return@guarded
            }
            management?.reply?.let { reply ->
                if (status == null) {
                    reply.acknowledgeWrite()
                    managementProgress()
                } else {
                    finishManagement(error = "Schreibbestätigung fehlgeschlagen. Ausführung unbestätigt.", uncertain = true)
                }
                return@guarded
            }
            privateCommand?.let { command ->
                if (status == null) {
                    command.reply.acknowledgeWrite()
                    privateProgress(command)
                } else {
                    finish("Schreibbestätigung für PM fehlgeschlagen.", error = true)
                }
                return@guarded
            }
            privatePathQuery?.let { query ->
                if (status == null) {
                    query.acknowledgeWrite()
                    privatePathProgress(query)
                } else {
                    finishPrivatePathRead(query, null, uncertain = true)
                }
                return@guarded
            }
            group?.let { tx ->
                if (status == null) {
                    tx.reply.acknowledgeWrite()
                    groupProgress(tx)
                } else {
                    finishGroup(tx, "Schreibbestätigung fehlgeschlagen.", uncertain = true)
                }
                return@guarded
            }
            messageSync?.let { step ->
                if (status == null) {
                    step.acknowledgeWrite()
                    messageSyncProgress(step)
                } else {
                    endMessageSync("Schreibbestätigung fehlgeschlagen", uncertain = true)
                }
                return@guarded
            }
            channelQuery?.let { query ->
                if (status == null) {
                    query.acknowledgeWrite()
                    channelProgress(query)
                } else {
                    finishMetadata(uncertain = true)
                }
                return@guarded
            }
            telemetryQuery?.let { query ->
                if (status == null) {
                    query.acknowledgeWrite()
                    telemetryProgress(query)
                } else {
                    failTelemetry(query)
                }
                return@guarded
            }
            traceCommand?.let { command ->
                if (status == null) {
                    command.acknowledgeWrite()
                    traceProgress(command)
                } else {
                    finishTraceCommand("Schreibbestätigung fehlgeschlagen (GATT $status).", uncertain = true)
                }
                return@guarded
            }
            discoverReply?.let { reply ->
                if (status == null) {
                    reply.acknowledgeWrite()
                    discoverProgress(reply)
                } else {
                    failDiscover("Schreibbestätigung fehlgeschlagen (GATT $status).", uncertain = true)
                }
                return@guarded
            }
            val transfer = contactTransfer
            if (transfer != null) {
                if (status == null) {
                    transfer.acknowledgeWrite()
                    contactProgress(transfer)
                } else {
                    stopContactTransfer("Kontaktabfrage fehlgeschlagen (GATT $status). Erneut verbinden.")
                }
                return@guarded
            }
            val transaction = pending ?: return@guarded
            if (status != null) {
                finish("${transaction.command} fehlgeschlagen (GATT $status).", error = true)
            } else if (transaction.acknowledgeWrite()) {
                next(transaction.command)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
        ) = receiveNotification(characteristic, value)

        @Deprecated("Android 8 bis 12")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) characteristic.value?.let { receiveNotification(characteristic, it) }
        }

        private fun receiveNotification(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (current === this && characteristic.uuid == CompanionProtocol.radioTx &&
                characteristic.service?.uuid == CompanionProtocol.service
            ) receive(value)
        }

        private fun receive(value: ByteArray) =
            guarded {
                val elapsedMs = SystemClock.elapsedRealtime()
                val frame = RxFrame(System.currentTimeMillis(), value.copyOf())
                if (setupIdentityChanging) {
                    journalSetupFrame(frame)
                    receiveSetupFrame(frame)
                    return@guarded
                }
                val step = messageSync
                val wasWaiting = syncQueue.waiting
                val owner = syncQueue.receive(frame.bytes)
                // Late entries also need a commit barrier, even if another reply
                // already belongs to the current step.
                if (owner != null || QueuedMessage.isQueueEntry(frame.code)) {
                    val mayBeTruncated = !isTcp && QueuedMessage.mayBeTruncated(frame.bytes.size, mtu)
                    if (QueuedMessage.isCliFrame(frame.bytes)) {
                        // CLI replies can echo credentials. They must never enter the journal.
                        (pendingRepeaterCli ?: management)?.repeaterExchange?.receiveCli(frame.bytes, mayBeTruncated)
                        repeaterCliProgress()
                        syncQueue.entryHandled(owner)
                        if (owner != null) messageSyncProgress(owner)
                        else if (messageSync == null && syncQueue.waiting) handler.post(resumeMessageSync)
                        return@guarded
                    }
                    val accepted = writer.offerQueued(
                        frame, configuredSlots.toList(), contactsByPrefix, decodeText = !mayBeTruncated,
                    ) {
                        handler.post {
                            // Account for drained writes even after disconnect, but only
                            // the current session may advance the command stream.
                            syncQueue.committed(owner)
                            guarded {
                                if (mayBeTruncated) {
                                    val warning = "BLE-MTU $mtu: Mindestens eine Abrufantwort könnte gekürzt sein und steht nur in Rohdaten."
                                    messageSyncWarning = warning
                                    mutableStatus.value = mutableStatus.value.copy(messageSyncError = warning)
                                }
                                if (owner != null && messageSync === owner) messageSyncProgress(owner)
                                else if (messageSync == null && syncQueue.waiting && !syncQueue.hasPendingCommits) {
                                    handler.post(resumeMessageSync)
                                }
                            }
                        }
                    }
                    // Writer callbacks are posted back to this same handler.
                    if (accepted) syncQueue.queued()
                    else finish("Nachricht konnte nicht ins RX-Journal übernommen werden.", error = true)
                    return@guarded
                }
                if (!writer.offer(frame)) {
                    finish("RX-Journal konnte ein Ereignis nicht übernehmen. Empfang beendet.", error = true)
                    return@guarded
                }
                if (!wasWaiting && syncQueue.waiting) handler.post(resumeMessageSync)
                if (journalName != null && frame.code == CompanionProtocol.RF_LOG) {
                    repeaterAttribution.receive(frame.bytes, frame.timeMs, elapsedMs)?.let {
                        repeaterWindow.add(it)
                        if (!repeaterPublishPending) {
                            repeaterPublishPending = true
                            handler.removeCallbacks(publishRepeaters)
                            handler.postDelayed(publishRepeaters, 200)
                        }
                    }
                }
                if (frame.code == TraceResponse.CODE) {
                    receiveTrace(frame.bytes)
                    return@guarded
                }
                searches.receive(discoverSession, frame, elapsedMs)
                PrivateSend.changedContact(frame.bytes)?.let { invalidatePrivateContact(it, frame.code) }
                val updatedPath = PrivateSend.pathUpdatedKey(frame.bytes)
                if (updatedPath != null) queuePrivatePathRefresh(updatedPath)
                receivePrivatePush(frame, updatedPath)
                if (frame.code == 0x85 || frame.code == 0x86) {
                    roomLogin?.receive(frame.bytes)
                    roomLoginProgress()
                }
                if (frame.code in RepeaterAdmin.LOGIN_SUCCESS..RepeaterAdmin.STATUS_RESPONSE ||
                    frame.code == RepeaterNeighbourQuery.RESPONSE
                ) {
                    management?.infoExchange?.takeIf { mtu >= 179 || frame.bytes.size < mtu - 3 }?.let { exchange ->
                        exchange.receive(frame.bytes)
                        exchange.result?.let { finishManagement(output = it) }
                    }
                    management?.repeaterExchange?.receive(frame.bytes, frame.timeMs)
                    repeaterAdminProgress()
                }
                if (frame.code == QueuedMessage.WAITING && frame.bytes.size == 1) {
                    syncQueue.waiting = true
                    handler.post(resumeMessageSync)
                }
                clockQuery?.let { query ->
                    query.receive(frame.bytes)
                    clockProgress(query)
                    return@guarded
                }
                if (setupActive) {
                    receiveSetupFrame(frame)
                    return@guarded
                }
                management?.reply?.let { reply ->
                    if (reply is ContactByKeyQuery && frame.code == CompanionProtocol.CONTACT &&
                        CompanionContact.decode(frame.bytes)?.publicKey != reply.key
                    ) return@guarded
                    reply.receive(frame.bytes)
                    managementProgress()
                    return@guarded
                }
                privateCommand?.let { command ->
                    command.reply.receive(frame.bytes)
                    privateProgress(command)
                    return@guarded
                }
                privatePathQuery?.let { query ->
                    if (frame.code != CompanionProtocol.CONTACT ||
                        CompanionContact.decode(frame.bytes)?.publicKey == query.key
                    ) query.receive(frame.bytes)
                    privatePathProgress(query)
                    return@guarded
                }
                group?.let { tx ->
                    tx.reply.receive(frame.bytes)
                    groupProgress(tx)
                    return@guarded
                }
                if (step != null) {
                    messageSyncProgress(step)
                    return@guarded
                }
                channelQuery?.let { query ->
                    query.receive(frame.bytes)
                    channelProgress(query)
                    return@guarded
                }
                telemetryQuery?.let { query ->
                    query.receive(frame.bytes)
                    telemetryProgress(query)
                    return@guarded
                }
                traceCommand?.let { command ->
                    command.receive(frame.bytes)
                    traceProgress(command)
                    return@guarded
                }
                discoverReply?.let { reply ->
                    reply.receive(frame.bytes)
                    discoverProgress(reply)
                }
                contactTransfer?.let { transfer ->
                    if (transfer.receive(frame.bytes)) contactProgress(transfer)
                }
                val transaction = pending ?: return@guarded
                if (transaction.command == Command.APP_START && frame.code == Command.APP_START.expectedReply &&
                    journalName == null
                ) {
                    val identity = CompanionProtocol.selfIdentity(frame.bytes)
                    if (isTcp && expectedTcpIdentity != null && identity != expectedTcpIdentity) {
                        finish("Am TCP-Endpunkt antwortet ein anderer Companion.", error = true)
                        return@guarded
                    }
                    selfName = GroupSend.selfName(frame.bytes)
                    if (identity == null || !writer.identify(KnownCompanion(identity, displayName))) {
                        finish("Companion hat keine gültige MeshCore-Identität geliefert.", error = true)
                        return@guarded
                    }
                    journalName = identity
                    updateFromSelfInfo(frame.bytes)
                }
                val complete = transaction.receive(frame.bytes)
                if (transaction.malformed) {
                    finish("Unvollständige oder ungültige Geräteinformationen.", error = true)
                    return@guarded
                }
                if (transaction.command == Command.DEVICE_QUERY && frame.code == Command.DEVICE_QUERY.expectedReply) {
                    val version = frame.bytes.getOrNull(1)?.toInt()?.and(0xff) ?: 0
                    firmwareVersion = version
                    traceRadio = TraceRadio.fromDeviceInfo(frame.bytes)
                    pathHashWidth = CompanionManagement.pathHashWidth(frame.bytes)
                    if (version >= 3 && mtu >= ChannelQuery.CHANNEL_MTU) {
                        channelSlots = frame.bytes.getOrNull(3)?.toInt()?.and(0xff) ?: 0
                    }
                }
                if (frame.code == CompanionProtocol.ERROR) {
                    val code = frame.bytes.getOrNull(1)?.toInt()?.and(0xff)
                    finish("Companion meldet Fehler bei ${transaction.command} (Code ${code ?: "unbekannt"}).", error = true)
                } else if (complete) {
                    next(transaction.command)
                }
            }

        private fun next(command: Command) {
            when (command) {
                Command.APP_START -> send(Command.DEVICE_QUERY)
                Command.DEVICE_QUERY -> {
                    if (isTcp) expectedTcpIdentity = journalName
                    connectedOnce = true
                    retryDelaySeconds = 2
                    pending = null
                    clearTimeout()
                    val transport = when {
                        isTcp -> "TCP · ${target.name}"
                        mtu < CompanionProtocol.FULL_FRAME_MTU -> "MTU $mtu · lange Frames ggf. unvollständig"
                        else -> "MTU $mtu"
                    }
                    val canLoad = mtu >= CompanionProtocol.CONTACT_FRAME_MTU
                    mutableStatus.value = ConnectionStatus(
                        "Verbunden mit $displayName · $transport", active = true, tcp = isTcp,
                        contacts = ContactStatus(
                            journalName = journalName,
                            canRefresh = canLoad,
                            error = if (canLoad) null else "Kontaktliste benötigt BLE-MTU ≥ 151 (aktuell $mtu).",
                        ),
                        discoverUnavailable = discoverUnavailable(),
                        traceSender = traceSender(),
                        firmwareLabel = traceRadio.firmware,
                        companionName = selfName?.decodeToString(),
                    )
                    if (VirtualContact.supported(traceRadio.firmware)) {
                        startClockQuery(CompanionRead(RoomServer.readTime, RoomServer.TIME_REPLY) { it.size == 5 })
                    } else startCatalogs()
                }
            }
        }

        private fun startClockQuery(query: CompanionRead) {
            clockQuery = query
            if (!write(query.command)) {
                finish("Zeitabgleich konnte nicht gestartet werden.", error = true)
                return
            }
            timeout = Runnable { finish("Zeitabgleich ohne Antwort. Erneut verbinden.", error = true) }
                .also { handler.postDelayed(it, 5_000) }
        }

        private fun clockProgress(query: CompanionRead) {
            val reply = query.result ?: return
            clearTimeout()
            clockQuery = null
            if (query.command.contentEquals(RoomServer.readTime)) {
                val correction = VirtualContact.correction(reply, System.currentTimeMillis() / 1000)
                if (correction != null) {
                    startClockQuery(CompanionRead(correction, CompanionProtocol.OK) { it.size == 1 })
                    return
                }
            }
            // An explicit rejection leaves the serial channel usable.
            startCatalogs()
        }

        private fun startCatalogs() {
            refreshContacts()
            startInitialMetadata()
        }

        fun refreshContacts() = guarded {
            val contacts = mutableStatus.value.contacts
            if (!transportReady) return@guarded
            if (clockQuery != null || !contacts.canRefresh || channelQuery != null || telemetryQuery != null || messageSync != null ||
                searches.history.value.busy || traceCommand != null || group != null || privateCommand != null ||
                management != null || setupActive || privatePathQuery != null || commandChannelUncertain) {
                return@guarded
            }
            startContactTransfer()
        }

        private fun startContactTransfer(
            onContact: ((ByteArray) -> Unit)? = null,
            completed: ((ContactListResult) -> Unit)? = null,
        ) {
            val contacts = mutableStatus.value.contacts
            val transfer = ContactListTransfer(onContact)
            contactTransfer = transfer
            contactCompletion = completed
            publishCommandState(contacts.copy(canRefresh = false, loading = true, error = null))
            if (write(byteArrayOf(CompanionProtocol.GET_CONTACTS.toByte()))) {
                contactProgress(transfer)
            } else {
                contactTransfer = null
                val error = "Kontaktabfrage konnte nicht gestartet werden."
                publishCommandState(contacts.copy(error = error))
                completeContactTransfer(ContactListResult.Failed(error))
            }
        }

        private fun contactProgress(transfer: ContactListTransfer) {
            clearTimeout()
            val result = transfer.result
            if (result != null) {
                contactTransfer = null
                if (setupActive) {
                    val contacts = mutableStatus.value.contacts
                    publishCommandState(contacts.copy(canRefresh = !commandChannelUncertain, loading = false))
                    completeContactTransfer(result)
                    return
                }
                val previous = mutableStatus.value.contacts
                val contacts = previous.completed(result)
                if (contacts.book != previous.book) {
                    if (!writer.contacts(contacts.book?.list?.contacts.orEmpty())) {
                        finish("Kontakte konnten nicht in der Historie gespeichert werden.", error = true)
                        return
                    }
                    val virtualKey = VirtualContact.key(traceRadio.firmware, selfName, contacts.book?.list?.contacts.orEmpty())
                    virtualContacts.edit().putString(checkNotNull(journalName), virtualKey).apply()
                    contactsByPrefix = contacts.book?.list?.contacts.orEmpty().groupBy { it.publicKey.take(12) }
                    stalePrivatePrefixes.clear()
                    updateSendableContacts()
                    repeaterAttribution = RepeaterAttribution(contacts.book?.list?.contacts.orEmpty())
                    journalName?.let { searches.updateResolver(discoverSession, contacts.resolverFor(it)) }
                }
                publishCommandState(contacts)
                completeContactTransfer(result)
                startInitialMetadata()
                handler.post(resumeMessageSync)
            } else {
                // There is no request ID: after an idle timeout a late list could overlap a retry.
                timeout = Runnable {
                    stopContactTransfer("Zeitüberschreitung bei der Kontaktabfrage. Erneut verbinden.")
                }.also { handler.postDelayed(it, 10_000) }
            }
        }

        private fun completeContactTransfer(result: ContactListResult) {
            val completed = contactCompletion
            contactCompletion = null
            completed?.invoke(result)
        }

        private fun stopContactTransfer(message: String) {
            clearTimeout()
            contactTransfer = null
            commandChannelUncertain = true
            if (initialMetadataPending) {
                mutableStatus.value = mutableStatus.value.copy(
                    channelError = "Kanalabfrage nicht möglich. Companion erneut verbinden.",
                    messageSyncError = "Nachrichtenabgleich nicht gestartet. Companion erneut verbinden.",
                )
            }
            publishCommandState(mutableStatus.value.contacts.copy(canRefresh = false, loading = false, error = message))
            completeContactTransfer(ContactListResult.Failed(message))
        }

        private fun publishRepeaterWindow() {
            repeaterPublishPending = false
            val id = journalName ?: return
            val now = SystemClock.elapsedRealtime()
            mutableLiveRepeaters.value = LiveRepeaterSnapshot(id, repeaterWindow.snapshot(now))
            repeaterWindow.nextExpiry()?.let { expiry ->
                handler.postDelayed(publishRepeaters, maxOf(expiry - now, 200))
            }
        }

        private fun scopeRecoveryMessage() = if ((firmwareVersion ?: 0) < GroupSend.SCOPE_MIN_VERSION) {
            "Flood-Scope unbestätigt. Zurücksetzen erfordert Companion-Protokoll ab Version 8."
        } else {
            "Zurücksetzen des Flood-Scopes unbestätigt. Erneut verbinden, um es zu wiederholen."
        }

        private fun startInitialMetadata() {
            if (!transportReady) return
            if (!initialMetadataPending || contactTransfer != null || commandChannelUncertain) return
            initialMetadataPending = false
            val dirty = try {
                history.groupScopeDirty(checkNotNull(journalName))
            } catch (_: SQLiteException) {
                finish("Flood-Scope-Status konnte nicht gelesen werden.", error = true)
                return
            }
            nextMetadataQuery(dirty)
        }

        fun refreshChannels() = guarded {
            if (!transportReady) return@guarded
            if (channelSlots == 0 || commandChannelUncertain || commandBusy() || privateTx != null) return@guarded
            configuredSlots.clear()
            emptyChannelSlots.clear()
            nextSlot = 0
            channelReadFailed = false
            nextMetadataQuery()
        }

        private fun nextMetadataQuery(dirty: Boolean = false) {
            val query = ChannelQuery.next(nextSlot, channelSlots, scopeQueried, mtu, firmwareVersion ?: 0, dirty)
            if (query == null) {
                finishMetadata()
                return
            }
            if (!query.resetsScope) {
                if (nextSlot < channelSlots) nextSlot++ else scopeQueried = true
            }
            channelQuery = query
            publishCommandState()
            if (!write(query.command)) {
                channelReadFailed = true
                finishMetadata()
                return
            }
            timeout = Runnable { finishMetadata(uncertain = true) }
                .also { handler.postDelayed(it, 5_000) }
        }

        private fun channelProgress(query: ChannelQuery) {
            val frame = query.result ?: return
            clearTimeout()
            if (query.resetsScope) {
                if (query.resetConfirmed) {
                    try {
                        history.setGroupScopeDirty(checkNotNull(journalName), false)
                    } catch (_: SQLiteException) {
                        finish("Flood-Scope-Status konnte nicht gespeichert werden.", error = true)
                        return
                    }
                } else if (frame.firstOrNull() == CompanionProtocol.OK.toByte()) {
                    finishMetadata(uncertain = true)
                    return
                }
                nextMetadataQuery()
                return
            }
            ChannelQuery.configuredSlot(frame)?.let(configuredSlots::add)
            if (ChannelQuery.emptySlot(frame)) emptyChannelSlots.add(frame[1].toInt() and 0xff)
            if (frame.firstOrNull() == ChannelQuery.DEFAULT_FLOOD_SCOPE.toByte()) {
                defaultScope = ChannelQuery.defaultScope(frame)
                scopeReadable = frame.size == 1 || defaultScope != null
            }
            if (query.slotReadFailed(frame)) channelReadFailed = true
            nextMetadataQuery()
        }

        private fun finishMetadata(uncertain: Boolean = false) {
            clearTimeout()
            channelQuery = null
            val failed = channelReadFailed || uncertain
            val previous = channelCatalog
            val id = journalName ?: return
            groupBlocked = failed
            val slots = configuredSlots.toList()
            val changed = previous == null || (!failed && !previous.complete) ||
                slots.map { it.signature() } != previous.slots.map { it.signature() }
            if (previous == null || (!failed && changed)) {
                channelCatalog = ChannelCatalog(id, slots, defaultScope, !failed)
            }
            if (changed && (slots.isNotEmpty() || (!failed && channelSlots > 0))) {
                if (!writer.configure(slots, complete = !failed)) {
                    finish("Kanal-Konfiguration konnte nicht gespeichert werden.", error = true)
                    return
                }
            }
            mutableStatus.value = mutableStatus.value.copy(channelError = when {
                uncertain -> "Kanalabfrage unterbrochen. Companion erneut verbinden."
                failed -> "Kanalliste konnte nicht vollständig gelesen werden."
                channelSlots == 0 -> "Dieser Companion stellt keine Kanal-Slots bereit."
                else -> null
            })
            if (uncertain) {
                commandChannelUncertain = true
                if (syncQueue.waiting) mutableStatus.value = mutableStatus.value.copy(
                    messageSyncError = "Nachrichtenabgleich ausstehend. Companion erneut verbinden.",
                )
            }
            val contacts = mutableStatus.value.contacts
            publishCommandState(if (uncertain) contacts.copy(
                canRefresh = false, error = "Companion-Befehlsstatus unklar. Erneut verbinden.",
            ) else contacts)
            if (!uncertain && initialTelemetryPending) handler.post(pollTelemetry)
            else startMessageSync()
        }

        private fun startMessageSync() {
            if (!transportReady) return
            if (initialTelemetryPending || !syncQueue.waiting || messageSync != null || !mutableStatus.value.active || initialMetadataPending ||
                channelQuery != null || contactTransfer != null || telemetryQuery != null ||
                searches.history.value.busy || traceCommand != null || group != null || privateCommand != null ||
                management != null || setupActive || privatePathQuery != null || commandChannelUncertain
            ) return
            if (!isTcp && mtu < QueuedMessage.MIN_BLE_SYNC_MTU) {
                syncQueue.waiting = false
                mutableStatus.value = mutableStatus.value.copy(
                    messageSyncError = "Nachrichtenabruf pausiert: BLE-MTU $mtu, benötigt mindestens ${QueuedMessage.MIN_BLE_SYNC_MTU}. " +
                        "Bei WLAN-fähiger Firmware über TCP verbinden.",
                )
                return
            }
            nextMessage()
        }

        private fun nextMessage() {
            val step = syncQueue.begin() ?: return
            if (!mutableStatus.value.syncingMessages) {
                mutableStatus.value = mutableStatus.value.copy(syncingMessages = true, messageSyncError = messageSyncWarning)
                publishCommandState()
            }
            if (!write(step.command)) {
                endMessageSync("Schreibvorgang konnte nicht gestartet werden")
                return
            }
            timeout = Runnable {
                val reason = step.timeoutReason() ?: return@Runnable
                // Queue replies use distinct codes. After a confirmed transport write, a missing
                // reply must not disable telemetry. Do not immediately repeat a dequeue.
                endMessageSync(reason, uncertain = !step.writeComplete)
            }.also { handler.postDelayed(it, 10_000) }
        }

        private fun messageSyncProgress(step: MessageSyncStep) {
            if (timeout == null) return
            when (step.result) {
                MessageSyncStep.Result.NEXT -> {
                    clearTimeout()
                    // Some BLE UART implementations drain multiple writes as one frame.
                    // Give the peripheral a connection interval before sending another command.
                    handler.postDelayed({
                        guarded {
                            if (messageSync === step) {
                                syncQueue.end(more = true)
                                nextMessage()
                            }
                        }
                    }, 100)
                }
                MessageSyncStep.Result.EMPTY -> {
                    val repeat = syncQueue.waiting
                    endMessageSync()
                    if (repeat) {
                        syncQueue.waiting = true
                        startMessageSync()
                    }
                }
                MessageSyncStep.Result.REJECTED -> endMessageSync("Companion hat den Abruf abgelehnt")
                MessageSyncStep.Result.MALFORMED -> endMessageSync("Ungültige Companion-Antwort", uncertain = true)
                null -> Unit
            }
        }

        private fun endMessageSync(reason: String? = null, uncertain: Boolean = false) {
            clearTimeout()
            syncQueue.end()
            if (uncertain) commandChannelUncertain = true
            val state = mutableStatus.value
            mutableStatus.value = state.copy(
                syncingMessages = false,
                messageSyncError = reason?.let { "Nachrichtenabgleich unterbrochen. $it. Companion erneut verbinden." }
                    ?: messageSyncWarning,
            )
            publishCommandState(if (uncertain) state.contacts.copy(canRefresh = false) else state.contacts)
            if (reason != null && pendingRepeaterCli != null) {
                finishRepeaterCli(Result.failure(IllegalStateException(
                    "CLI-Antwort konnte nicht abgerufen werden. Der Befehl kann ausgeführt worden sein.",
                )))
            }
        }

        private fun pollTelemetryWhenIdle(): Unit = guarded {
            if (!transportReady) return@guarded
            if (commandChannelUncertain) return@guarded
            if (clockQuery != null || contactTransfer != null || channelQuery != null || messageSync != null || telemetryQuery != null ||
                searches.history.value.busy || traceCommand != null || group != null || privateCommand != null ||
                management != null || setupActive || privatePathQuery != null
            ) {
                handler.postDelayed(pollTelemetry, 1_000)
                return@guarded
            }
            nextTelemetryQuery()
        }

        private fun nextTelemetryQuery(after: TelemetryMetric? = null) {
            val metrics = TelemetryMetric.entries.filter {
                it !in unavailableMetrics && it.supported(firmwareVersion ?: 0, traceRadio.firmware)
            }
            val metric = metrics.firstOrNull { after == null || it.ordinal > after.ordinal }
            if (metric == null) {
                telemetryQuery = null
                initialTelemetryPending = false
                publishCommandState()
                if (metrics.isNotEmpty()) handler.postDelayed(pollTelemetry, 30_000)
                handler.postDelayed(resumeMessageSync, 100)
                return
            }

            val query = TelemetryQuery(metric, journalName)
            telemetryQuery = query
            publishCommandState()
            if (write(query.command)) {
                timeout = Runnable { failTelemetry(query) }.also { handler.postDelayed(it, 5_000) }
            } else {
                // The write never started. Retry at the next regular poll.
                publishTelemetry(query, null)
                nextTelemetryQuery(query.metric)
            }
        }

        private fun telemetryProgress(query: TelemetryQuery) {
            val frame = query.result ?: return
            clearTimeout()
            val code = frame[0].toInt() and 0xff
            if (code == CompanionProtocol.DISABLED ||
                (code == CompanionProtocol.ERROR && frame.getOrNull(1) == 1.toByte())
            ) {
                unavailableMetrics += query.metric
            }
            publishTelemetry(query, frame)
            nextTelemetryQuery(query.metric)
        }

        private fun publishTelemetry(query: TelemetryQuery, frame: ByteArray?) {
            val value = frame?.let(query::value)
            val state = mutableStatus.value
            mutableStatus.value = when (query.metric) {
                TelemetryMetric.TEMPERATURES -> state.copy(temperaturesDeciC = query.temperaturesDeciC())
                TelemetryMetric.BATTERY -> state.copy(batteryMv = value?.toInt())
                TelemetryMetric.NOISE_FLOOR -> state.copy(noiseFloorDbm = value?.toInt())
                TelemetryMetric.UPTIME -> state.copy(uptimeSeconds = value)
            }
        }

        private fun failTelemetry(query: TelemetryQuery) {
            if (isTcp) {
                finish("TCP-Companion antwortet nicht.", error = true, retry = true)
                return
            }
            clearTimeout()
            telemetryQuery = null
            commandChannelUncertain = true
            publishTelemetry(query, null)
            publishCommandState(mutableStatus.value.contacts.copy(
                canRefresh = false, error = "Companion-Befehlsstatus unklar. Erneut verbinden.",
            ))
        }

        private fun publishCommandState(contacts: ContactStatus = mutableStatus.value.contacts) {
            val state = mutableStatus.value
            val catalog = channelCatalog
            val id = journalName
            val managementStatus = if (contacts.journalName != null) {
                ManagementStatus(
                    discoverSession,
                    if (scopeReadable) defaultScope?.name.orEmpty() else null,
                    CompanionManagement.cliTextLimit(mtu).takeIf { (firmwareVersion ?: 0) >= CompanionManagement.CLI_MIN_VERSION },
                    RepeaterCli.textLimit(mtu).takeIf { supportsRepeaterCli() },
                    commandBusy() || privateTx != null,
                    !commandChannelUncertain,
                    selfPosition,
                    otherParams?.advertLocationEnabled,
                    (firmwareVersion ?: 0) >= CompanionManagement.LOCATION_PARAMS_MIN_VERSION,
                    gps,
                    otherParams?.multiAcks.takeIf { canSetMultiAcks },
                    canSetMultiAcks,
                    pathHashWidth,
                    canSetPathHashWidth,
                    canReadContactSettings,
                    otherParams?.autoAddAll,
                    autoAddConfig,
                    hf.samples,
                )
            } else null
            mutableStatus.value = state.copy(
                contacts = contacts,
                management = managementStatus,
                channelManagement = if (id != null && catalog?.complete == true && state.active &&
                    channelSlots > 0 && !groupBlocked && !commandChannelUncertain
                ) {
                    ChannelManagementStatus(
                        discoverSession, id, catalog.slots.sortedBy { it.index }.map { it.reference() },
                        emptyChannelSlots.isNotEmpty(), commandBusy() || privateTx != null,
                    )
                } else null,
                discoverUnavailable = discoverUnavailable(),
                traceSender = traceSender(),
            )
            mutablePrivateSender.value = if (id != null && mutableStatus.value.active &&
                !commandChannelUncertain && sendableContacts.isNotEmpty()
            ) {
                PrivateSender(
                    discoverSession, id, sendableContacts,
                    contacts.book?.list?.contacts.orEmpty().filter { it.type == CompanionContact.TYPE_REPEATER },
                    firmwareVersion ?: 0, pathHashWidth ?: 1, PrivateSend.textLimit(mtu), privateTx != null || commandBusy(),
                )
            } else null
            mutableGroupSender.value = if (id != null && catalog?.complete == true && !groupBlocked &&
                !commandChannelUncertain && mutableStatus.value.active
            ) {
                GroupSender(discoverSession, id, catalog.slots.mapTo(mutableSetOf()) { it.channel.identity },
                    GroupSend.scopeOptions(firmwareVersion ?: 0), GroupSend.textLimit(mtu),
                    commandBusy())
            } else null
        }

        private fun invalidatePrivateContact(key: String, code: Int?) {
            val prefix = key.take(12)
            val currentContact = PrivateSend.contact(key, contactsByPrefix)
            val stale = if (code == PrivateSend.CONTACT_DELETED) currentContact != null
                else currentContact == null && prefix in contactsByPrefix
            if (stale && stalePrivatePrefixes.add(prefix)) {
                updateSendableContacts()
                publishCommandState()
            }
        }

        private fun updateSendableContacts() {
            sendableContacts = contactsByPrefix.entries.mapNotNull { (prefix, matches) ->
                matches.singleOrNull()?.takeUnless { prefix in stalePrivatePrefixes }
            }
            val rooms = sendableContacts.filter { it.type == CompanionContact.TYPE_ROOM_SERVER }
            roomLogin?.let { login ->
                if (rooms.none { it.publicKey == login.key } || !uniqueLoginPrefix(login.key)) {
                    login.invalidateContact()
                    mutableRoomMemberships.value = mutableRoomMemberships.value - login.key
                }
            }
            mutableRoomMemberships.value = mutableRoomMemberships.value.filterKeys { key ->
                rooms.any { it.publicKey == key }
            }
            mutableRepeaterAdmin.value = mutableRepeaterAdmin.value.filterKeys(::validRepeater)
        }

        private fun validRepeater(key: String): Boolean =
            key.take(8) != "00000000" && privateContact(key)?.type == CompanionContact.TYPE_REPEATER &&
                uniqueLoginPrefix(key)

        private fun uniqueLoginPrefix(key: String): Boolean =
            contactsByPrefix.values.asSequence().flatten().count { it.publicKey.startsWith(key.take(8)) } == 1

        private fun validRoom(key: String): Boolean =
            privateContact(key)?.type == CompanionContact.TYPE_ROOM_SERVER

        private fun roomAccess(key: String): RoomAccess? = mutableRoomMemberships.value[key]?.access

        private fun roomMembership(key: String, membership: RoomMembership) {
            mutableRoomMemberships.value = mutableRoomMemberships.value + (key to membership)
        }

        private fun finishRoomLogin(membership: RoomMembership = RoomMembership()) {
            val exchange = roomLogin ?: return
            roomLogin = null
            val authenticated = roomAuthenticated
            roomAuthenticated = null
            roomLoginTimeout?.let(handler::removeCallbacks)
            roomLoginTimeout = null
            if (!exchange.contactInvalidated) {
                roomMembership(exchange.key, membership)
                if (membership.access != null) authenticated?.invoke()
            }
        }

        private fun roomLoginProgress() {
            val reply = roomLogin?.result ?: return
            finishRoomLogin(RoomMembership(access = reply.access,
                error = "Anmeldung vom Roomserver abgelehnt.".takeIf { reply.access == null }))
        }

        private fun privateContact(key: String): CompanionContact? =
            PrivateSend.contact(key, contactsByPrefix)?.takeUnless { key.take(12) in stalePrivatePrefixes }

        private fun commandBusy(): Boolean = pending != null || initialMetadataPending || initialTelemetryPending ||
            group != null || privateCommand != null || contactTransfer != null || channelQuery != null ||
            telemetryQuery != null || messageSync != null || searches.history.value.busy || management != null || setupActive ||
            privatePathQuery != null || traceCommand != null || pendingRepeaterCli != null

        private fun supportsRepeaterCli(): Boolean = isTcp || mtu >= QueuedMessage.MIN_BLE_SYNC_MTU

        fun watchPrivatePath(session: String, key: String, watching: Boolean) {
            if (session != discoverSession || (!watching && key != watchedPrivateKey)) return
            watchedPrivateKey = key.takeIf { watching }
            privatePathPending = false
            mutablePrivatePath.value = null
            handler.removeCallbacks(refreshPrivatePath)
            if (watching) queuePrivatePathRefresh(key)
        }

        private fun queuePrivatePathRefresh(key: String) {
            if (key != watchedPrivateKey) return
            privatePathPending = true
            handler.removeCallbacks(refreshPrivatePath)
            handler.postDelayed(refreshPrivatePath, 100)
        }

        private fun refreshPrivatePathWhenIdle() {
            val key = watchedPrivateKey ?: return
            if (!transportReady) return
            if (!privatePathPending) return
            if (commandChannelUncertain || privateContact(key) == null) {
                privatePathPending = false
                mutablePrivatePath.value = PrivatePathSnapshot(discoverSession, key, null)
                return
            }
            if (commandBusy()) {
                handler.postDelayed(refreshPrivatePath, 250)
                return
            }
            privatePathPending = false
            val query = ContactByKeyQuery(key)
            privatePathQuery = query
            publishCommandState()
            if (write(query.command)) {
                timeout = Runnable { finishPrivatePathRead(query, null, uncertain = true) }
                    .also { handler.postDelayed(it, 5_000) }
            } else {
                finishPrivatePathRead(query, null)
            }
        }

        private fun privatePathProgress(query: ContactByKeyQuery) {
            val frame = query.result ?: return
            val contact = frame.takeIf { it.firstOrNull() == CompanionProtocol.CONTACT.toByte() }
                ?.let(CompanionContact::decode)
            finishPrivatePathRead(query, contact)
        }

        private fun finishPrivatePathRead(query: ContactByKeyQuery, contact: CompanionContact?, uncertain: Boolean = false) {
            clearTimeout()
            privatePathQuery = null
            if (uncertain) commandChannelUncertain = true
            if (query.key == watchedPrivateKey && (!privatePathPending || uncertain)) {
                mutablePrivatePath.value = PrivatePathSnapshot(discoverSession, query.key, contact)
            }
            publishCommandState()
            handler.post(resumeMessageSync)
        }

        suspend fun <T> withSetup(
            session: String,
            restore: Boolean,
            operation: suspend (CompanionSetupTransfer, String) -> T,
        ): T {
            check(transportReady && mutableStatus.value.management?.session == session) {
                "Companion ist nicht mehr verbunden."
            }
            check(!commandChannelUncertain) { "Companion erneut verbinden." }
            check(!commandBusy() && privateTx == null) { "Bitte den laufenden Companion-Vorgang abwarten." }
            check(mtu >= CompanionProtocol.CONTACT_FRAME_MTU) { "Companion-Setup benötigt eine BLE-MTU von mindestens 151." }
            check(!history.groupScopeDirty(checkNotNull(journalName))) {
                scopeRecoveryMessage()
            }
            setupActive = true
            publishCommandState()
            var success = false
            try {
                val transfer = CompanionSetupTransfer(::exchangeSetup, ::readSetupContacts)
                val result = operation(transfer, checkNotNull(journalName))
                success = true
                return result
            } finally {
                val interrupted = setupExchange != null || contactTransfer != null || commandChannelUncertain
                if (restore || interrupted) {
                    finish(
                        if (success) "Setup wiederhergestellt. Companion erneut verbinden."
                        else "Setup-Vorgang beendet. Companion erneut verbinden.",
                        error = !success,
                    )
                }
                setupActive = false
                if (current === this) {
                    publishCommandState()
                    handler.post(resumeMessageSync)
                }
            }
        }

        private suspend fun exchangeSetup(reply: CompanionRead): ByteArray {
            check(current === this) { "Verbindung beim Setup getrennt." }
            check(reply.command.size <= mtu - 3) { "Setup-Befehl überschreitet das Transportlimit." }
            val exchange = SetupExchange(reply)
            setupExchange = exchange
            try {
                check(write(reply.command)) { "Setup-Befehl konnte nicht gesendet werden." }
                return withTimeout(5_000) { exchange.result.await() }
            } catch (_: TimeoutCancellationException) {
                commandChannelUncertain = true
                error("Keine passende Companion-Antwort. Ausführung unbestätigt.")
            } catch (error: kotlinx.coroutines.CancellationException) {
                commandChannelUncertain = true
                throw error
            } finally {
                setupExchange = null
            }
        }

        private suspend fun readSetupContacts(): List<ByteArray> {
            check(current === this) { "Verbindung bei der Kontaktabfrage getrennt." }
            val frames = mutableListOf<ByteArray>()
            val result = CompletableDeferred<ContactListResult>()
            startContactTransfer(onContact = { frames.add(it) }) { result.complete(it) }
            when (val contacts = result.await()) {
                is ContactListResult.Failed -> error(contacts.message)
                is ContactListResult.Complete -> return frames
            }
        }

        private fun receiveSetupFrame(frame: RxFrame) {
            val exchange = setupExchange
            if (exchange != null) {
                if (exchange.reply.command[0] == CompanionSetupTransfer.IMPORT_PRIVATE_KEY &&
                    frame.code == CompanionProtocol.OK && frame.bytes.size == 1 && !setupIdentityChanging
                ) {
                    setupIdentityChanging = true
                    pendingIdentityFrames = mutableListOf()
                }
                exchange.reply.receive(frame.bytes)
                exchange.reply.result?.let(exchange.result::complete)
            } else contactTransfer?.let { transfer ->
                if (transfer.receive(frame.bytes)) contactProgress(transfer)
            }
        }

        private fun journalSetupFrame(frame: RxFrame) {
            val buffered = pendingIdentityFrames
            if (buffered == null) {
                if (!writer.offer(frame)) finish("RX-Journal konnte ein Ereignis nicht übernehmen.", error = true)
                return
            }
            if (frame.isJournalable()) buffered.add(frame)
            if (buffered.size > 8192) {
                finish("Zu viele RX-Ereignisse beim Wechsel der Companion-Identität.", error = true)
                return
            }
            if (setupExchange?.reply?.command?.firstOrNull()?.toInt() != Command.APP_START.code) return
            val identity = CompanionProtocol.selfIdentity(frame.bytes) ?: return
            val name = GroupSend.selfName(frame.bytes)?.decodeToString()?.takeUnless(String::isBlank)
            if (!writer.identify(KnownCompanion(identity, name ?: target.name)) || !buffered.all(writer::offer)) {
                finish("RX-Journal konnte den Identitätswechsel nicht übernehmen.", error = true)
            }
            pendingIdentityFrames = null
        }

        private val hf = HfSession(discoverSession)

        suspend fun readGpsDiagnostics(session: String, queries: Set<GpsQuery>): GpsSnapshot? {
            if (session != discoverSession) return null
            val replies = linkedMapOf<GpsQuery, String>()
            var skyDeadline = Long.MAX_VALUE
            suspend fun send(command: String): String? {
                val limit = mutableStatus.value.management?.cliTextLimit ?: return null
                if (command.length > limit) return null
                while (true) {
                    if (current !== this || commandChannelUncertain || !transportReady) return null
                    if (SystemClock.elapsedRealtime() >= skyDeadline) return null
                    if (!commandBusy() && privateTx == null && !syncQueue.waiting && !syncQueue.hasPendingCommits) break
                    delay(250)
                }
                // A cancelled tab may stop waiting, but the serial command still has to finish.
                val done = CompletableDeferred<String?>()
                if (command == GpsQuery.SKY.command) skyDeadline = SystemClock.elapsedRealtime() + 30_000L
                manage(session, CompanionAction.RunCli(command)) { done.complete(it.getOrNull()) }
                val reply = done.await()
                delay(100)
                return reply
            }
            // Capture last so the 30-second snapshot window is reserved for its own pages.
            for (query in queries - GpsQuery.SKY) send(query.command)?.let { replies[query] = it }
            if (GpsQuery.SKY in queries) send(GpsQuery.SKY.command)?.let { replies[GpsQuery.SKY] = it }
            val sky = replies[GpsQuery.SKY]?.let(GpsSky::header)
            val rows = sky?.let { GpsSky.read(it, ::send) }
            if (current !== this || commandChannelUncertain || !transportReady) return null
            return GpsSnapshot(replies, rows?.takeIf { SystemClock.elapsedRealtime() < skyDeadline })
        }

        suspend fun readHf(session: String, refresh: Boolean) {
            if (session != hf.id) return
            for (query in hf.queries(refresh)) {
                // Yield between commands so pending queue commits and message retrieval take priority.
                while (current === this && !commandChannelUncertain && transportReady) {
                    val limit = mutableStatus.value.management?.cliTextLimit ?: return
                    if (query.command.length > limit || query !in hf.queries(refresh)) break
                    if (commandBusy() || privateTx != null || syncQueue.waiting || syncQueue.hasPendingCommits) {
                        delay(250)
                        continue
                    }
                    val ticket = hf.begin(query) ?: return
                    val done = CompletableDeferred<Unit>()
                    manage(session, CompanionAction.RunCli(query.command)) { result ->
                        // Closing the panel cancels the waiter, never the active serial transaction.
                        if (current === this) {
                            hf.complete(ticket, result.getOrNull(), System.currentTimeMillis())
                            publishCommandState()
                        }
                        done.complete(Unit)
                    }
                    done.await()
                    delay(100)
                    break
                }
            }
        }

        fun manage(session: String, action: CompanionAction, completed: (Result<String?>) -> Unit) = guarded {
            val state = mutableStatus.value
            val unavailable = when {
                !transportReady || state.management?.session != session -> "Companion ist nicht mehr verbunden."
                commandChannelUncertain -> "Companion erneut verbinden."
                commandBusy() || privateTx != null -> "Bitte den laufenden Companion-Vorgang abwarten."
                action is CompanionAction.LoginRoom && (!validRoom(action.key) || !uniqueLoginPrefix(action.key)) ->
                    "Roomserver ist im Kontaktbuch nicht eindeutig."
                action is CompanionAction.LoginRoom && roomLogin != null -> "Eine Roomserver-Anmeldung läuft bereits."
                action is CompanionAction.LoginRoom && action.command.size > mtu - 3 -> "BLE-MTU für die Anmeldung zu klein."
                action is CompanionAction.LoginRoom && history.groupScopeDirty(checkNotNull(journalName)) ->
                    scopeRecoveryMessage()
                action is CompanionAction.ReadContactInfo && (journalName == null || state.contacts.journalName != journalName ||
                    state.contacts.book?.list?.contacts?.none {
                        it.publicKey == action.key && it.type == CompanionContact.TYPE_REPEATER
                    } != false) -> "Repeater nicht im Kontaktbuch dieses Companions."
                action is CompanionAction.ReadDiscoverInfo && !searches.hasTarget(journalName, action) ->
                    "Dieser Suchlauf gehört nicht zum verbundenen Companion."
                action is CompanionAction.ReadAnonInfo && (firmwareVersion ?: 0) < 13 ->
                    "ANON REQ für Repeater benötigt Companion-Protokoll 13."
                action is CompanionAction.ReadAnonInfo && mtu < CompanionProtocol.CONTACT_FRAME_MTU ->
                    "Für die Kontaktprüfung ist BLE-MTU 151 oder TCP erforderlich."
                action is CompanionAction.ReadAnonInfo && roomLogin != null -> "Eine Roomserver-Anmeldung läuft bereits."
                action is CompanionAction.Repeater -> repeaterUnavailable(action)
                action is CompanionAction.LogoutRoom && roomLogin?.key == action.key -> "Die Anmeldung läuft noch."
                action is CompanionAction.LogoutRoom && !validRoom(action.key) -> "Roomserver ist nicht verfügbar."
                action is CompanionAction.ReadRoomClock && (!validRoom(action.key) || roomAccess(action.key) != RoomAccess.READ_WRITE) ->
                    "Für den Versand mit Schreibberechtigung am Roomserver anmelden."
                action is CompanionAction.ResetPrivatePath && privateContact(action.key) == null ->
                    "Kontakt ist auf diesem Companion nicht verfügbar."
                action is CompanionAction.SetScope && !scopeReadable -> "Standard-Scope konnte nicht gelesen werden."
                action is CompanionAction.SetAdvertLocation &&
                    (firmwareVersion ?: 0) < CompanionManagement.LOCATION_PARAMS_MIN_VERSION ->
                    "Die Standortfreigabe ist auf dieser Firmware nicht einstellbar."
                action is CompanionAction.SetMultiAcks && !canSetMultiAcks ->
                    "Multi-ACKs benötigt Protokollversion 7 und BLE-MTU ≥ 61."
                action is CompanionAction.SetPathHashWidth && !canSetPathHashWidth ->
                    "Die Pfad-Hash-Länge benötigt Protokollversion 10 und BLE-MTU ≥ 85."
                action == CompanionAction.ReadRadioSettings && !canSetMultiAcks && !canSetPathHashWidth ->
                    "Keine Funkeinstellungen für diese Companion-Verbindung verfügbar."
                action is CompanionAction.SetGpsEnabled && gps != CompanionGps.ENABLED && gps != CompanionGps.DISABLED ->
                    "Der Companion meldet kein steuerbares GPS-Modul."
                action is CompanionAction.RunCli && (firmwareVersion ?: 0) < CompanionManagement.CLI_MIN_VERSION ->
                    "Companion-CLI benötigt Protokollversion 14 oder höher."
                (action == CompanionAction.ReadContactSettings || action is CompanionAction.EditAutoAddConfig ||
                    action is CompanionAction.SetAutoAddAll) &&
                    !canReadContactSettings -> "Diese Companion-Firmware unterstützt die Kontakteinstellung nicht."
                (action is CompanionAction.AddContact || action is CompanionAction.RemoveContact ||
                    action is CompanionAction.SetContactFavorite) &&
                    !state.contacts.canRefresh -> "Kontaktliste ist nicht verfügbar."
                else -> null
            }
            if (unavailable != null) {
                completed(Result.failure(IllegalStateException(unavailable)))
                return@guarded
            }

            val tx = ManagementTransaction(action, completed)
            management = tx
            val prefix = when (action) {
                is CompanionAction.RunCli -> RepeaterCli.prefix(cliSequence++ % RepeaterCli.PREFIX_COUNT)
                is CompanionAction.Repeater.RunCli -> RepeaterCli.prefix(repeaterCliSequence).also {
                    repeaterCliSequence = (repeaterCliSequence + 1) % RepeaterCli.PREFIX_COUNT
                }
                else -> null
            }
            tx.cliPrefix = prefix
            val neighbourQuery = (action as? CompanionAction.Repeater.ReadNeighbours)?.let {
                RepeaterNeighbourQuery(it.offset, RepeaterNeighbourQuery.pageSize(mtu))
            }
            val command = when (action) {
                is CompanionAction.SetScope -> CompanionManagement.scopeCommand(action.name)
                is CompanionAction.SendAdvert -> CompanionManagement.advertCommand(action.flood)
                CompanionAction.Reboot -> CompanionManagement.rebootCommand()
                is CompanionAction.SetPosition -> CompanionManagement.positionCommand(action.position)
                CompanionAction.ReadLocationSettings, CompanionAction.ReadRadioSettings, CompanionAction.ReadTraceRadio,
                CompanionAction.ReadContactSettings,
                is CompanionAction.SetOtherParam -> Command.APP_START.encode()
                is CompanionAction.SetPathHashWidth -> CompanionManagement.pathHashCommand(action.bytes)
                is CompanionAction.SetGpsEnabled -> CompanionManagement.gpsCommand(action.enabled)
                is CompanionAction.ReadAnonInfo -> action.info.command(action.key)
                is CompanionAction.AddContact -> CompanionManagement.addContact(action)
                is CompanionAction.RemoveContact -> CompanionManagement.removeContact(action.key)
                is CompanionAction.SetContactFavorite -> {
                    if (state.contacts.book?.list?.contacts?.none { it.publicKey == action.key } != false) {
                        finishManagement(error = "Dieser Kontakt ist nicht mehr im Kontaktbuch gespeichert.")
                        return@guarded
                    }
                    writeManagement(ContactByKeyQuery(action.key))
                    return@guarded
                }
                is CompanionAction.EditAutoAddConfig -> {
                    readAutoAddConfig()
                    return@guarded
                }
                is CompanionAction.LoginRoom -> action.command
                is CompanionAction.Repeater.Login -> action.command
                is CompanionAction.Repeater.ReadStatus -> RepeaterAdmin.statusRequest(action.key)
                is CompanionAction.Repeater.ReadNeighbours -> checkNotNull(neighbourQuery).command(action.key)
                is CompanionAction.Repeater.RunCli -> RepeaterCli.textBytes(action.text, RepeaterCli.textLimit(mtu))
                    ?.let { RepeaterCli.command(action.key, checkNotNull(prefix), it) }
                is CompanionAction.LogoutRoom -> RoomServer.logout(action.key)
                is CompanionAction.ReadRoomClock -> RoomServer.readTime
                is CompanionAction.ResetPrivatePath -> PrivateSend.resetPath(action.key)
                is CompanionAction.RunCli -> CompanionManagement.cliCommand(
                    action.text, checkNotNull(prefix), CompanionManagement.cliTextLimit(mtu),
                )
                is CompanionAction.EditChannel -> {
                    prepareChannelChange(action, tx)
                    return@guarded
                }
            }
            if (command == null) {
                finishManagement(error = when (action) {
                    is CompanionAction.SetScope -> CompanionManagement.SCOPE_INPUT_ERROR
                    is CompanionAction.RunCli, is CompanionAction.Repeater.RunCli ->
                        "Ungültiges Kommando oder Längenlimit überschritten."
                    is CompanionAction.SetPathHashWidth -> "Pfad-Hash-Länge muss 1, 2 oder 3 Byte sein."
                    else -> CompanionManagement.CONTACT_INPUT_ERROR
                })
                return@guarded
            }
            when (action) {
                is CompanionAction.ReadAnonInfo -> writeManagement(ContactByKeyQuery(action.key))
                is CompanionAction.AddContact, is CompanionAction.RemoveContact ->
                    prepareContactChange(action, command)
                CompanionAction.ReadLocationSettings, CompanionAction.ReadRadioSettings, CompanionAction.ReadTraceRadio,
                CompanionAction.ReadContactSettings,
                is CompanionAction.SetOtherParam -> {
                    otherParams = null
                    if (action == CompanionAction.ReadLocationSettings) gps = CompanionGps.UNKNOWN
                    if (action == CompanionAction.ReadContactSettings) autoAddConfig = null
                    writeManagement(CompanionRead(command, Command.APP_START.expectedReply))
                }
                is CompanionAction.RunCli ->
                    writeManagement(CompanionManagement.cliRead(command, checkNotNull(prefix)))
                is CompanionAction.LoginRoom -> {
                    roomLogin = RoomLoginExchange(action.key)
                    roomAuthenticated = action.authenticated
                    roomMembership(action.key, RoomMembership(pending = true))
                    writeManagement(CompanionRead(command, PrivateSend.SENT))
                }
                is CompanionAction.Repeater -> {
                    val request = when (action) {
                        is CompanionAction.Repeater.Login -> RepeaterAdminRequest.Login
                        is CompanionAction.Repeater.ReadStatus -> RepeaterAdminRequest.Status
                        is CompanionAction.Repeater.ReadNeighbours ->
                            RepeaterAdminRequest.Neighbours(checkNotNull(neighbourQuery))
                        is CompanionAction.Repeater.RunCli -> RepeaterAdminRequest.Cli(checkNotNull(prefix))
                    }
                    val repeaterCommand = RepeaterCommand(command, request, RepeaterRouting(action.options))
                    tx.repeaterCommand = repeaterCommand
                    prepareRepeaterAttempt(tx, action, repeaterCommand, PrivateSendStep.SEND)
                }
                is CompanionAction.ReadRoomClock -> writeManagement(CompanionRead(command, RoomServer.TIME_REPLY))
                CompanionAction.Reboot -> writeManagement(CompanionRead(command, responseCode = null))
                else -> writeManagement(CompanionRead(command, CompanionProtocol.OK))
            }
        }

        private fun repeaterUnavailable(action: CompanionAction.Repeater): String? = when {
            !validRepeater(action.key) -> "Repeater ist im Kontaktbuch nicht eindeutig oder nicht verfügbar."
            roomLogin != null -> "Bitte die laufende Roomserver-Anmeldung abwarten."
            history.groupScopeDirty(checkNotNull(journalName)) -> scopeRecoveryMessage()
            action is CompanionAction.Repeater.Login && action.command.size > mtu - 3 ->
                "BLE-MTU für die Anmeldung zu klein."
            action !is CompanionAction.Repeater.Login && action.key !in mutableRepeaterAdmin.value ->
                "Zuerst am Repeater anmelden."
            action is CompanionAction.Repeater.RunCli && mutableRepeaterAdmin.value[action.key]?.access != RepeaterAccess.ADMIN ->
                "Für die CLI mit Admin-Rechten am Repeater anmelden."
            action is CompanionAction.Repeater.RunCli && !supportsRepeaterCli() ->
                "Repeater-CLI benötigt BLE-MTU ≥ ${QueuedMessage.MIN_BLE_SYNC_MTU} oder TCP."
            action is CompanionAction.Repeater.ReadStatus && mtu < RepeaterAdmin.STATUS_MTU ->
                "Repeater-Status benötigt BLE-MTU ≥ ${RepeaterAdmin.STATUS_MTU}."
            action is CompanionAction.Repeater.ReadNeighbours && mtu < RepeaterNeighbourQuery.MIN_MTU ->
                "Die Nachbarliste benötigt BLE-MTU ≥ ${RepeaterNeighbourQuery.MIN_MTU}."
            action is CompanionAction.Repeater.ReadNeighbours && action.offset !in 0..RepeaterNeighbourQuery.MAX_OFFSET ->
                "Ungültige Seite der Nachbarliste."
            (action.options.activeRoute?.width ?: 1) > 1 && (firmwareVersion ?: 0) < PrivateRoute.MULTIBYTE_MIN_VERSION ->
                "Diese Companion-Firmware unterstützt nur 1-Byte-Pfade."
            needsRepeaterPathRead(action) && mtu - 3 < CompanionContact.FRAME_SIZE ->
                "Diese Repeater-Routing-Optionen benötigen BLE-MTU ≥ ${CompanionContact.FRAME_SIZE + 3}."
            else -> null
        }

        private fun needsRepeaterPathRead(action: CompanionAction.Repeater): Boolean =
            action.options.activeRoute != null || action.options.pathAttempts > 1 ||
                action.options.floodAttempts > 1 || action.options.resetPathForFlood ||
                installedPrivateRoutes.contains(privateRouteKey(action.key))

        private fun prepareRepeaterAttempt(
            tx: ManagementTransaction, action: CompanionAction.Repeater, command: RepeaterCommand, step: PrivateSendStep,
        ) {
            val unavailable = repeaterUnavailable(action)
            if (unavailable != null) {
                finishManagement(error = unavailable)
                return
            }
            tx.repeaterExchange = null
            command.verifyingPath = false
            command.routing.prepare(step)
            if (needsRepeaterPathRead(action)) writeManagement(ContactByKeyQuery(action.key))
            else sendRepeaterCommand(tx, action, command)
        }

        private fun sendRepeaterCommand(
            tx: ManagementTransaction, action: CompanionAction.Repeater, command: RepeaterCommand,
        ) {
            if (!validRepeater(action.key)) {
                finishManagement(error = "Der Repeater-Kontakt hat sich geändert.")
                return
            }
            tx.repeaterExchange = RepeaterAdminExchange(action.key, command.request)
            if (command.request == RepeaterAdminRequest.Login) {
                mutableRepeaterAdmin.value = mutableRepeaterAdmin.value - action.key
            }
            val bytes = if (command.routing.attempt > 0 && command.request is RepeaterAdminRequest.Neighbours) {
                command.request.query.command(action.key)
            } else command.bytes
            writeManagement(CompanionRead(bytes, PrivateSend.SENT))
        }

        private fun repeaterPathProgress(
            tx: ManagementTransaction, action: CompanionAction.Repeater, command: RepeaterCommand,
            reply: CompanionRead, frame: ByteArray,
        ) {
            if (!validRepeater(action.key)) {
                finishManagement(error = "Der Repeater-Kontakt hat sich geändert.")
                return
            }
            if (reply !is ContactByKeyQuery) {
                if (!frame.contentEquals(byteArrayOf(CompanionProtocol.OK.toByte()))) {
                    finishManagement(error = "Änderung des Repeater-Pfads unbestätigt.", uncertain = true)
                    return
                }
                command.verifyingPath = true
                writeManagement(ContactByKeyQuery(action.key))
                return
            }

            val contact = CompanionContact.decode(frame)
            if (contact?.publicKey != action.key || contact.type != CompanionContact.TYPE_REPEATER) {
                finishManagement(error = "Repeater-Kontakt konnte nicht gelesen werden.")
                return
            }
            val signature = PrivateSend.pathSignature(contact)
            val flood = contact.outPathLength == PrivateSend.UNKNOWN_PATH
            if (!flood && signature == null) {
                finishManagement(error = "Ungültiger Repeater-Pfad am Companion.")
                return
            }

            val key = privateRouteKey(action.key)
            val installed = installedPrivateRoutes.getStringSet(key, null).orEmpty()
            val currentIsManual = signature != null && signature in installed
            val routing = command.routing
            when (routing.pathStep(signature, currentIsManual, command.verifyingPath)) {
                RepeaterPathStep.UNCONFIRMED ->
                    finishManagement(error = "Der Companion hat den gewünschten Repeater-Pfad nicht bestätigt.")
                RepeaterPathStep.INSTALL -> {
                    val route = checkNotNull(routing.route)
                    // Keep both possible app-installed paths recoverable if the connection drops during the write.
                    val pending = setOfNotNull(signature.takeIf { currentIsManual }, route.signature)
                    if (recordPrivateRoute(key, pending)) {
                        writeManagement(CompanionRead(PrivateSend.setPath(frame, route), CompanionProtocol.OK))
                    } else finishManagement(error = "Der Repeater-Pfad konnte nicht vorgemerkt werden.")
                }
                RepeaterPathStep.RESET ->
                    writeManagement(CompanionRead(PrivateSend.resetPath(action.key), CompanionProtocol.OK))
                RepeaterPathStep.CHANGED ->
                    finishManagement(error = "Der Repeater-Pfad hat sich während der Anfrage geändert.")
                RepeaterPathStep.SEND -> {
                    if (routing.route == null && installed.isNotEmpty() && !recordPrivateRoute(key)) {
                        finishManagement(error = "Die Kennzeichnung des Repeater-Pfads konnte nicht gelöscht werden.")
                    } else {
                        routing.confirmedPath(flood)
                        sendRepeaterCommand(tx, action, command)
                    }
                }
            }
        }

        private fun repeaterAdminProgress() {
            val tx = management ?: return
            val exchange = tx.repeaterExchange ?: return
            val reply = exchange.result ?: return
            val mismatch = tx.repeaterCommand?.routeMismatch(exchange.sentViaFlood)
            if (mismatch != null) {
                finishManagement(error = mismatch)
                return
            }
            if (!validRepeater(exchange.key)) {
                finishManagement(error = "Der Repeater-Kontakt hat sich geändert.")
                return
            }
            val previous = mutableRepeaterAdmin.value[exchange.key]
            val updated = when (reply) {
                is RepeaterAdminReply.Login -> {
                    val access = reply.access
                    if (access == null) {
                        finishManagement(error = "Anmeldung vom Repeater abgelehnt.")
                        return
                    }
                    RepeaterAdminState(access)
                }
                is RepeaterAdminReply.Status -> previous?.copy(status = reply.status, receivedAtMs = reply.receivedAtMs)
                is RepeaterAdminReply.Neighbours -> previous?.copy(neighbours = reply.page)
                is RepeaterAdminReply.Cli -> return
            }
            if (updated == null) {
                finishManagement(error = "Repeater-Anmeldung ist nicht mehr verfügbar.")
                return
            }
            mutableRepeaterAdmin.value = mutableRepeaterAdmin.value + (exchange.key to updated)
            finishManagement()
        }

        private fun awaitRepeaterCli(tx: ManagementTransaction, receipt: PrivateSendReceipt) {
            management = null
            pendingRepeaterCli = tx
            repeaterCliTimeout = Runnable {
                val mismatch = tx.repeaterCommand?.routeMismatch(receipt.flood)
                finishRepeaterCli(Result.failure(IllegalStateException(
                    mismatch ?: "Keine CLI-Antwort vom Repeater. Der Befehl kann ausgeführt worden sein.",
                )))
            }.also { handler.postDelayed(it, receipt.waitMs) }
            publishCommandState()
            repeaterCliProgress()
            syncQueue.waiting = true
            handler.post(resumeMessageSync)
        }

        private fun repeaterCliProgress() {
            val tx = pendingRepeaterCli ?: return
            val exchange = checkNotNull(tx.repeaterExchange)
            val reply = exchange.result as? RepeaterAdminReply.Cli ?: return
            val mismatch = tx.repeaterCommand?.routeMismatch(exchange.sentViaFlood)
            val error = when {
                !validRepeater(exchange.key) || mutableRepeaterAdmin.value[exchange.key]?.access != RepeaterAccess.ADMIN ->
                    "Der Repeater-Kontakt oder seine Anmeldung hat sich geändert."
                else -> mismatch
            }
            finishRepeaterCli(if (error == null) reply.output else Result.failure(IllegalStateException(error)))
        }

        private fun finishRepeaterCli(result: Result<String?>) {
            val tx = pendingRepeaterCli ?: return
            pendingRepeaterCli = null
            repeaterCliTimeout?.let(handler::removeCallbacks)
            repeaterCliTimeout = null
            tx.completed(result)
            if (current === this) publishCommandState()
        }

        private fun repeaterReplyTimeout(
            tx: ManagementTransaction, action: CompanionAction.Repeater, command: RepeaterCommand, receipt: PrivateSendReceipt,
        ) {
            if (management !== tx) return
            val mismatch = command.routeMismatch(receipt.flood)
            val next = command.routing.next()
            when {
                mismatch != null -> finishManagement(error = mismatch)
                next != PrivateSendStep.DONE -> prepareRepeaterAttempt(tx, action, command, next)
                else -> {
                    val error = when (action) {
                        is CompanionAction.Repeater.Login -> "Keine Anmeldebestätigung vom Repeater."
                        is CompanionAction.Repeater.ReadStatus -> "Keine Statusantwort vom Repeater."
                        is CompanionAction.Repeater.ReadNeighbours -> "Keine Nachbarliste vom Repeater empfangen."
                        is CompanionAction.Repeater.RunCli -> error("CLI uses the message queue")
                    }
                    finishManagement(error = "$error Du kannst es erneut versuchen.")
                }
            }
        }

        private fun prepareChannelChange(
            action: CompanionAction.EditChannel, tx: ManagementTransaction,
        ) {
            val catalog = mutableStatus.value.channelManagement
            if (catalog == null) {
                finishManagement(error = "Die Kanalliste ist nicht verfügbar.")
                return
            }
            val change = when (action) {
                is CompanionAction.EditChannel.Add -> {
                    if (catalog.channels.any { it.identity == action.channel.identity }) {
                        finishManagement(error = "Ein Kanal mit diesem Schlüssel ist bereits eingerichtet.")
                        return
                    }
                    val slot = emptyChannelSlots.firstOrNull()
                    if (slot == null) {
                        finishManagement(error = "Auf dem Companion ist kein Kanal-Slot frei.")
                        return
                    }
                    action.channel.change(slot)
                }
                is CompanionAction.EditChannel.Remove -> {
                    if (action.channel !in catalog.channels) {
                        finishManagement(error = "Dieser Kanal ist auf dem Companion nicht mehr verfügbar.")
                        return
                    }
                    ChannelChange.remove(action.channel)
                }
            }
            tx.channelChange = change
            writeManagement(ChannelQuery(change.slot))
        }

        private fun prepareContactChange(action: CompanionAction, command: ByteArray) {
            startContactTransfer { result ->
                if (result is ContactListResult.Failed) {
                    finishManagement(error = result.message)
                    return@startContactTransfer
                }
                val contacts = (result as ContactListResult.Complete).contacts
                val key = command.toHexString(1, 33, HexFormat.UpperCase)
                val exists = contacts.any { it.publicKey == key }
                when {
                    action is CompanionAction.AddContact && exists ->
                        finishManagement(error = "Dieser öffentliche Schlüssel ist bereits im Kontaktbuch gespeichert.")
                    action is CompanionAction.AddContact && action.discovered ->
                        writeManagement(ContactByKeyQuery(key))
                    action is CompanionAction.RemoveContact && !exists ->
                        finishManagement(error = "Dieser Kontakt ist nicht mehr im Kontaktbuch gespeichert.")
                    else -> writeManagement(CompanionRead(command, CompanionProtocol.OK))
                }
            }
        }

        private fun writeManagement(reply: CompanionRead) {
            val tx = checkNotNull(management)
            tx.reply = reply
            publishCommandState()
            if (write(reply.command)) {
                timeout = Runnable {
                    val error = if (tx.action == CompanionAction.Reboot) {
                        "Die Verbindung wurde nach dem Neustartbefehl nicht getrennt. Neustart unbestätigt."
                    } else "Keine passende Companion-Antwort. Ausführung unbestätigt."
                    finishManagement(error = error, uncertain = true)
                }.also { handler.postDelayed(it, 5_000) }
            } else if (tx.verifyingChannel) {
                channelChangeUnconfirmed("Kanaländerung angenommen. Slot konnte nicht zurückgelesen werden.")
            } else {
                val message = if (tx.verifyingScope != null) {
                    updateDefaultScope(null)
                    "Scope wurde angenommen, konnte aber nicht zurückgelesen werden."
                } else "Schreibvorgang konnte nicht gestartet werden."
                finishManagement(error = message)
            }
        }

        private fun discoverPathProgress(
            tx: ManagementTransaction, request: CompanionAction.ReadAnonInfo, frame: ByteArray,
        ) {
            val path = checkNotNull(tx.discoverPath)
            val id = privateRouteKey(request.key)
            val saved = if (path.step == DiscoverPath.Step.READ) discoverPaths.getString(id, null) else null
            when (val next = path.advance(frame, saved)) {
                DiscoverPath.Next.Read -> writeManagement(ContactByKeyQuery(request.key))
                is DiscoverPath.Next.Write -> {
                    // Persist before touching the radio. Recovery only on an explicit request for this same pair.
                    if (path.step == DiscoverPath.Step.SET &&
                        !discoverPaths.edit().putString(id, path.original).commit()
                    ) {
                        finishManagement(error = "Pfad konnte nicht gesichert werden.")
                        return
                    }
                    writeManagement(CompanionRead(next.bytes, CompanionProtocol.OK))
                }
                DiscoverPath.Next.Send -> {
                    tx.infoExchange = DiscoverInfoExchange(request.info)
                    writeManagement(CompanionRead(checkNotNull(request.info.command(request.key)), PrivateSend.SENT))
                }
                DiscoverPath.Next.Restored -> {
                    discoverPaths.edit().remove(id).apply()
                    finishManagement(output = path.output, error = path.failure)
                }
                is DiscoverPath.Next.Stop -> {
                    if (path.step == DiscoverPath.Step.DONE) discoverPaths.edit().remove(id).apply()
                    finishManagement(error = next.error, uncertain = next.uncertain)
                }
            }
        }

        private fun managementProgress() {
            val tx = management ?: return
            val reply = tx.reply ?: return
            val frame = reply.result ?: return
            clearTimeout()
            tx.reply = null
            val code = frame.firstOrNull()?.toInt()?.and(0xff)
            val channelChange = tx.channelChange
            if (channelChange != null && reply is ChannelQuery) {
                channelChangeProgress(tx, channelChange, frame)
                return
            }
            val request = tx.action
            if (request is CompanionAction.ReadAnonInfo && tx.discoverPath?.step != DiscoverPath.Step.RADIO) {
                discoverPathProgress(tx, request, frame)
                return
            }
            if (request is CompanionAction.AddContact && request.discovered && reply is ContactByKeyQuery) {
                val contact = if (code == CompanionProtocol.CONTACT) CompanionContact.decode(frame) else null
                when {
                    tx.discoverWriteAccepted -> {
                        val byKey = request.matchesDiscovered(contact)
                        startContactTransfer { result ->
                            val listed = (result as? ContactListResult.Complete)?.contacts?.any(request::matchesDiscovered)
                            finishManagement(error = discoverSaveError(byKey, listed))
                        }
                    }
                    request.canWriteDiscovered(frame) ->
                        writeManagement(CompanionRead(checkNotNull(CompanionManagement.addContact(request)), CompanionProtocol.OK))
                    contact == null -> finishManagement(error = "Kontaktprüfung fehlgeschlagen.")
                    else -> finishManagement(error = "Schlüssel bereits belegt. Kontaktliste aktualisieren.")
                }
                return
            }
            if (tx.verifyingScope == null && (code == CompanionProtocol.ERROR || code == CompanionProtocol.DISABLED)) {
                val number = frame.getOrNull(1)?.toInt()?.and(0xff)
                finishManagement(error = "Companion hat den Befehl abgelehnt${number?.let { " (Code $it)" }.orEmpty()}.")
                return
            }
            when (val action = tx.action) {
                is CompanionAction.ReadAnonInfo -> {
                    val exchange = checkNotNull(tx.infoExchange)
                    val sent = exchange.accept(frame)
                    when {
                        sent == null -> finishManagement(error = "Ungültige Sendebestätigung.", uncertain = true)
                        sent.flood -> finishManagement(error = "Companion meldet Flood statt Direktversand.")
                        exchange.result != null -> finishManagement(output = exchange.result)
                        else -> timeout = Runnable {
                            if (management === tx) finishManagement(error = "Keine gültige Antwort vom Repeater erhalten.")
                        }.also { handler.postDelayed(it, sent.waitMs.coerceAtMost(120_000)) }
                    }
                }
                CompanionAction.Reboot -> Unit // Explicit rejections are handled above.
                is CompanionAction.Repeater -> {
                    val command = checkNotNull(tx.repeaterCommand)
                    val exchange = tx.repeaterExchange
                    if (exchange == null) {
                        repeaterPathProgress(tx, action, command, reply, frame)
                        return
                    }
                    val receipt = exchange.accept(frame)
                    if (receipt == null) {
                        finishManagement(error = "Ungültige Companion-Antwort auf den Repeater-Befehl.", uncertain = true)
                        return
                    }
                    if (action is CompanionAction.Repeater.RunCli) {
                        awaitRepeaterCli(tx, receipt)
                        return
                    }
                    command.routing.accepted(receipt)
                    timeout = Runnable { repeaterReplyTimeout(tx, action, command, receipt) }
                        .also { handler.postDelayed(it, receipt.waitMs) }
                    repeaterAdminProgress()
                }
                is CompanionAction.LoginRoom -> {
                    val exchange = roomLogin
                    if (exchange == null) {
                        finishManagement(error = "Roomserver-Kontakt hat sich geändert.")
                        return
                    }
                    val receipt = exchange.accept(frame)
                    if (receipt == null) {
                        finishManagement(error = "Ungültige Companion-Antwort auf die Roomserver-Anmeldung.", uncertain = true)
                        return
                    }
                    roomLoginTimeout = Runnable {
                        finishRoomLogin(RoomMembership(error = "Keine Anmeldebestätigung vom Roomserver. Du kannst es erneut versuchen."))
                    }.also { handler.postDelayed(it, receipt.waitMs) }
                    roomLoginProgress()
                    finishManagement()
                }
                is CompanionAction.LogoutRoom -> {
                    if (code == CompanionProtocol.OK && frame.size == 1) {
                        if (roomLogin?.key == action.key) finishRoomLogin()
                        roomMembership(action.key, RoomMembership())
                        finishManagement()
                    } else finishManagement(error = "Abmeldung vom Companion unbestätigt.", uncertain = true)
                }
                is CompanionAction.ReadRoomClock -> {
                    val seconds = RoomServer.clock(frame)
                    if (seconds == null) finishManagement(error = "Ungültige Companion-Uhrzeit.")
                    else finishManagement(output = seconds.toString())
                }
                CompanionAction.ReadLocationSettings -> {
                    if (reply.command[0].toInt() == Command.APP_START.code) {
                        updateFromSelfInfo(frame)
                        readCompanionGps()
                    } else {
                        gps = CompanionManagement.gpsSetting(frame)
                        finishManagement(error = when {
                            gps == CompanionGps.UNKNOWN -> "GPS-Status konnte nicht gelesen werden."
                            otherParams == null -> "Standortfreigabe konnte nicht gelesen werden."
                            else -> null
                        })
                    }
                }
                CompanionAction.ReadTraceRadio -> {
                    val identity = CompanionProtocol.selfIdentity(frame)
                    if (identity != null && identity != journalName) {
                        finishManagement(error = "Der Companion meldet eine andere Identität.", uncertain = true)
                    } else {
                        traceRadioRead = traceRadio.withSelfInfo(frame, checkNotNull(journalName))
                        finishManagement()
                    }
                }
                CompanionAction.ReadRadioSettings -> {
                    if (reply.command[0].toInt() == Command.APP_START.code) {
                        updateFromSelfInfo(frame)
                        if (canSetPathHashWidth) {
                            readPathHashWidth()
                            return
                        }
                    } else pathHashWidth = CompanionManagement.pathHashWidth(frame)
                    finishManagement(error = when {
                        canSetMultiAcks && otherParams?.multiAcks == null -> "Multi-ACKs konnte nicht gelesen werden."
                        canSetPathHashWidth && pathHashWidth == null -> "Pfad-Hash-Länge konnte nicht gelesen werden."
                        else -> null
                    })
                }
                is CompanionAction.SetOtherParam -> {
                    val label = when (action) {
                        is CompanionAction.SetAdvertLocation -> "Standortfreigabe"
                        is CompanionAction.SetMultiAcks -> "Multi-ACKs"
                        is CompanionAction.SetAutoAddAll -> "Alle Kontakttypen aufnehmen"
                    }
                    if (reply.command[0].toInt() == Command.APP_START.code) {
                        updateFromSelfInfo(frame)
                        val current = otherParams
                        val actual = when (action) {
                            is CompanionAction.SetAdvertLocation -> current?.advertLocationEnabled
                            is CompanionAction.SetMultiAcks -> current?.multiAcks
                            is CompanionAction.SetAutoAddAll -> current?.autoAddAll
                        }
                        when {
                            tx.verifyingOtherParam -> finishManagement(
                                error = if (actual == action.enabled) null else "Companion hat „$label“ nicht bestätigt.",
                            )
                            current == null -> finishManagement(error = "„$label“ konnte nicht gelesen werden.")
                            actual == action.enabled -> finishManagement()
                            else -> writeManagement(CompanionRead(
                                CompanionManagement.otherParamCommand(current, action), CompanionProtocol.OK,
                            ))
                        }
                    } else if (code == CompanionProtocol.OK && frame.size == 1) {
                        otherParams = null
                        tx.verifyingOtherParam = true
                        writeManagement(CompanionRead(Command.APP_START.encode(), Command.APP_START.expectedReply))
                    } else {
                        otherParams = null
                        finishManagement(error = "Ungültige Bestätigung für „$label“.")
                    }
                }
                is CompanionAction.SetPathHashWidth -> {
                    if (reply.command[0].toInt() == Command.DEVICE_QUERY.code) {
                        pathHashWidth = CompanionManagement.pathHashWidth(frame)
                        finishManagement(error = if (pathHashWidth == action.bytes) null
                            else "Companion hat die Pfad-Hash-Länge nicht bestätigt.")
                    } else if (code == CompanionProtocol.OK && frame.size == 1) {
                        readPathHashWidth()
                    } else {
                        pathHashWidth = null
                        finishManagement(error = "Ungültige Bestätigung der Pfad-Hash-Länge.")
                    }
                }
                is CompanionAction.SetGpsEnabled -> {
                    if (reply.command[0] == CompanionManagement.GET_CUSTOM_VARS) {
                        gps = CompanionManagement.gpsSetting(frame)
                        val expected = if (action.enabled) CompanionGps.ENABLED else CompanionGps.DISABLED
                        finishManagement(error = if (gps == expected) null else "Der Companion hat den GPS-Status nicht bestätigt.")
                    } else if (code == CompanionProtocol.OK && frame.size == 1) {
                        gps = CompanionGps.UNKNOWN
                        readCompanionGps()
                    } else {
                        gps = CompanionGps.UNKNOWN
                        finishManagement(error = "Ungültige Bestätigung des GPS-Status.")
                    }
                }
                is CompanionAction.SetScope -> {
                    val requested = tx.verifyingScope
                    if (requested == null) {
                        tx.verifyingScope = reply.command
                        writeManagement(ChannelQuery())
                    } else {
                        updateDefaultScope(frame)
                        val error = if (CompanionManagement.scopeMatches(requested, frame)) null
                            else "Der Companion hat den gewünschten Standard-Scope nicht bestätigt."
                        finishManagement(error = error)
                    }
                }
                is CompanionAction.AddContact -> when {
                    !action.discovered -> verifyContactChange(action, reply.command)
                    !frame.contentEquals(byteArrayOf(0)) ->
                        finishManagement(error = "Ungültige Speicherbestätigung.", uncertain = true)
                    else -> {
                        tx.discoverWriteAccepted = true
                        writeManagement(ContactByKeyQuery(action.key))
                    }
                }
                is CompanionAction.RemoveContact -> verifyContactChange(action, reply.command)
                is CompanionAction.SetContactFavorite -> {
                    if (reply is ContactByKeyQuery) {
                        val command = CompanionManagement.setContactFavorite(frame, action.key, action.favorite)
                        when {
                            command == null -> finishManagement(error = "Kontakt konnte nicht gelesen werden.")
                            frame[34] == command[34] -> verifyContactChange(action, command)
                            else -> writeManagement(CompanionRead(command, CompanionProtocol.OK))
                        }
                    } else if (code == CompanionProtocol.OK && frame.size == 1) {
                        verifyContactChange(action, reply.command)
                    } else {
                        finishManagement(error = "Ungültige Bestätigung der Favoritenmarkierung.")
                    }
                }
                CompanionAction.ReadContactSettings -> {
                    if (reply.command[0].toInt() == Command.APP_START.code) {
                        updateFromSelfInfo(frame)
                        readAutoAddConfig()
                    } else {
                        autoAddConfig = CompanionManagement.autoAddConfig(frame)
                        finishManagement(error = if (autoAddConfig == null) "Kontakteinstellungen konnten nicht gelesen werden." else null)
                    }
                }
                is CompanionAction.EditAutoAddConfig ->
                    autoAddProgress(tx, action, reply, frame)
                is CompanionAction.SendAdvert, is CompanionAction.SetPosition -> {
                    if (code != CompanionProtocol.OK || frame.size != 1) {
                        finishManagement(error = "Ungültige Bestätigung vom Companion.")
                        return
                    }
                    if (action is CompanionAction.SetPosition) selfPosition = action.position
                    finishManagement()
                }
                is CompanionAction.ResetPrivatePath -> {
                    if (code != CompanionProtocol.OK || frame.size != 1) {
                        finishManagement(error = "Ungültige Bestätigung für den Pfad-Reset.")
                        return
                    }
                    installedPrivateRoutes.edit().remove(privateRouteKey(action.key)).apply()
                    queuePrivatePathRefresh(action.key)
                    finishManagement()
                }
                is CompanionAction.RunCli ->
                    finishManagement(output = CompanionManagement.cliReply(frame, checkNotNull(tx.cliPrefix)))
                is CompanionAction.EditChannel -> {
                    if (code != CompanionProtocol.OK || frame.size != 1) {
                        channelChangeUnconfirmed("Ungültige Bestätigung der Kanaländerung.")
                        return
                    }
                    tx.verifyingChannel = true
                    writeManagement(ChannelQuery(checkNotNull(tx.channelChange).slot))
                }
            }
        }

        private fun channelChangeProgress(
            tx: ManagementTransaction, change: ChannelChange, frame: ByteArray,
        ) {
            if (!tx.verifyingChannel) {
                if (change.matchesBefore(frame)) {
                    writeManagement(CompanionRead(change.command, CompanionProtocol.OK))
                } else {
                    channelChangeUnconfirmed("Der Companion meldet einen anderen Slot-Inhalt. Aktion bitte erneut auswählen.")
                }
                return
            }
            if (!change.matchesAfter(frame)) {
                channelChangeUnconfirmed("Der Companion hat die Kanaländerung nicht bestätigt.")
                return
            }
            configuredSlots.removeAll { it.index == change.slot }
            emptyChannelSlots.remove(change.slot)
            val slot = ChannelQuery.configuredSlot(frame)
            if (slot == null) emptyChannelSlots.add(change.slot)
            else {
                configuredSlots.add(slot)
                configuredSlots.sortBy { it.index }
            }
            finishMetadata()
            finishManagement()
        }

        private fun channelChangeUnconfirmed(message: String) {
            groupBlocked = true
            finishManagement(error = message)
            refreshChannels()
        }

        private fun updateFromSelfInfo(frame: ByteArray) {
            if (CompanionProtocol.selfIdentity(frame) != journalName) return
            otherParams = CompanionManagement.otherParams(frame)
            CompanionManagement.selfPosition(frame)?.let { selfPosition = it }
        }

        private fun readAutoAddConfig() {
            writeManagement(CompanionRead(
                byteArrayOf(CompanionManagement.GET_AUTO_ADD_CONFIG), CompanionManagement.AUTO_ADD_CONFIG,
            ))
        }

        private fun autoAddProgress(
            tx: ManagementTransaction, action: CompanionAction.EditAutoAddConfig, reply: CompanionRead, frame: ByteArray,
        ) {
            if (reply.command[0] != CompanionManagement.GET_AUTO_ADD_CONFIG) {
                if (frame.contentEquals(byteArrayOf(CompanionProtocol.OK.toByte()))) {
                    readAutoAddConfig()
                } else {
                    autoAddConfig = null
                    finishManagement(error = "Ungültige Bestätigung der Kontakteinstellung.")
                }
                return
            }

            val current = CompanionManagement.autoAddConfig(frame)
            autoAddConfig = current
            if (current == null) {
                finishManagement(error = "Kontakteinstellungen konnten nicht gelesen werden.")
                return
            }
            val expected = tx.expectedAutoAdd
            if (expected != null) {
                finishManagement(error = if (expected == current) null else "Companion hat die Kontakteinstellung nicht bestätigt.")
                return
            }
            val requested = current.withChange(action)
            when {
                requested == null -> finishManagement(error = "Hop-Grenze ist für diese Firmware oder Eingabe nicht verfügbar.")
                requested == current -> finishManagement()
                else -> {
                    tx.expectedAutoAdd = requested
                    writeManagement(CompanionRead(
                        CompanionManagement.autoAddCommand(requested, includeHopLimit = action is CompanionAction.SetAutoAddMaxHops),
                        CompanionProtocol.OK,
                    ))
                }
            }
        }

        private fun readPathHashWidth() {
            pathHashWidth = null
            writeManagement(CompanionRead(Command.DEVICE_QUERY.encode(), Command.DEVICE_QUERY.expectedReply))
        }

        private fun readCompanionGps() {
            writeManagement(CompanionRead(
                byteArrayOf(CompanionManagement.GET_CUSTOM_VARS), CompanionManagement.CUSTOM_VARS,
            ))
        }

        private fun updateDefaultScope(frame: ByteArray?) {
            defaultScope = frame?.let { ChannelQuery.defaultScope(it) }
            scopeReadable = defaultScope != null ||
                frame?.contentEquals(byteArrayOf(ChannelQuery.DEFAULT_FLOOD_SCOPE.toByte())) == true
            channelCatalog = channelCatalog?.let { ChannelCatalog(it.journalName, it.slots, defaultScope, it.complete) }
        }

        private fun verifyContactChange(action: CompanionAction, command: ByteArray) {
            val key = command.toHexString(1, 33, HexFormat.UpperCase)
            startContactTransfer { result ->
                val complete = result as? ContactListResult.Complete
                val actual = complete?.contacts?.firstOrNull { it.publicKey == key }
                val verified = complete != null && when (action) {
                    is CompanionAction.AddContact -> actual?.type == action.category.type && actual.name == action.name.trim()
                    is CompanionAction.RemoveContact -> actual == null
                    is CompanionAction.SetContactFavorite -> actual?.isFavorite == action.favorite
                    else -> false
                }
                val error = if (verified) null else "Kontaktänderung vom Companion unbestätigt." +
                    ((result as? ContactListResult.Failed)?.let { " ${it.message}" } ?: "")
                finishManagement(error = error)
            }
        }

        private fun finishManagement(output: String? = null, error: String? = null, uncertain: Boolean = false) {
            val tx = management ?: return
            clearTimeout()
            val action = tx.action
            val path = tx.discoverPath
            if (!uncertain && path != null && path.beginRestore(output, error)) {
                tx.infoExchange = null
                writeManagement(ContactByKeyQuery(path.key))
                return
            }
            management = null
            val failure = when {
                path?.original != null && path.step != DiscoverPath.Step.DONE ->
                    "Ursprünglicher Pfad unbestätigt. $error Erneuter Abruf prüft die Wiederherstellung."
                tx.discoverWriteAccepted && uncertain -> "Companion-OK erhalten. Speicherprüfung unvollständig. $error"
                else -> error
            }
            if (action is CompanionAction.ReadDiscoverInfo) {
                (output ?: path?.output)?.let { searches.recordInfo(journalName, action, it) }
            }
            if (action is CompanionAction.LoginRoom && error != null && roomLogin?.key == action.key) {
                finishRoomLogin()
            }
            if (action is CompanionAction.LogoutRoom && uncertain) roomMembership(action.key, RoomMembership())
            if (uncertain) {
                commandChannelUncertain = true
                if (tx.action is CompanionAction.SetScope) updateDefaultScope(null)
                if (tx.action is CompanionAction.SetOtherParam) otherParams = null
                if (tx.action is CompanionAction.EditAutoAddConfig) autoAddConfig = null
                if (tx.action is CompanionAction.SetPathHashWidth) pathHashWidth = null
                if (tx.action is CompanionAction.SetGpsEnabled) gps = CompanionGps.UNKNOWN
            }
            val contacts = mutableStatus.value.contacts
            publishCommandState(if (uncertain) contacts.copy(canRefresh = false) else contacts)
            tx.completed(if (failure == null) Result.success(output) else Result.failure(
                IllegalStateException(if (uncertain) "$failure Companion erneut verbinden." else failure),
            ))
            handler.post(resumeMessageSync)
        }

        fun sendPrivate(session: String, companion: String, key: String, text: String,
                        options: PrivateRetryOptions, completed: (String?) -> Unit, roomClock: Long? = null) = guarded {
            val room = roomClock != null
            val sender = mutablePrivateSender.value
            val contact = privateContact(key)
            if (sender == null || sender.session != session || sender.companion != companion ||
                contact == null || !canSendContact(contact, room) || privateTx != null ||
                commandBusy() || commandChannelUncertain
            ) {
                completed("Kontakt oder Companion derzeit nicht sendebereit.")
                return@guarded
            }
            val bytes = GroupSend.textBytes(text)
            val limit = if (room) RoomServer.textLimit(mtu) else sender.textLimit
            if (bytes == null || bytes.size > limit) {
                completed("Text ist leer, ungültig oder zu lang.")
                return@guarded
            }
            val version = firmwareVersion ?: 0
            val unsupportedRoute = (options.activeRoute?.width ?: 1) > 1 && version < PrivateRoute.MULTIBYTE_MIN_VERSION
            val scope = options.floodScope
            val unsupportedScope = when (scope) {
                GroupSend.DEFAULT -> false
                GroupSend.UNSCOPED -> version < GroupSend.UNSCOPED_MIN_VERSION
                else -> version < GroupSend.SCOPE_MIN_VERSION || CompanionManagement.namedScope(scope) != scope
            }
            if (unsupportedRoute || unsupportedScope) {
                completed("Pfadeinstellung oder Flood-Scope wird von diesem Companion nicht unterstützt.")
                return@guarded
            }
            val (id, timestamp) = try {
                history.beginPrivate(companion, contact, text, System.currentTimeMillis(), roomClock)
            } catch (_: IllegalArgumentException) {
                completed("Zeitstempel liegt außerhalb des MeshCore-Bereichs.")
                return@guarded
            } catch (_: SQLiteException) {
                completed("Nachricht konnte nicht gespeichert werden.")
                return@guarded
            }
            val tx = PrivateTransmission(id, key, timestamp, bytes, options, room)
            privateTx = tx
            publishCommandState()
            completed(null)
            try {
                advancePrivate(tx)
            } catch (_: SQLiteException) {
                finish("Sendestatus konnte nicht gespeichert werden.", error = true)
            }
        }

        private fun canSendContact(contact: CompanionContact, room: Boolean): Boolean =
            if (room) contact.type == CompanionContact.TYPE_ROOM_SERVER &&
                roomAccess(contact.publicKey) == RoomAccess.READ_WRITE
            else contact.isPrivateMessageContact

        private fun advancePrivate(tx: PrivateTransmission) {
            if (privateTx !== tx) return
            val step = tx.retry.next()
            if (step == PrivateSendStep.DONE || commandChannelUncertain) {
                completePrivate(tx, if (tx.retry.acknowledged) PrivateSendStatus.ACKNOWLEDGED else PrivateSendStatus.UNKNOWN)
                return
            }
            if (commandBusy()) {
                schedulePrivate(tx, 500)
                return
            }
            if (privateContact(tx.key)?.let { canSendContact(it, tx.room) } != true) {
                completePrivate(tx, if (tx.retry.attempt == 0) PrivateSendStatus.FAILED else PrivateSendStatus.UNKNOWN)
                return
            }
            val companion = checkNotNull(journalName)
            when {
                history.groupScopeDirty(companion) -> {
                    if ((firmwareVersion ?: 0) < GroupSend.SCOPE_MIN_VERSION) failPrivate(tx)
                    else restorePrivateScope(tx) { advancePrivate(tx) }
                }
                step == PrivateSendStep.RESET_PATH ->
                    writePrivate(tx, PrivateStage.RESET_PATH, PrivateSend.resetPath(tx.key))
                tx.options.activeRoute != null || tx.options.floodScope != GroupSend.DEFAULT || tx.retry.floodPhase ||
                    installedPrivateRoutes.contains(privateRouteKey(tx.key)) ->
                    writePrivate(tx, PrivateStage.READ_PATH, PrivateSend.readContact(tx.key))
                else -> sendPrivateAttempt(tx)
            }
        }

        private fun privateRouteKey(key: String) = "${checkNotNull(journalName)}/$key"

        @SuppressLint("UseKtx") // The KTX helper discards the commit result.
        private fun recordPrivateRoute(key: String, signatures: Set<String> = emptySet()): Boolean {
            val editor = installedPrivateRoutes.edit()
            if (signatures.isEmpty()) editor.remove(key) else editor.putStringSet(key, signatures)
            // The change must survive a restart before the Companion path can be written.
            return editor.commit()
        }

        private fun processPrivatePath(tx: PrivateTransmission, command: PrivateCommand, frame: ByteArray) {
            val contact = CompanionContact.decode(frame)
            if (contact?.publicKey != tx.key || command.pathRevision != tx.pathRevision || tx.retry.acknowledged) {
                failPrivate(tx)
                return
            }
            if (tx.key == watchedPrivateKey) {
                mutablePrivatePath.value = PrivatePathSnapshot(discoverSession, tx.key, contact)
            }
            val flood = contact.outPathLength == PrivateSend.UNKNOWN_PATH
            val signature = PrivateSend.pathSignature(contact)
            if (!flood && signature == null) {
                failPrivate(tx)
                return
            }
            val route = tx.options.activeRoute.takeUnless { tx.retry.floodPhase }
            val routeKey = privateRouteKey(tx.key)
            when (command.stage) {
                PrivateStage.VERIFY_DIRECT -> {
                    if (route?.signature == signature && !flood) sendPrivateAttempt(tx, flood = false)
                    else failPrivate(tx)
                }
                PrivateStage.VERIFY_FLOOD -> {
                    if (!flood || !recordPrivateRoute(routeKey)) {
                        failPrivate(tx)
                    } else {
                        tx.retry.pathReset()
                        preparePrivateAttempt(tx, flood = true)
                    }
                }
                else -> {
                    val previous = installedPrivateRoutes.getStringSet(routeKey, null).orEmpty()
                    val currentIsManual = signature != null && signature in previous
                    when {
                        route != null && signature != route.signature -> {
                            // Record the change before writing it so AUTO can recover after a disconnect.
                            val pending = setOfNotNull(signature.takeIf { currentIsManual }, route.signature)
                            if (!recordPrivateRoute(routeKey, pending)) failPrivate(tx)
                            else writePrivate(tx, PrivateStage.SET_PATH, PrivateSend.setPath(frame, route))
                        }
                        route == null && currentIsManual ->
                            writePrivate(tx, PrivateStage.RESET_PATH, PrivateSend.resetPath(tx.key))
                        route == null && previous.isNotEmpty() && !recordPrivateRoute(routeKey) ->
                            failPrivate(tx)
                        tx.retry.floodPhase && !flood -> failPrivate(tx)
                        else -> preparePrivateAttempt(tx, flood)
                    }
                }
            }
        }

        private fun preparePrivateAttempt(tx: PrivateTransmission, flood: Boolean) {
            val override = if (flood) GroupSend.scopeOverride(tx.options.floodScope) else null
            if (override == null) {
                sendPrivateAttempt(tx, flood)
            } else {
                history.setGroupScopeDirty(checkNotNull(journalName), true)
                tx.scopeApplied = true
                writePrivate(tx, PrivateStage.SET_SCOPE, override)
            }
        }

        private fun sendPrivateAttempt(tx: PrivateTransmission, flood: Boolean? = null) {
            if (tx.retry.acknowledged) {
                failPrivate(tx)
                return
            }
            writePrivate(tx, PrivateStage.SEND,
                PrivateSend.command(tx.key, tx.wireTime, tx.retry.attempt, tx.text), expectedFlood = flood)
        }

        private fun restorePrivateScope(tx: PrivateTransmission, after: () -> Unit) {
            writePrivate(tx, PrivateStage.RESTORE_SCOPE, GroupSend.restoreScope, afterRestore = after)
        }

        private fun writePrivate(
            tx: PrivateTransmission, stage: PrivateStage, bytes: ByteArray,
            expectedFlood: Boolean? = null, afterRestore: (() -> Unit)? = null,
        ) {
            val command = PrivateCommand(stage, bytes, tx.pathRevision, expectedFlood, afterRestore)
            privateCommand = command
            if (stage == PrivateStage.SEND && tx.status == PrivateSendStatus.WAITING) {
                // From the moment the write is attempted a disconnect can leave acceptance uncertain.
                tx.status = PrivateSendStatus.UNKNOWN
            }
            if (!write(command.reply.command)) {
                clearPrivateCommand()
                if (stage == PrivateStage.RESTORE_SCOPE) finish("Flood-Scope konnte nicht zurückgesetzt werden.", error = true)
                else failPrivate(tx)
                return
            }
            privateCommandTimeout = Runnable {
                finish("Zeitüberschreitung bei der PM-Companion-Antwort.", error = true)
            }.also { handler.postDelayed(it, 5_000) }
            publishCommandState()
        }

        private fun receivePrivatePush(frame: RxFrame, updatedPath: String?) {
            val tx = privateTx ?: return
            if (updatedPath == tx.key) {
                tx.pathRevision++
                tx.retry.pathUpdated()
            }
            val token = PrivateSend.ack(frame.bytes) ?: return
            tx.retry.acknowledge(token)
            val command = privateCommand
            if (command == null && tx.retry.acknowledged) {
                completePrivate(tx, PrivateSendStatus.ACKNOWLEDGED)
            } else if (command?.stage == PrivateStage.SEND && command.earlyAcks.size < 32) {
                command.earlyAcks.add(token)
            }
        }

        private fun privateProgress(command: PrivateCommand) {
            val frame = command.reply.result ?: return
            val tx = checkNotNull(privateTx)
            val code = frame[0].toInt() and 0xff
            clearPrivateCommand()
            try {
                if ((code == CompanionProtocol.ERROR && frame.size in 1..2) ||
                    (code == CompanionProtocol.DISABLED && frame.size == 1)
                ) {
                    if (command.stage == PrivateStage.RESTORE_SCOPE) {
                        finish("Flood-Scope konnte nicht zurückgesetzt werden.", error = true)
                    } else failPrivate(tx)
                    return
                }
                when (command.stage) {
                    PrivateStage.SEND -> acceptPrivateAttempt(tx, command, frame)
                    PrivateStage.READ_PATH, PrivateStage.VERIFY_DIRECT, PrivateStage.VERIFY_FLOOD ->
                        processPrivatePath(tx, command, frame)
                    else -> {
                        if (code != CompanionProtocol.OK || frame.size != 1) {
                            finish("Ungültige PM-Konfigurationsantwort vom Companion.", error = true)
                            return
                        }
                        when (command.stage) {
                            PrivateStage.RESTORE_SCOPE -> {
                                history.setGroupScopeDirty(checkNotNull(journalName), false)
                                tx.scopeApplied = false
                                checkNotNull(command.afterRestore).invoke()
                            }
                            PrivateStage.SET_PATH ->
                                writePrivate(tx, PrivateStage.VERIFY_DIRECT, PrivateSend.readContact(tx.key))
                            PrivateStage.RESET_PATH ->
                                writePrivate(tx, PrivateStage.VERIFY_FLOOD, PrivateSend.readContact(tx.key))
                            PrivateStage.SET_SCOPE -> {
                                if (command.pathRevision == tx.pathRevision) sendPrivateAttempt(tx, flood = true)
                                else failPrivate(tx)
                            }
                        }
                    }
                }
                publishCommandState()
                handler.post(resumeMessageSync)
            } catch (_: SQLiteException) {
                finish("PM-Sendestatus konnte nicht gespeichert werden.", error = true)
            }
        }

        private fun acceptPrivateAttempt(tx: PrivateTransmission, command: PrivateCommand, frame: ByteArray) {
            val receipt = PrivateSendReceipt.decode(frame)
            if (receipt == null || receipt.estimateMs !in 1..600_000) {
                finish("Ungültige PM-Sendeantwort vom Companion.", error = true)
                return
            }
            tx.retry.receipt(receipt)
            command.earlyAcks.forEach(tx.retry::acknowledge)
            tx.status = PrivateSendStatus.ACCEPTED
            history.recordPrivateAttempt(tx.id, tx.retry.attempt, receipt.route)
            val correctRoute = command.expectedFlood == null || command.expectedFlood == receipt.flood
            val continueAfterSend = {
                when {
                    tx.retry.acknowledged -> completePrivate(tx, PrivateSendStatus.ACKNOWLEDGED)
                    !correctRoute -> completePrivate(tx, PrivateSendStatus.UNKNOWN)
                    else -> schedulePrivate(tx, receipt.waitMs)
                }
            }
            if (tx.scopeApplied) restorePrivateScope(tx, continueAfterSend)
            else continueAfterSend()
        }

        private fun schedulePrivate(tx: PrivateTransmission, delayMs: Long) {
            tx.timer?.let(handler::removeCallbacks)
            tx.timer = Runnable {
                guarded {
                    try {
                        advancePrivate(tx)
                    } catch (_: SQLiteException) {
                        finish("PM-Sendestatus konnte nicht gespeichert werden.", error = true)
                    }
                }
            }.also { handler.postDelayed(it, delayMs) }
        }

        private fun clearPrivateCommand() {
            privateCommand = null
            privateCommandTimeout?.let(handler::removeCallbacks)
            privateCommandTimeout = null
        }

        private fun failPrivate(tx: PrivateTransmission) {
            val complete = {
                completePrivate(tx, when {
                    tx.retry.acknowledged -> PrivateSendStatus.ACKNOWLEDGED
                    tx.retry.attempt == 0 -> PrivateSendStatus.FAILED
                    else -> PrivateSendStatus.UNKNOWN
                })
            }
            if (tx.scopeApplied) restorePrivateScope(tx, complete) else complete()
        }

        private fun completePrivate(tx: PrivateTransmission, status: PrivateSendStatus) {
            tx.timer?.let(handler::removeCallbacks)
            tx.status = status
            try {
                history.updatePrivate(tx.id, status)
            } catch (_: SQLiteException) {
                finish("PM-Sendestatus konnte nicht gespeichert werden.", error = true)
                return
            }
            if (status == PrivateSendStatus.ACKNOWLEDGED) queuePrivatePathRefresh(tx.key)
            privateTx = null
            publishCommandState()
            handler.post(resumeMessageSync)
        }

        fun sendGroup(session: String, companion: String, identity: String, text: String, scope: String,
                      completed: (String?) -> Unit) = guarded {
            val sender = mutableGroupSender.value
            val slot = channelCatalog?.slots?.firstOrNull { it.channel.identity == identity }
            if (!transportReady || sender == null || sender.session != session || sender.companion != companion ||
                slot == null || sender.busy || group != null
            ) {
                completed("Companion oder Kanal ist gerade nicht sendebereit.")
                return@guarded
            }
            val bytes = GroupSend.textBytes(text)
            if (scope !in sender.scopes || bytes == null || bytes.size > sender.maxBytes) {
                completed("Ungültiger Scope oder Nachrichtentext.")
                return@guarded
            }
            try {
                val oldOverride = history.groupScopeDirty(companion)
                if (oldOverride && (firmwareVersion ?: 0) < GroupSend.SCOPE_MIN_VERSION) {
                    completed("Der Scope-Override konnte mit dieser Firmware nicht zurückgesetzt werden.")
                    return@guarded
                }
                val now = System.currentTimeMillis()
                val channel = HistoryChannel(identity, slot.channel.name, slot.index)
                val (id, wireTime) = history.beginGroup(companion, channel, text, now, scope) { timestamp ->
                    selfName?.let { GroupSend.repeatDigest(slot.channel, timestamp, it, bytes) }
                }
                val tx = GroupTransaction(id, scope, GroupSend.command(slot.index, wireTime, bytes), completed)
                group = tx
                publishCommandState()
                val override = GroupSend.scopeOverride(scope)
                if (override != null || oldOverride) {
                    history.setGroupScopeDirty(companion, true)
                    writeGroup(tx, GroupStage.PREPARE, override ?: GroupSend.restoreScope)
                } else {
                    writeGroup(tx, GroupStage.SEND, tx.command)
                }
            } catch (_: SQLiteException) {
                val message = "Sendevorgang konnte nicht gespeichert werden."
                val tx = group
                if (tx == null) completed(message) else finishGroup(tx, message, uncertain = true)
            }
        }

        private fun writeGroup(tx: GroupTransaction, stage: GroupStage, bytes: ByteArray) {
            tx.stage = stage
            tx.reply = CompanionRead(bytes, CompanionProtocol.OK)
            if (stage == GroupStage.SEND) tx.status = GroupSendStatus.UNKNOWN
            if (!write(tx.reply.command)) {
                if (stage == GroupStage.SEND) {
                    tx.status = GroupSendStatus.FAILED
                    restoreGroupScope(tx, "Schreibvorgang konnte nicht gestartet werden.")
                } else {
                    finishGroup(tx, "Scope-Befehl konnte nicht gestartet werden.", uncertain = true)
                }
                return
            }
            timeout = Runnable {
                finishGroup(tx, "Zeitüberschreitung bei der Companion-Antwort.", uncertain = true)
            }.also { handler.postDelayed(it, 5_000) }
        }

        private fun nextGroupWrite(tx: GroupTransaction, stage: GroupStage, bytes: ByteArray) {
            handler.postDelayed({
                guarded { if (group === tx) writeGroup(tx, stage, bytes) }
            }, 100)
        }

        private fun groupProgress(tx: GroupTransaction) {
            val reply = tx.reply.result ?: return
            if (timeout == null) return
            clearTimeout()
            val accepted = reply.contentEquals(byteArrayOf(CompanionProtocol.OK.toByte()))
            val rejected = reply.size == 2 && reply[0].toInt() == CompanionProtocol.ERROR
            if (!accepted && !rejected) {
                finishGroup(tx, "Ungültige Companion-Antwort.", uncertain = true)
                return
            }
            val rejection = if (rejected) "Companion-Code ${reply[1].toInt() and 0xff}." else null
            try {
                when (tx.stage) {
                    GroupStage.PREPARE -> if (accepted) {
                        if (tx.scope == GroupSend.DEFAULT) history.setGroupScopeDirty(checkNotNull(journalName), false)
                        nextGroupWrite(tx, GroupStage.SEND, tx.command)
                    } else {
                        restoreGroupScope(tx, "Scope abgelehnt. $rejection")
                    }
                    GroupStage.SEND -> {
                        tx.status = if (accepted) GroupSendStatus.ACCEPTED else GroupSendStatus.REJECTED
                        history.updateGroup(tx.id, tx.status)
                        restoreGroupScope(tx, rejection)
                    }
                    GroupStage.RESTORE -> if (accepted) {
                        history.setGroupScopeDirty(checkNotNull(journalName), false)
                        finishGroup(tx, tx.error)
                    } else finishGroup(tx, "Scope konnte nicht zurückgesetzt werden. $rejection", uncertain = true)
                }
            } catch (_: SQLiteException) {
                finishGroup(tx, "Sendevorgang konnte nicht aktualisiert werden.", uncertain = true)
            }
        }

        private fun restoreGroupScope(tx: GroupTransaction, error: String?) {
            tx.error = error
            if (history.groupScopeDirty(checkNotNull(journalName))) {
                nextGroupWrite(tx, GroupStage.RESTORE, GroupSend.restoreScope)
            } else finishGroup(tx, error)
        }

        private fun recordGroupResult(tx: GroupTransaction): Boolean = try {
            history.updateGroup(tx.id, tx.status)
            true
        } catch (_: SQLiteException) {
            false
        }

        private fun finishGroup(tx: GroupTransaction, error: String?, uncertain: Boolean = false) {
            group = null
            clearTimeout()
            val stored = recordGroupResult(tx)
            val message = if (stored) error else "Sendestatus konnte nicht gespeichert werden."
            tx.completed(message)
            if (uncertain) {
                finish("${message.orEmpty()} Companion erneut verbinden.", error = true)
            } else {
                publishCommandState()
                handler.post(resumeMessageSync)
            }
        }

        private fun traceSender() = TraceSender(discoverSession, mtu, when {
            commandChannelUncertain -> TraceWait.Uncertain.message
            mtu < 18 -> TraceWait.Mtu.message
            SystemClock.elapsedRealtime() < traceHoldUntil -> TraceWait.Window.message
            commandBusy() || privateTx != null -> TraceWait.Busy.message
            else -> null
        })

        private fun activeTrace(): TraceRun? =
            mutableTraces.value.lastOrNull()?.takeIf { it.session == discoverSession && it.busy }

        private fun updateTrace(run: TraceRun) {
            mutableTraces.value = mutableTraces.value.map {
                if (it.tag == run.tag && it.session == run.session) run else it
            }
        }

        private fun traceReady(path: TracePath): Boolean =
            transportReady && mutableStatus.value.active && traceSender().unavailable == null &&
                activeTrace() == null && path.hashes.size <= TracePath.maxHops(path.hashBytes, mtu)

        fun sendTrace(session: String, path: TracePath) = guarded {
            if (session != discoverSession || traceSeriesJob != null || !traceReady(path)) return@guarded
            writeTrace(newTrace(path))
        }

        private fun newTrace(path: TracePath, responseTimeoutMs: Long? = null) = TraceRun(
            discoverSession, traceTag++, Random.nextInt().toUInt(), path, System.currentTimeMillis(),
            mutableStatus.value.contacts.resolverFor(checkNotNull(journalName)),
            responseTimeoutMs = responseTimeoutMs,
            companion = journalName,
        )

        private fun writeTrace(prepared: TraceRun) = guarded {
            val run = prepared.copy(startedAtMs = System.currentTimeMillis(), startedElapsedMs = SystemClock.elapsedRealtime())
            val manual = mutableTraces.value.filter { it.responseTimeoutMs == null }
            val command = TraceCommand(run.path, run.tag, run.auth)
            traceCommand = command
            mutableTraces.value = if (run.responseTimeoutMs == null) (manual + run).takeLast(20) else manual + run
            publishCommandState()
            timeout = Runnable {
                finishTraceCommand("Zeitüberschreitung bei der Companion-Bestätigung. Sendestatus unklar.", uncertain = true)
            }.also { handler.postDelayed(it, DiscoverSearches.REPLY_TIMEOUT_MS) }
            if (!write(command.command)) {
                finishTraceCommand("Schreibvorgang konnte nicht gestartet werden.")
            }
        }

        private fun traceProgress(command: TraceCommand) {
            val frame = command.result ?: return
            val run = activeTrace() ?: return
            val estimate = TraceCommand.estimateMs(frame)
            if (estimate == null) {
                val error = frame.getOrNull(1)?.toInt()?.and(0xff)
                when {
                    frame[0].toInt() == CompanionProtocol.ERROR && frame.size == 2 ->
                        finishTraceCommand("Companion hat TRACE abgelehnt (Code $error).")
                    frame[0].toInt() == CompanionProtocol.DISABLED && frame.size == 1 ->
                        finishTraceCommand("TRACE ist auf dem Companion deaktiviert.")
                    else -> finishTraceCommand("Ungültige TRACE-Sendebestätigung.", uncertain = true)
                }
                return
            }

            clearTimeout()
            traceCommand = null
            val now = SystemClock.elapsedRealtime()
            val firmwareWait = (estimate + 2_000).coerceIn(5_000, 10 * 60_000)
            val accepted = run.copy(accepted = true, firmwareWindowEndMs = now + firmwareWait)
            if (cancelledTrace == run.tag) {
                cancelledTrace = null
                holdTraceUntil(accepted.firmwareWindowEndMs)
                updateTrace(accepted.copy(phase = TracePhase.CANCELLED, response = null, responseMs = null))
            } else if (run.response != null) {
                updateTrace(accepted.copy(phase = TracePhase.ANSWERED))
            } else {
                val wait = run.responseTimeoutMs ?: firmwareWait
                traceDeadline = now + wait
                updateTrace(accepted.copy(phase = TracePhase.LISTENING))
                traceTimer = Runnable { timeoutTrace(run.tag) }.also { handler.postDelayed(it, wait) }
            }
            publishCommandState()
            handler.post(resumeMessageSync)
        }

        private fun finishTraceCommand(message: String, uncertain: Boolean = false) {
            clearTimeout()
            traceCommand = null
            activeTrace()?.let { run ->
                updateTrace(run.copy(
                    phase = when {
                        cancelledTrace == run.tag -> TracePhase.CANCELLED
                        run.response != null -> TracePhase.ANSWERED
                        else -> TracePhase.FAILED
                    },
                    message = message,
                ))
            }
            cancelledTrace = null
            if (uncertain) commandChannelUncertain = true
            val contacts = mutableStatus.value.contacts
            publishCommandState(if (uncertain) contacts.copy(
                canRefresh = false, error = "Companion-Befehlsstatus unklar. Erneut verbinden.",
            ) else contacts)
            handler.post(resumeMessageSync)
        }

        private fun receiveTrace(frame: ByteArray) {
            val response = TraceResponse.decode(frame) ?: return
            val run = mutableTraces.value.lastOrNull {
                it.session == discoverSession && it.tag == response.tag
            } ?: return
            if (cancelledTrace == run.tag || run.response != null || !run.matches(response)) return
            val now = SystemClock.elapsedRealtime()
            val answered = run.copy(response = response, responseMs = now - run.startedElapsedMs)
            when (run.phase) {
                TracePhase.CONFIRMING -> updateTrace(answered)
                TracePhase.LISTENING -> {
                    val result = answered.listeningAnswer(now, traceDeadline) ?: return timeoutTrace(run.tag)
                    clearTraceTimer()
                    updateTrace(result)
                }
                TracePhase.TIMED_OUT -> if (run.responseTimeoutMs == null) {
                    updateTrace(answered.copy(phase = TracePhase.ANSWERED, late = true))
                }
                else -> Unit
            }
        }

        private fun clearTraceTimer() {
            traceTimer?.let(handler::removeCallbacks)
            traceTimer = null
        }

        private fun timeoutTrace(tag: UInt) {
            clearTraceTimer()
            val run = activeTrace()?.takeIf { it.tag == tag } ?: return
            if (run.responseTimeoutMs != null) holdTraceUntil(run.firmwareWindowEndMs)
            updateTrace(run.copy(phase = TracePhase.TIMED_OUT))
        }

        private fun holdTraceUntil(elapsed: Long) {
            val wait = elapsed - SystemClock.elapsedRealtime()
            if (wait <= 0) return
            traceHoldUntil = elapsed
            traceGuard?.let(handler::removeCallbacks)
            traceGuard = Runnable {
                traceGuard = null
                if (current === this) publishCommandState()
            }.also { handler.postDelayed(it, wait) }
            publishCommandState()
        }

        private fun abandonTrace(run: TraceRun, message: String): TraceRun {
            val cancelled = run.copy(phase = TracePhase.CANCELLED, message = message, response = null, responseMs = null)
            if (activeTrace()?.tag != run.tag) return cancelled
            if (traceCommand != null) {
                // Drain the serialized write and reply before another command can start.
                cancelledTrace = run.tag
            } else {
                clearTraceTimer()
                holdTraceUntil(run.firmwareWindowEndMs)
                updateTrace(cancelled)
            }
            return cancelled
        }

        fun startTraceSeries(session: String, route: TraceRoute, name: String?, options: TraceSeriesOptions) = guarded {
            val identity = journalName ?: return@guarded
            val path = route.path ?: return@guarded
            if (session != discoverSession || traceSeriesJob != null || !transportReady ||
                commandChannelUncertain || activeTrace() != null || path.hashes.size > TracePath.maxHops(path.hashBytes, mtu)
            ) return@guarded
            traceDisconnect = null
            mutableTraceSeries.value = TraceSeriesProgress(identity, options.count)
            traceSeriesJob = CoroutineScope(setupDispatcher).launch(start = CoroutineStart.UNDISPATCHED) {
                runTraceSeries(identity, route, path, name, options)
            }
        }

        fun cancelTraceSeries() {
            val job = traceSeriesJob ?: return
            val message = "Messreihe abgebrochen."
            mutableTraceSeries.value = mutableTraceSeries.value?.copy(message = message)
            activeTrace()?.takeIf { it.responseTimeoutMs != null }?.let { abandonTrace(it, message) }
            job.cancel(CancellationException(message))
        }

        private suspend fun runTraceSeries(
            identity: String, route: TraceRoute, path: TracePath, name: String?, options: TraceSeriesOptions,
        ) {
            val store = history.traceHistory
            val startedAt = System.currentTimeMillis()
            var series: Long? = null
            var number = 0
            var pendingRun: TraceRun? = null
            var status = TraceSeriesStatus.COMPLETED
            var message: String? = null
            try {
                val device = traceRadio
                withContext(NonCancellable) {
                    series = withContext(Dispatchers.IO) {
                        store.beginSeries(identity, name, route, options, startedAt, device)
                    }
                }
                val id = checkNotNull(series)
                mutableTraceSeries.value = mutableTraceSeries.value?.copy(seriesId = id)
                awaitTraceReady(path)
                traceRadioRead = device
                val read = CompletableDeferred<Unit>()
                manage(discoverSession, CompanionAction.ReadTraceRadio) { read.complete(Unit) }
                read.await()
                val radio = traceRadioRead
                withContext(Dispatchers.IO) { store.saveRadio(id, radio) }
                for (index in 1..options.count) {
                    awaitTraceReady(path)
                    val prepared = newTrace(path, options.timeoutSeconds * 1_000L)
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) { store.beginMeasurement(id, index, prepared) }
                        number = index
                        pendingRun = prepared
                    }
                    awaitTraceReady(path)
                    mutableTraceSeries.value = TraceSeriesProgress(identity, options.count, number, seriesId = id)
                    writeTrace(prepared)
                    val first = awaitTraceChange(prepared) { it.phase != TracePhase.CONFIRMING }
                    if (first.busy) withContext(Dispatchers.IO) { store.saveMeasurement(id, index, first) }
                    val result = if (first.busy) awaitTraceChange(prepared) { !it.busy } else first
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) { store.saveMeasurement(id, index, result) }
                        pendingRun = null
                    }
                    if (commandChannelUncertain || !TraceSchedule.continuesAfter(result.phase)) {
                        status = TraceSeriesStatus.FAILED
                        message = result.message ?: "Companion-Befehlsstatus unklar. Erneut verbinden."
                        break
                    }
                    if (index < options.count) {
                        delay(TraceSchedule.nextStartMs(result.startedElapsedMs, options.intervalSeconds * 1_000L,
                            result.phase, result.firmwareWindowEndMs) - SystemClock.elapsedRealtime())
                    }
                }
            } catch (error: CancellationException) {
                status = if (traceDisconnect == null) TraceSeriesStatus.ABORTED else TraceSeriesStatus.DISCONNECTED
                message = traceDisconnect ?: error.message ?: "Messreihe abgebrochen."
            } catch (error: IllegalStateException) {
                status = TraceSeriesStatus.FAILED
                message = error.message
            } catch (_: SQLiteException) {
                status = TraceSeriesStatus.FAILED
                message = "TRACE-Messreihe konnte nicht gespeichert werden."
            } finally {
                try {
                    withContext(NonCancellable) {
                        val pending = pendingRun?.let { prepared ->
                            val latest = mutableTraces.value.lastOrNull {
                                it.session == prepared.session && it.tag == prepared.tag
                            }
                            if (latest != null && !latest.busy) latest
                            else {
                                val stopped = abandonTrace(latest ?: prepared, message ?: "Messreihe unterbrochen.")
                                if (cancelledTrace == stopped.tag && current === this@Session) {
                                    val settled = awaitTraceChange(stopped) { !it.busy }
                                    stopped.copy(accepted = settled.accepted)
                                } else stopped
                            }
                        }
                        series?.let { id ->
                            withContext(Dispatchers.IO) {
                                pending?.let { store.saveMeasurement(id, number, it) }
                                store.finishSeries(id, status, message)
                            }
                        }
                    }
                } catch (_: SQLiteException) {
                    message = "TRACE-Messreihe konnte nicht gespeichert werden."
                } finally {
                    traceSeriesJob = null
                    mutableTraceSeries.value = TraceSeriesProgress(identity, options.count, number, false, message, series)
                }
            }
        }

        private suspend fun awaitTraceReady(path: TracePath) {
            coroutineContext.ensureActive()
            mutableStatus.first {
                check(current === this && !commandChannelUncertain) { "Companion-Befehlsstatus unklar. Erneut verbinden." }
                traceReady(path)
            }
        }

        private suspend fun awaitTraceChange(run: TraceRun, predicate: (TraceRun) -> Boolean): TraceRun =
            mutableTraces.first { runs -> runs.lastOrNull()?.let {
                it.tag == run.tag && it.session == run.session && predicate(it)
            } == true }.last()

        private fun discoverUnavailable(): String? = when {
            commandChannelUncertain -> "Companion-Befehlsstatus unklar. Für DISCOVER erneut verbinden."
            management != null || setupActive || pendingRepeaterCli != null -> DiscoverWait.Command.message
            group != null -> DiscoverWait.Group.message
            privateCommand != null -> DiscoverWait.Private.message
            privatePathQuery != null -> DiscoverWait.Path.message
            traceCommand != null -> DiscoverWait.Trace.message
            discoverDisabled != null -> discoverDisabled
            firmwareVersion == null -> "Companion-Protokollversion für DISCOVER fehlt."
            (firmwareVersion ?: 0) < CompanionProtocol.DISCOVER_MIN_VERSION ->
                "DISCOVER benötigt Companion-Protokollversion 8 oder höher (aktuell $firmwareVersion)."
            mtu < CompanionProtocol.DISCOVER_MIN_MTU ->
                "DISCOVER benötigt BLE-MTU ≥ ${CompanionProtocol.DISCOVER_MIN_MTU} (aktuell $mtu)."
            contactTransfer != null -> DiscoverWait.Contacts.message
            channelQuery != null -> DiscoverWait.Channels.message
            telemetryQuery != null -> DiscoverWait.Telemetry.message
            messageSync != null -> DiscoverWait.Messages.message
            else -> null
        }

        fun sendDiscover() = guarded {
            if (!transportReady) return@guarded
            val contacts = mutableStatus.value.contacts
            val journalName = journalName ?: return@guarded
            if (contacts.journalName == null || discoverUnavailable() != null) return@guarded
            val run = searches.start(
                discoverSession, System.currentTimeMillis(), SystemClock.elapsedRealtime(), contacts.resolverFor(journalName), journalName,
            ) ?: return@guarded
            handler.removeCallbacks(discoverCooldownTimer)
            discoverCooldownTimer.run()
            discoverReply = DiscoverCommandReply()
            publishCommandState()
            timeout = Runnable {
                failDiscover("Zeitüberschreitung bei der Companion-Bestätigung.", uncertain = true)
            }.also { handler.postDelayed(it, DiscoverSearches.REPLY_TIMEOUT_MS) }
            if (!write(CompanionProtocol.encodeDiscover(run.tag))) {
                failDiscover("Schreibvorgang konnte nicht gestartet werden.")
            }
        }

        private fun discoverProgress(transaction: DiscoverCommandReply) {
            when (val result = transaction.result) {
                DiscoverReply.Accepted -> {
                    clearTimeout()
                    discoverReply = null
                    searches.accept(SystemClock.elapsedRealtime())
                    timeout = Runnable {
                        clearTimeout()
                        searches.complete()
                        publishCommandState()
                        startMessageSync()
                    }.also { handler.postDelayed(it, DiscoverSearches.LISTEN_MS) }
                }
                is DiscoverReply.Rejected -> {
                    if (result.unsupported) discoverDisabled = result.message
                    failDiscover(result.message)
                }
                DiscoverReply.Malformed -> failDiscover("Ungültige Companion-Antwort.", uncertain = true)
                null -> Unit
            }
        }

        private fun failDiscover(message: String, uncertain: Boolean = false) {
            clearTimeout()
            discoverReply = null
            if (uncertain) commandChannelUncertain = true
            searches.fail(message)
            val contacts = mutableStatus.value.contacts
            publishCommandState(if (uncertain) contacts.copy(
                canRefresh = false, error = "Companion-Befehlsstatus unklar. Erneut verbinden.",
            ) else contacts)
            handler.post(resumeMessageSync)
        }

        private fun send(command: Command) {
            pending = PendingReply(command, mtu)
            val pairing = if (!isTcp && command == Command.APP_START) " · ggf. BLE-PIN bestätigen" else ""
            waitFor("$command$pairing …", if (!isTcp && command == Command.APP_START) 60_000 else 10_000)
            if (!write(command.encode())) finish("$command konnte nicht gesendet werden.", error = true)
        }

        private fun write(bytes: ByteArray): Boolean {
            tcpTransport?.let { return it.write(bytes) }
            return gatt?.writeRequest(rx, bytes) ?: false
        }

        private fun waitFor(message: String, millis: Long) {
            clearTimeout()
            mutableStatus.value = ConnectionStatus(message, active = true, tcp = isTcp)
            timeout = Runnable { finish("Zeitüberschreitung bei „$message“", error = true, retry = true) }
                .also { handler.postDelayed(it, millis) }
        }

        private fun clearTimeout() {
            timeout?.let(handler::removeCallbacks)
            timeout = null
        }

        private inline fun guarded(action: () -> Unit) {
            if (current !== this) return
            try {
                action()
            } catch (_: SecurityException) {
                finish("Bluetooth-Berechtigung fehlt.", error = true)
            } catch (_: IllegalStateException) {
                finish("Companion-Verbindung ist nicht mehr verfügbar.", error = true, retry = true)
            }
        }

        private fun transportClosed(message: String, error: Boolean, retry: Boolean) {
            val tx = management
            if (tx?.action == CompanionAction.Reboot && tx.reply?.writeAcknowledged == true && retry) {
                management = null
                finish("Verbindung nach Neustartbefehl getrennt.", retry = true)
                tx.completed(Result.success(null))
            } else {
                finish(message, error, retry)
            }
        }

        fun finish(message: String, error: Boolean = false, retry: Boolean = false) {
            if (current !== this) return
            current = null
            tcpTransport?.close()
            tcpTransport = null
            handler.removeCallbacks(publishRepeaters)
            mutableLiveRepeaters.value = null
            mutableGroupSender.value = null
            mutablePrivateSender.value = null
            finishRoomLogin()
            mutableRoomMemberships.value = emptyMap()
            mutableRepeaterAdmin.value = emptyMap()
            mutablePrivatePath.value = null
            handler.removeCallbacks(refreshPrivatePath)
            clearPrivateCommand()
            privateTx?.let { tx ->
                tx.timer?.let(handler::removeCallbacks)
                val status = when {
                    tx.retry.acknowledged -> PrivateSendStatus.ACKNOWLEDGED
                    tx.status == PrivateSendStatus.WAITING -> PrivateSendStatus.FAILED
                    else -> PrivateSendStatus.UNKNOWN
                }
                runCatching { history.updatePrivate(tx.id, status) }
            }
            privateTx = null
            group?.let { tx ->
                recordGroupResult(tx)
                tx.completed(message)
            }
            group = null
            management?.let { tx ->
                val reason = when {
                    tx.discoverPath?.original != null ->
                        "Verbindung getrennt. Pfad unbestätigt. Nach dem Verbinden erneut abrufen, um den Pfad zu prüfen."
                    tx.discoverWriteAccepted -> "Companion-OK erhalten. Verbindung vor Abschluss der Speicherprüfung getrennt."
                    else -> "Verbindung getrennt. Ausführung des Companion-Befehls unbestätigt."
                }
                tx.completed(Result.failure(IllegalStateException(reason)))
            }
            management = null
            finishRepeaterCli(Result.failure(IllegalStateException(
                "Verbindung getrennt. Ausführung des Repeater-Befehls unbestätigt.",
            )))
            if (setupActive) {
                setupExchange?.result?.completeExceptionally(IllegalStateException("Verbindung beim Setup getrennt. Ausführung unbestätigt."))
                completeContactTransfer(ContactListResult.Failed("Verbindung bei der Kontaktabfrage getrennt."))
            }
            contactCompletion = null
            handler.removeCallbacks(pollTelemetry)
            handler.removeCallbacks(resumeMessageSync)
            clearTimeout()
            searches.disconnect(discoverSession, message)
            clearTraceTimer()
            traceGuard?.let(handler::removeCallbacks)
            traceDisconnect = message
            traceSeriesJob?.cancel(CancellationException(message))
            activeTrace()?.let { run ->
                updateTrace(run.copy(
                    phase = if (run.response == null) TracePhase.DISCONNECTED else TracePhase.ANSWERED,
                    message = message,
                ))
            }
            writer.close()
            previousWriter = writer.completion
            channelCatalog = null
            gatt?.let {
                runCatching { it.disconnect() }
                runCatching { it.close() }
            }
            gatt = null
            val state = mutableStatus.value
            val syncError = if (state.syncingMessages || (state.contacts.journalName != null && syncQueue.waiting)) {
                "Nachrichtenabgleich unterbrochen. Beim nächsten Verbinden wird die restliche Warteschlange abgerufen."
            } else state.messageSyncError
            if (retry && !setupActive && connectedOnce && (!isTcp || tcpAutoReconnect.value)) {
                val delaySeconds = retryDelaySeconds
                retryDelaySeconds = (delaySeconds * 2).coerceAtMost(30)
                mutableStatus.value = ConnectionStatus(
                    "Verbindung zu ${target.name} unterbrochen · neuer Versuch in ${delaySeconds} s",
                    active = true,
                    messageSyncError = syncError,
                    tcp = isTcp,
                )
                handler.postDelayed(reconnect, delaySeconds * 1_000)
            } else {
                mutableStatus.value = ConnectionStatus(message, error = error, messageSyncError = syncError, tcp = isTcp)
                stopReceiving()
            }
        }
    }
}
