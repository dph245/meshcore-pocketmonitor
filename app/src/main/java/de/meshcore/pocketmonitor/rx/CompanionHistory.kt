package de.meshcore.pocketmonitor.rx

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import de.meshcore.pocketmonitor.protocol.GroupSendStatus
import de.meshcore.pocketmonitor.protocol.PrivateSendRoute
import de.meshcore.pocketmonitor.protocol.PrivateSendStatus
import de.meshcore.pocketmonitor.protocol.ChannelDecoding
import de.meshcore.pocketmonitor.protocol.ChannelQuery
import de.meshcore.pocketmonitor.protocol.ChannelSlot
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.MessageAddress
import de.meshcore.pocketmonitor.protocol.QueuedMessage
import de.meshcore.pocketmonitor.protocol.splitChannelText
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.CompanionProtocol
import de.meshcore.pocketmonitor.protocol.MeshPayload
import de.meshcore.pocketmonitor.protocol.MeshHeader
import de.meshcore.pocketmonitor.protocol.PacketType
import de.meshcore.pocketmonitor.ui.ChannelMessage
import de.meshcore.pocketmonitor.ui.channelClock
import de.meshcore.pocketmonitor.ui.decodeRadioRow
import de.meshcore.pocketmonitor.ui.scopeLabel
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal data class KnownCompanion(val id: String, val name: String)
internal data class HistoryChannel(
    val identity: String, val name: String, val slot: Int?, val lastIncoming: Long? = null,
)
internal data class HistoryPage<T>(
    val rows: List<T>, val hasOlder: Boolean, val unreadThrough: Long? = null, val olderPages: Long = 0,
)
internal data class MessageCursor(val time: Long, val id: Long)
internal data class Received(val ordinal: Long, val frame: RxFrame)
internal data class DecodedMessage(
    val payload: MeshPayload.GroupText,
    val comparison: String,
)
internal data class HistoryCleanup(val deletedMessages: Int, val compacted: Boolean)

internal const val PRIVATE_ID_PREFIX = "pm:"
internal const val UNKNOWN_ROOM_ID_PREFIX = "room:prefix:"
private const val ROOM_TX_PREFIX = "tx:room:"
private const val ROOM_SENDER_LABEL = "Absenderpräfix "

internal const val LIVE_PAGE_SIZE = 500
internal const val CHAT_PAGE_SIZE = 200
internal const val DEFAULT_HISTORY_AGE_DAYS = 30
internal const val HISTORY_DAY_MS = 86_400_000L
internal const val HISTORY_AGE_MS = DEFAULT_HISTORY_AGE_DAYS * HISTORY_DAY_MS
internal const val RADIO_RETENTION_DAYS_KEY = "radio_retention_days"
internal val radioRetentionRange = 1..DEFAULT_HISTORY_AGE_DAYS

internal class CompanionHistory(private val helper: HistoryDatabase) {
    // Retain only the last requested count. Publish a pending entry before reading SQLite
    // so a concurrent commit can invalidate it without waiting for the count.
    private data class PageCount(
        val companion: String, val channel: String, val before: MessageCursor?,
        val localOrder: Boolean, val limit: Int,
    ) {
        // Excluded from key equality. Invalidation detaches this object even during a count.
        @Volatile var pages: Long? = null
    }
    private val pageCount = AtomicReference<PageCount?>()
    private val pageCountQueries = AtomicLong()
    val pageCountQueryCount: Long get() = pageCountQueries.get()

    private inline fun invalidateCount(companion: String, affected: (String) -> Boolean) {
        val cached = pageCount.get() ?: return
        if (cached.companion == companion && affected(cached.channel)) pageCount.compareAndSet(cached, null)
    }

    private fun messagesRemoved() {
        pageCount.set(null)
        changes.incrementAndGet()
    }

    private val changes = AtomicLong()
    private val configChanges = AtomicLong()
    val configRevision: Long get() = configChanges.get()
    val revision: Long get() = changes.get()
    private val db: SQLiteDatabase get() = helper.writableDatabase

    val traceHistory = TraceHistory(helper)

    fun databaseSizeBytes(): Long {
        val path = db.path
        return File(path).length() + File("$path-wal").length() + File("$path-shm").length()
    }

    fun deleteMessagesBefore(cutoff: Long): HistoryCleanup {
        val database = db
        val deleted = database.inTransaction {
            var count = 0
            var afterId = 0L
            while (true) {
                val ids = database.rawQuery("""
                    SELECT message.id FROM message
                    LEFT JOIN group_send ON group_send.message_id = message.id
                    LEFT JOIN private_send ON private_send.message_id = message.id
                    WHERE message.id > ? AND coalesce(group_send.created_at, private_send.created_at,
                        (SELECT max(received_at) FROM rx WHERE rx.message_id = message.id)) < CAST(? AS INTEGER)
                    ORDER BY message.id LIMIT 500
                """, arrayOf(afterId.toString(), cutoff.toString())).use { cursor -> cursor.collect { getLong(0) } }
                if (ids.isEmpty()) break
                val args = ids.map(Long::toString).toTypedArray()
                val messages = "SELECT id FROM message WHERE id IN (${ids.joinToString(",") { "?" }})"
                discardMessageLinks(database, messages, args)
                count += database.delete("message", "id IN ($messages)", args)
                afterId = ids.last()
            }
            count
        }
        if (deleted > 0) messagesRemoved()

        val compacted = try {
            database.execSQL("VACUUM")
            database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use {
                it.moveToFirst() && it.getInt(0) == 0
            }
        } catch (_: SQLiteException) {
            false
        }
        return HistoryCleanup(deleted, compacted)
    }

    fun exportDatabase(context: Context, file: File) {
        HistoryDatabase(context, file.path).use { snapshot ->
            snapshot.setWriteAheadLoggingEnabled(false)
            HistoryBackup.snapshot(db, snapshot.writableDatabase)
        }
    }

    fun validateDatabase(file: File) {
        HistoryBackup.open(file).use { HistoryBackup.validate(it, db.version) }
    }

    @Synchronized
    fun restoreDatabase(file: File, restoreId: String, restorePreferences: () -> Unit) {
        val database = db
        HistoryBackup.open(file).use { source ->
            HistoryBackup.replace(database, source) {
                database.execSQL("UPDATE private_send SET status = 'UNKNOWN' WHERE status IN ('WAITING', 'ACCEPTED')")
                TraceHistory.interruptRunning(database)
                database.delete("backup_state", null, null)
                database.execSQL("INSERT INTO backup_state VALUES (?)", arrayOf(restoreId))
                restorePreferences()
            }
        }
        pageCount.set(null)
        traceHistory.restored()
        configChanges.incrementAndGet()
        changes.incrementAndGet()
    }

    fun restoreCommitted(id: String): Boolean =
        db.rawQuery("SELECT 1 FROM backup_state WHERE restore_id = ?", arrayOf(id)).use { it.moveToFirst() }

    fun register(id: String, name: String, time: Long) {
        val database = db
        database.inTransaction { register(database, id, name, time) }
        changes.incrementAndGet()
    }

    fun knownCompanions(): List<KnownCompanion> =
        db.rawQuery("SELECT id, name FROM companion WHERE last_seen <> -1 ORDER BY last_seen DESC, id", null)
            .use { cursor -> cursor.collect { KnownCompanion(getString(0), getString(1)) } }

    fun configure(companion: String, slots: List<ChannelSlot>, complete: Boolean) {
        val database = db
        database.inTransaction {
            if (complete) database.execSQL("UPDATE channel SET slot = NULL WHERE companion = ?", arrayOf(companion))
            for (slot in slots.distinctBy { it.channel.identity }) {
                val channel = HistoryChannel(slot.channel.identity, slot.channel.name, slot.index.takeIf { complete })
                insertChannel(database, companion, channel)
                if (complete) {
                    database.execSQL(
                        "UPDATE channel SET name = ?, slot = ? WHERE companion = ? AND identity = ?",
                        arrayOf<Any?>(channel.name, channel.slot, companion, channel.identity),
                    )
                }
            }
            if (complete) database.execSQL("""
                DELETE FROM channel WHERE companion = ? AND slot IS NULL AND NOT EXISTS (
                    SELECT 1 FROM message WHERE message.companion = channel.companion AND message.channel = channel.identity
                )
            """, arrayOf(companion))
        }
        configChanges.incrementAndGet()
        changes.incrementAndGet()
    }

    fun channels(
        companion: String, currentOnly: Boolean = false, private: Boolean = false, rooms: Boolean = false,
    ): List<HistoryChannel> {
        val visible = if (currentOnly) "slot IS NOT NULL" else """
            (slot IS NOT NULL OR EXISTS (
                SELECT 1 FROM message WHERE message.companion = channel.companion AND message.channel = channel.identity
            ))
        """
        val lastIncoming = if (currentOnly) "NULL" else """
            (SELECT id FROM message WHERE message.companion = channel.companion
              AND message.channel = channel.identity AND substr(comparison, 1, 3) <> 'tx:'
              ORDER BY id DESC LIMIT 1)
        """
        val roomFilter = roomConversation("channel.companion", "channel.identity")
        val category = when {
            rooms -> roomFilter
            private -> "identity LIKE '${PRIVATE_ID_PREFIX}%' AND NOT ($roomFilter) AND " +
                visibleConversation("channel.companion", "channel.identity")
            else -> channelConversation("identity")
        }
        return db.rawQuery("""
            SELECT identity, name, slot, $lastIncoming FROM channel WHERE companion = ? AND $visible
                AND $category
            ORDER BY slot IS NULL, slot, name, identity
        """, arrayOf(companion)).use { cursor ->
            cursor.collect {
                HistoryChannel(getString(0), getString(1), if (isNull(2)) null else getInt(2),
                    if (isNull(3)) null else getLong(3))
            }
        }
    }

    fun deleteArchivedChannel(companion: String, identity: String): Boolean {
        if (identity.startsWith(PRIVATE_ID_PREFIX) || identity.startsWith(UNKNOWN_ROOM_ID_PREFIX)) return false
        val database = db
        val args = arrayOf(companion, identity)
        val deleted = database.inTransaction {
            val archived = database.rawQuery(
                "SELECT 1 FROM channel WHERE companion = ? AND identity = ? AND slot IS NULL", args,
            ).use { it.moveToFirst() }
            if (!archived) return@inTransaction false
            val messages = "SELECT id FROM message WHERE companion = ? AND channel = ?"
            discardMessageLinks(database, messages, args)
            database.delete("message", "companion = ? AND channel = ?", args)
            database.delete("group_scope", "companion = ? AND channel = ?", args)
            database.delete("channel", "companion = ? AND identity = ?", args)
            true
        }
        if (deleted) {
            invalidateCount(companion) { it == identity }
            changes.incrementAndGet()
        }
        return deleted
    }

    private fun discardMessageLinks(database: SQLiteDatabase, messages: String, args: Array<String>) {
        // Keep the original journal frames and exclude them from later backfills.
        database.execSQL(
            "UPDATE rx SET message_id = NULL, message_discarded = 1 WHERE message_id IN ($messages)",
            args,
        )
        database.execSQL("""
            UPDATE rx SET message_discarded = 1 WHERE id IN (
                SELECT rx_id FROM group_repeat WHERE send_id IN ($messages)
            )
        """, args)
    }

    fun beginGroup(companion: String, channel: HistoryChannel, text: String, now: Long, scope: String,
                   digest: (Long) -> String?): Pair<Long, Long> {
        val database = db
        val group = GroupHistory(database)
        val send = database.inTransaction {
            insertChannel(database, companion, channel)
            val wireTime = group.wireTime(companion, now)
            group.begin(companion, channel, text, now, wireTime, scope, digest(wireTime)) to wireTime
        }
        invalidateCount(companion) { it == channel.identity }
        changes.incrementAndGet()
        return send
    }

    fun updateGroup(id: Long, status: GroupSendStatus) {
        GroupHistory(db).update(id, status)
        changes.incrementAndGet()
    }

    fun beginPrivate(
        companion: String, contact: CompanionContact, text: String, now: Long, roomClock: Long? = null,
    ): Pair<Long, Long> {
        val database = db
        val send = database.inTransaction {
            val channel = HistoryChannel(PRIVATE_ID_PREFIX + contact.publicKey,
                contact.name.ifBlank { contact.publicKey.take(12) }, null)
            val wireTime = if (roomClock == null) GroupHistory(database).wireTime(companion, now) else {
                // Room servers treat equal timestamps as retries. Keep their clock separate from phone time.
                val previous = database.rawQuery(
                    """SELECT MAX(CAST(substr(comparison, ${ROOM_TX_PREFIX.length + 1}) AS INTEGER)) FROM message
                       WHERE companion = ? AND channel = ? AND comparison LIKE '${ROOM_TX_PREFIX}%'""",
                    arrayOf(companion, channel.identity),
                ).use {
                    check(it.moveToFirst())
                    it.getLong(0)
                }
                maxOf(roomClock, previous) + 1
            }
            if (roomClock != null) require(wireTime in 0..UInt.MAX_VALUE.toLong())
            insertChannel(database, companion, channel)
            val id = database.insertOrThrow("message", null, ContentValues().apply {
                put("companion", companion)
                put("channel", channel.identity)
                put("comparison", if (roomClock == null) "tx:${java.util.UUID.randomUUID()}" else "$ROOM_TX_PREFIX$wireTime")
                put("sent_at", now / 1000)
                put("body", text)
            })
            database.execSQL("INSERT INTO private_send (message_id, created_at, status, attempts) VALUES (?, ?, ?, 0)",
                arrayOf<Any>(id, now, PrivateSendStatus.WAITING.name))
            if (roomClock == null) database.execSQL(
                "UPDATE companion SET group_wire_time = ? WHERE id = ?", arrayOf<Any>(wireTime, companion),
            )
            id to wireTime
        }
        invalidateCount(companion) { it == PRIVATE_ID_PREFIX + contact.publicKey }
        changes.incrementAndGet()
        return send
    }

    fun updatePrivate(id: Long, status: PrivateSendStatus) {
        db.execSQL("UPDATE private_send SET status = ? WHERE message_id = ?", arrayOf<Any>(status.name, id))
        changes.incrementAndGet()
    }

    fun recordPrivateAttempt(id: Long, attempts: Int, route: PrivateSendRoute) {
        db.execSQL("UPDATE private_send SET status = ?, attempts = ?, last_route = ? WHERE message_id = ?",
            arrayOf<Any>(PrivateSendStatus.ACCEPTED.name, attempts, route.name, id))
        changes.incrementAndGet()
    }

    fun groupScope(companion: String, channel: String) = GroupHistory(db).scope(companion, channel)

    fun groupScopeDirty(companion: String): Boolean =
        db.rawQuery("SELECT group_scope_dirty FROM companion WHERE id = ?", arrayOf(companion))
            .use { it.moveToFirst() && it.getInt(0) != 0 }

    fun setGroupScopeDirty(companion: String, dirty: Boolean) {
        db.execSQL("UPDATE companion SET group_scope_dirty = ? WHERE id = ?",
            arrayOf<Any>(if (dirty) 1 else 0, companion))
    }

    fun groupRepeats(id: Long) = GroupHistory(db).repeats(id)

    fun groupReceptionPaths(companion: String, messageId: Long) = GroupHistory(db).receptionPaths(companion, messageId)

    fun saveGroupRepeaters(companion: String, contacts: List<CompanionContact>) =
        GroupHistory(db).saveRepeaters(companion, contacts)

    fun saveContactTypes(companion: String, contacts: List<CompanionContact>) {
        val database = db
        database.inTransaction {
            database.compileStatement("INSERT OR REPLACE INTO contact_type VALUES (?, ?, ?)").use { insert ->
                insert.bindString(1, companion)
                for (contact in contacts) {
                    insert.bindString(2, contact.publicKey)
                    insert.bindLong(3, contact.type.toLong())
                    insert.executeInsert()
                }
            }
        }
        changes.incrementAndGet()
    }

    fun groupRepeaterNames(companion: String) = GroupHistory(db).repeaterNames(companion)

    fun append(companion: String, session: String, frames: List<Received>, decoding: ChannelDecoding) {
        val decoded = frames.map { decodeMessage(it.frame, decoding) }
        val database = db
        val inserted = database.inTransaction {
            insertBatch(database, companion, session, frames, decoded, trackRepeats = true)
        }
        if (inserted) {
            invalidateCount(companion) { channel -> decoded.any { it?.payload?.channelIdentity == channel } }
            changes.incrementAndGet()
        }
    }

    fun appendQueued(companion: String, session: String, item: Received, slots: List<ChannelSlot>,
                     contactsByPrefix: Map<String, List<CompanionContact>>, decodeText: Boolean = true) {
        if (!item.frame.isJournalable()) return
        val database = db
        var linkedChannel: String? = null
        val queued = if (decodeText) QueuedMessage.decode(item.frame.bytes) else null
        val inserted = database.inTransaction {
            insertBatch(database, companion, session, listOf(item), listOf(null)) { id ->
                if (queued != null) linkedChannel = linkQueued(database, companion, id, queued, slots, contactsByPrefix)
            }
        }
        if (inserted) {
            invalidateCount(companion) { it == linkedChannel }
            changes.incrementAndGet()
        }
    }

    fun pendingRadio(companion: String, after: Long, through: Long): List<RxRow> =
        db.rawQuery("""
            SELECT id, received_at, frame FROM rx
            WHERE companion = ? AND code = ${CompanionProtocol.RF_LOG} AND id > ? AND id <= ? AND message_id IS NULL
                AND message_discarded = 0
                AND NOT EXISTS (SELECT 1 FROM group_repeat WHERE rx_id = rx.id)
            ORDER BY id LIMIT 128
        """, arrayOf(companion, after.toString(), through.toString())).use { it.collect(::readRx) }

    fun newestId(companion: String): Long =
        db.rawQuery("SELECT id FROM rx WHERE companion = ? ORDER BY id DESC LIMIT 1", arrayOf(companion))
            .use { if (it.moveToFirst()) it.getLong(0) else 0 }

    fun linkDecoded(companion: String, decoded: List<Pair<Long, DecodedMessage>>) {
        if (decoded.isEmpty()) return
        val database = db
        database.inTransaction {
            for ((id, message) in decoded) link(database, companion, id, message)
        }
        invalidateCount(companion) { channel -> decoded.any { it.second.payload.channelIdentity == channel } }
        changes.incrementAndGet()
    }

    fun journal(companion: String, previous: JournalSnapshot?, before: Long?, error: String?): JournalSnapshot {
        val revision = revision
        if (previous?.fileName == companion && previous.before == before &&
            previous.revision == revision && previous.error == error
        ) return previous
        val database = db
        val raw = radioPage(database, companion, before, false)
        val radio = radioPage(database, companion, before, true)
        val count = database.rawQuery("SELECT rx_count FROM companion WHERE id = ?", arrayOf(companion))
            .use { if (it.moveToFirst()) it.getLong(0) else 0 }
        return JournalSnapshot(companion, count, raw.rows, radio.rows, error, raw.hasOlder, radio.hasOlder, revision, before)
    }

    fun unreadConversations(): Map<String, Set<String>> = unreadSnapshot().first

    fun unreadSnapshot(): Pair<Map<String, Set<String>>, Map<String, Set<String>>> {
        val all = mutableMapOf<String, MutableSet<String>>()
        val rooms = mutableMapOf<String, MutableSet<String>>()
        db.rawQuery("""
            SELECT DISTINCT companion, channel, ${roomConversation("message.companion", "message.channel")}
            FROM message WHERE unread = 1 AND ${visibleConversation("message.companion", "message.channel")}
        """, null).use { cursor ->
            while (cursor.moveToNext()) {
                val companion = cursor.getString(0)
                val channel = cursor.getString(1)
                all.getOrPut(companion) { mutableSetOf() }.add(channel)
                if (cursor.getInt(2) != 0) rooms.getOrPut(companion) { mutableSetOf() }.add(channel)
            }
        }
        return all to rooms
    }

    fun newestMessageId(): Long =
        db.rawQuery("SELECT id FROM message ORDER BY id DESC LIMIT 1", null)
            .use { if (it.moveToFirst()) it.getLong(0) else 0 }

    fun newestUnreadMessageAfter(id: Long): Long = db.rawQuery("""
        SELECT id FROM message
        WHERE id > ? AND unread = 1 AND ${visibleConversation("message.companion", "message.channel")}
        ORDER BY id DESC LIMIT 1
    """, arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else id }

    private fun visibleConversation(companion: String, identity: String): String = """
        ($identity NOT LIKE '${PRIVATE_ID_PREFIX}%' OR NOT EXISTS (
            SELECT 1 FROM contact_type WHERE contact_type.companion = $companion
                AND public_key = substr($identity, ${PRIVATE_ID_PREFIX.length + 1})
                AND type = ${CompanionContact.TYPE_REPEATER}
        ))
    """

    private fun roomConversation(companion: String, identity: String): String = """
        ($identity LIKE '${UNKNOWN_ROOM_ID_PREFIX}%' OR ($identity LIKE '${PRIVATE_ID_PREFIX}%' AND EXISTS (
            SELECT 1 FROM contact_type WHERE contact_type.companion = $companion
                AND public_key = substr($identity, ${PRIVATE_ID_PREFIX.length + 1})
                AND type = ${CompanionContact.TYPE_ROOM_SERVER}
        )))
    """

    private fun channelConversation(identity: String): String =
        "$identity NOT LIKE '${PRIVATE_ID_PREFIX}%' AND $identity NOT LIKE '${UNKNOWN_ROOM_ID_PREFIX}%'"

    fun markRead(companion: String, channel: String, ids: List<Long>) {
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        val changed = db.update("message", ContentValues().apply { put("unread", 0) },
            "companion = ? AND channel = ? AND unread = 1 AND id IN ($placeholders)",
            (listOf(companion, channel) + ids.map(Long::toString)).toTypedArray())
        if (changed > 0) changes.incrementAndGet()
    }

    fun markReadThrough(companion: String, channel: String, through: Long) {
        val changed = db.update("message", ContentValues().apply { put("unread", 0) },
            "companion = ? AND channel = ? AND unread = 1 AND id <= ?",
            arrayOf(companion, channel, through.toString()))
        if (changed > 0) changes.incrementAndGet()
    }

    fun markAllChannelMessagesRead(companion: String) {
        val changed = db.update("message", ContentValues().apply { put("unread", 0) },
            "companion = ? AND unread = 1 AND ${channelConversation("channel")}",
            arrayOf(companion))
        if (changed > 0) changes.incrementAndGet()
    }

    fun messages(
        companion: String, identity: String, before: MessageCursor?, limit: Int = CHAT_PAGE_SIZE,
        includeUnreadThrough: Boolean = false,
        roomSenderNames: Map<String, String> = emptyMap(),
        decoding: ChannelDecoding = ChannelDecoding.default,
        virtualContactKey: String? = null, countPages: Boolean = false,
    ): HistoryPage<ChannelMessage> {
        // Capture the receipt boundary first so a concurrent arrival stays unread until loaded.
        val unreadThrough = if (includeUnreadThrough && before == null) {
            db.rawQuery("SELECT max(id) FROM message WHERE companion = ? AND channel = ? AND unread = 1",
                arrayOf(companion, identity)).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
        } else null
        val args = arrayListOf(companion, identity)
        val localOrder = virtualContactKey != null && identity == PRIVATE_ID_PREFIX + virtualContactKey
        val order = if (localOrder) "message.id DESC" else "sent_at DESC, id DESC"
        val boundary = if (before == null) "" else if (localOrder) {
            args.add(before.id.toString())
            "AND message.id < ?"
        } else {
            args.addAll(listOf(before.time.toString(), before.id.toString()))
            "AND (sent_at, id) < (?, ?)"
        }
        val clock = channelClock()
        val rows = db.rawQuery("""
            SELECT id, sender, sent_at, body, comparison, receptions, synchronized_count,
                group_send.scope, group_send.status, group_send.channel_name, group_send.created_at,
                CASE WHEN group_send.message_id IS NOT NULL THEN
                    (SELECT count(*) FROM group_repeat WHERE send_id = message.id)
                END, private_send.status, message.unread, private_send.attempts, private_send.last_route,
                CASE WHEN receptions > 0 AND group_send.message_id IS NULL THEN
                    (SELECT frame FROM rx WHERE message_id = message.id AND code = ${CompanionProtocol.RF_LOG}
                     ORDER BY rx.id LIMIT 1)
                END
            FROM message LEFT JOIN group_send ON group_send.message_id = message.id
                LEFT JOIN private_send ON private_send.message_id = message.id
            WHERE message.companion = ? AND channel = ? $boundary
            ORDER BY $order LIMIT ${limit + 1}
        """, args.toTypedArray()).use { cursor ->
            cursor.collect {
                val time = getLong(2)
                val sender = getString(1)
                val body = getString(3)
                val comparison = getString(4)
                val name = if (roomSenderNames.isEmpty() || sender == null || !sender.startsWith(ROOM_SENDER_LABEL)) null
                else {
                    // The stored comparison distinguishes signed posts from plain messages with a lookalike sender name.
                    val prefix = sender.removePrefix(ROOM_SENDER_LABEL)
                    roomSenderNames[prefix]?.takeIf { comparison == queuedComparison(time, body, prefix) }
                }
                ChannelMessage(getLong(0), name ?: sender, time, body, clock.format(Instant.ofEpochSecond(time)),
                    comparison, getLong(5), getLong(6) > 0,
                    if (isNull(7)) null else OutgoingGroup(getString(7), GroupSendStatus.valueOf(getString(8)),
                        getLong(11), getString(9), getLong(10)),
                    getString(12)?.let(PrivateSendStatus::valueOf), getInt(13) != 0,
                    if (isNull(14)) null else getInt(14), getString(15)?.let(PrivateSendRoute::valueOf),
                    receivedScope = getBlob(16)?.let { frame ->
                        decodeRadioRow(RxRow(0, RxFrame(0, frame)), decoding).packet?.scopeLabel()
                    })
            }
        }
        // Count from the same cursor so newer arrivals do not shift an open older page.
        val olderPages = if (countPages && rows.size > limit && limit > 0) {
            val key = PageCount(companion, identity, before, localOrder, limit)
            val cached = pageCount.get()
            val hit = cached?.takeIf { it == key }?.pages
            hit ?: run {
                pageCount.set(key)
                pageCountQueries.incrementAndGet()
                val pages = db.rawQuery("SELECT count(*) FROM message WHERE companion = ? AND channel = ? $boundary",
                    args.toTypedArray()).use {
                    it.moveToFirst()
                    ((it.getLong(0) - 1) / limit).coerceAtLeast(1)
                }
                key.pages = pages
                pages
            }
        } else 0L
        return HistoryPage(rows.take(limit).asReversed(), rows.size > limit, unreadThrough, olderPages)
    }

    fun prune(now: Long = System.currentTimeMillis(), radioRetentionDays: Int = DEFAULT_HISTORY_AGE_DAYS) {
        require(radioRetentionDays in radioRetentionRange)
        val cutoff = now - HISTORY_AGE_MS
        // Small transactions let ingestion and readers make progress after a long absence.
        val database = db
        database.compileStatement("""
            DELETE FROM rx WHERE id IN (
                SELECT id FROM rx
                WHERE received_at < ? AND (received_at < ? OR code = ${CompanionProtocol.RF_LOG})
                ORDER BY received_at LIMIT 2000
            )
        """).use { statement ->
            statement.bindLong(1, now - radioRetentionDays * HISTORY_DAY_MS)
            statement.bindLong(2, cutoff)
            while (true) {
                val deleted = statement.executeUpdateDelete()
                if (deleted > 0) messagesRemoved()
                if (deleted < 2000) break
            }
        }
        val expired = database.delete("message", "id IN (SELECT message_id FROM group_send WHERE created_at < ?)",
            arrayOf(cutoff.toString()))
        val expiredPrivate = database.delete("message", "id IN (SELECT message_id FROM private_send WHERE created_at < ?)",
            arrayOf(cutoff.toString()))
        if (expired + expiredPrivate > 0) messagesRemoved()
        database.execSQL("""
            DELETE FROM channel WHERE slot IS NULL AND NOT EXISTS (
                SELECT 1 FROM message WHERE message.companion = channel.companion AND message.channel = channel.identity
            )
        """)
    }

    fun importedOrdinal(session: String): Long =
        db.rawQuery("SELECT ordinal FROM legacy_import WHERE session = ?", arrayOf(session))
            .use { if (it.moveToFirst()) it.getLong(0) else 0 }

    fun importBatch(companion: KnownCompanion, session: String, time: Long, ordinal: Long,
                    frames: List<Received>, decoding: ChannelDecoding) {
        val decoded = frames.map { decodeMessage(it.frame, decoding) }
        val database = db
        database.inTransaction {
            register(database, companion.id, companion.name, time)
            insertBatch(database, companion.id, session, frames, decoded, unread = false)
            database.execSQL("INSERT OR REPLACE INTO legacy_import VALUES (?, ?)", arrayOf<Any>(session, ordinal))
        }
        invalidateCount(companion.id) { channel -> decoded.any { it?.payload?.channelIdentity == channel } }
        changes.incrementAndGet()
    }

    fun importConfiguration(companion: KnownCompanion, time: Long, slots: List<ChannelSlot>) {
        val database = db
        database.inTransaction {
            register(database, companion.id, companion.name, time)
            val latest = database.rawQuery("SELECT last_seen FROM companion WHERE id = ?", arrayOf(companion.id))
                .use { check(it.moveToFirst()); it.getLong(0) }
            if (time == latest && slots.isNotEmpty()) configure(companion.id, slots, complete = true)
        }
    }

    fun finishImport(session: String) {
        db.delete("legacy_import", "session = ?", arrayOf(session))
    }

    private fun radioPage(database: SQLiteDatabase, companion: String, before: Long?, radio: Boolean): HistoryPage<RxRow> {
        val code = if (radio) "AND code = ${CompanionProtocol.RF_LOG}" else ""
        val boundary = if (before == null) "" else "AND id < ?"
        val args = if (before == null) arrayOf(companion) else arrayOf(companion, before.toString())
        val rows = database.rawQuery("""
            SELECT id, received_at, frame FROM rx WHERE companion = ? $code $boundary
            ORDER BY id DESC LIMIT ${LIVE_PAGE_SIZE + 1}
        """, args).use { it.collect(::readRx) }
        return HistoryPage(rows.take(LIVE_PAGE_SIZE), rows.size > LIVE_PAGE_SIZE)
    }

    private fun register(database: SQLiteDatabase, id: String, name: String, time: Long) {
        database.execSQL("INSERT OR IGNORE INTO companion(id, name, last_seen) VALUES (?, ?, ?)", arrayOf<Any>(id, name, time))
        database.execSQL("UPDATE companion SET name = ?, last_seen = ? WHERE id = ? AND last_seen <= ?",
            arrayOf<Any>(name, time, id, time))
    }

    private fun insertBatch(database: SQLiteDatabase, companion: String, session: String,
                            frames: List<Received>, decoded: List<DecodedMessage?>,
                            trackRepeats: Boolean = false, unread: Boolean = true, linkQueued: ((Long) -> Unit)? = null): Boolean {
        val group = GroupHistory(database).takeIf { trackRepeats }
        var inserted = false
        database.compileStatement("""
            INSERT OR IGNORE INTO rx(companion, session, ordinal, received_at, code, frame) VALUES (?, ?, ?, ?, ?, ?)
        """).use { statement ->
            for ((index, item) in frames.withIndex()) {
                statement.bindString(1, companion)
                statement.bindString(2, session)
                statement.bindLong(3, item.ordinal)
                statement.bindLong(4, item.frame.timeMs)
                item.frame.code?.let { statement.bindLong(5, it.toLong()) } ?: statement.bindNull(5)
                statement.bindBlob(6, item.frame.bytes)
                val id = statement.executeInsert()
                if (id == -1L) continue
                inserted = true
                if (group?.linkRepeat(companion, id, item.frame) != true) {
                    decoded[index]?.let { link(database, companion, id, it, unread) }
                }
                linkQueued?.invoke(id)
            }
        }
        return inserted
    }

    private fun insertChannel(database: SQLiteDatabase, companion: String, channel: HistoryChannel) {
        database.execSQL("INSERT OR IGNORE INTO channel(companion, identity, name, slot) VALUES (?, ?, ?, ?)",
            arrayOf<Any?>(companion, channel.identity, channel.name, channel.slot))
    }

    private fun link(database: SQLiteDatabase, companion: String, id: Long, message: DecodedMessage, unread: Boolean = true) {
        val payload = message.payload
        // A concurrent retention pass or decode may already have handled this reception.
        val pending = database.rawQuery("""
            SELECT 1 FROM rx WHERE id = ? AND companion = ? AND message_id IS NULL AND message_discarded = 0
                AND NOT EXISTS (SELECT 1 FROM group_repeat WHERE rx_id = rx.id)
        """,
            arrayOf(id.toString(), companion)).use { it.moveToFirst() }
        if (!pending) return
        val channel = HistoryChannel(payload.channelIdentity, payload.channel, null)
        // Keep exact RF comparison IDs. A queue reply exposes only the decoded fields.
        val exact = messageId(database, companion, channel, message.comparison)
        if (exact != null) {
            database.execSQL("UPDATE rx SET message_id = ? WHERE id = ?", arrayOf(exact, id))
            return
        }
        val originalText = payload.sender?.let { "$it: " }.orEmpty() + payload.text
        val synchronized = messageId(database, companion, channel,
            queuedComparison(payload.timestampSeconds, originalText, null))
        if (synchronized != null) {
            database.execSQL("UPDATE message SET comparison = ? WHERE id = ?",
                arrayOf<Any>(message.comparison, synchronized))
        }
        linkMessage(database, companion, id, channel, payload.sender, payload.timestampSeconds, payload.text,
            message.comparison, synchronized, unread)
    }

    private fun linkQueued(database: SQLiteDatabase, companion: String, id: Long, queued: QueuedMessage,
                           slots: List<ChannelSlot>, contactsByPrefix: Map<String, List<CompanionContact>>): String {
        val time = queued.timestampSeconds
        return when (val address = queued.address) {
            is MessageAddress.Channel -> {
                val configured = slots.firstOrNull { it.index == address.slot }?.channel
                val channel = if (configured == null) HistoryChannel("slot:${address.slot}",
                    "Unbekannter Kanal (Slot ${address.slot})", null)
                else HistoryChannel(configured.identity, configured.name, null)
                val (sender, body) = splitChannelText(queued.text)
                val existing = matchingMessage(database, companion, channel, sender, time, body)
                val comparison = queuedComparison(time, queued.text, null)
                linkMessage(database, companion, id, channel, sender, time, body, comparison, existing)
                channel.identity
            }
            is MessageAddress.Contact -> {
                val signedPrefix = queued.signedSenderPrefix
                val contact = contactsByPrefix[address.prefix]?.singleOrNull()?.takeIf {
                    signedPrefix == null || it.type == CompanionContact.TYPE_ROOM_SERVER
                }
                val identity = when {
                    contact != null -> PRIVATE_ID_PREFIX + contact.publicKey
                    signedPrefix != null -> UNKNOWN_ROOM_ID_PREFIX + address.prefix
                    else -> "${PRIVATE_ID_PREFIX}prefix:${address.prefix}"
                }
                val name = contact?.name?.takeIf { it.isNotBlank() } ?: if (signedPrefix == null) "Unbekannt · ${address.prefix}"
                    else "Unbekannter Roomserver · ${address.prefix}"
                val channel = HistoryChannel(identity, name, null)
                val sender = signedPrefix?.let { "$ROOM_SENDER_LABEL$it" } ?: name
                linkMessage(database, companion, id, channel, sender, time, queued.text,
                    queuedComparison(time, queued.text, queued.signedSenderPrefix))
                if (contact != null) database.execSQL("UPDATE channel SET name = ? WHERE companion = ? AND identity = ?",
                    arrayOf(name, companion, channel.identity))
                channel.identity
            }
        }
    }

    private fun matchingMessage(database: SQLiteDatabase, companion: String, channel: HistoryChannel,
                                sender: String?, time: Long, body: String): Long? {
        val senderCondition = if (sender == null) "sender IS NULL" else "sender = ?"
        val args = listOf(companion, channel.identity, time.toString(), body) + listOfNotNull(sender)
        return database.rawQuery("""
            SELECT id FROM message WHERE companion = ? AND channel = ? AND sent_at = ? AND body = ?
            AND $senderCondition AND comparison NOT LIKE 'tx:%' ORDER BY id LIMIT 1
        """, args.toTypedArray()).use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    private fun linkMessage(database: SQLiteDatabase, companion: String, rxId: Long, channel: HistoryChannel,
                            sender: String?, time: Long, body: String, comparison: String, existing: Long? = null,
                            unread: Boolean = true) {
        val messageId = existing ?: run {
            insertChannel(database, companion, channel)
            val values = ContentValues().apply {
                put("companion", companion)
                put("channel", channel.identity)
                put("comparison", comparison)
                put("sender", sender)
                put("sent_at", time)
                put("body", body)
                put("unread", unread)
            }
            val inserted = database.insertWithOnConflict("message", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            if (inserted != -1L) inserted else checkNotNull(messageId(database, companion, channel, comparison))
        }
        database.execSQL("UPDATE rx SET message_id = ? WHERE id = ?", arrayOf(messageId, rxId))
    }

    private fun messageId(database: SQLiteDatabase, companion: String, channel: HistoryChannel, comparison: String): Long? =
        database.rawQuery("SELECT id FROM message WHERE companion = ? AND channel = ? AND comparison = ?",
            arrayOf(companion, channel.identity, comparison),
        ).use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun queuedComparison(time: Long, text: String, signedPrefix: String?): String {
        val fields = "$time\u0000${signedPrefix.orEmpty()}\u0000$text"
        return "queue:" + MessageDigest.getInstance("SHA-256").digest(fields.encodeToByteArray()).toHexString()
    }

    companion object {
        @Volatile private var instance: CompanionHistory? = null

        fun get(context: Context): CompanionHistory = instance ?: synchronized(this) {
            instance ?: CompanionHistory(HistoryDatabase(context.applicationContext)).also { instance = it }
        }
    }
}

internal fun RxFrame.isJournalable(): Boolean = when (code) {
    ChannelQuery.CHANNEL_INFO, ChannelQuery.DEFAULT_FLOOD_SCOPE, CompanionManagement.CLI_REPLY,
    CompanionProtocol.PRIVATE_KEY_REPLY, CompanionProtocol.Command.DEVICE_QUERY.expectedReply -> false
    else -> !QueuedMessage.isCliFrame(bytes)
}

internal fun decodeMessage(frame: RxFrame, decoding: ChannelDecoding): DecodedMessage? {
    if (frame.code != CompanionProtocol.RF_LOG) return null
    val header = frame.bytes.getOrNull(3) ?: return null
    if (MeshHeader(header.toInt() and 0xff).type != PacketType.GRP_TXT) return null
    val packet = decodeRadioRow(RxRow(0, frame), decoding).packet ?: return null
    val payload = packet.payload as? MeshPayload.GroupText ?: return null
    return packet.comparisonId?.let { DecodedMessage(payload, it) }
}

private fun readRx(cursor: Cursor) = RxRow(cursor.getLong(0), RxFrame(cursor.getLong(1), cursor.getBlob(2)))

private inline fun <T> Cursor.collect(row: Cursor.() -> T): List<T> = buildList {
    while (moveToNext()) add(row())
}
