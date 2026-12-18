package zen.kana.app.data.together

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import zen.kana.app.BuildConfig

/**
 * Backend "Dengarkan Bersama" di Supabase (Postgres + Realtime).
 * Audio tidak lewat sini; hanya state room, antrean, dan request.
 */
class TogetherRepository private constructor() {

    val isAvailable: Boolean =
        BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_KEY.isNotBlank()

    private val client = if (isAvailable) {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_KEY
        ) {
            install(Postgrest)
            install(Realtime)
            install(Auth)
        }
    } else {
        null
    }

    /** Login anonim Supabase sekali per install; uid-nya jadi identitas perangkat. */
    suspend fun ensureSignedIn(): String? {
        val c = client ?: return null
        runCatching { c.auth.currentUserOrNull()?.id }.getOrNull()?.let { return it }
        runCatching { c.auth.signInAnonymously() }
        return runCatching { c.auth.currentUserOrNull()?.id }.getOrNull()
    }

    fun generateRoomCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { alphabet.random() }.joinToString("")
    }

    suspend fun createRoom(deviceId: String, ownerName: String): TogetherRoom? {
        val c = client ?: return null
        repeat(5) {
            val code = generateRoomCode()
            val existing = c.from("rooms").select(Columns.ALL) {
                filter { eq("code", code) }
                limit(1)
            }.decodeList<JsonObject>()
            if (existing.isNotEmpty()) return@repeat
            val inserted = c.from("rooms").insert(
                buildJsonObject {
                    put("code", code)
                    put("owner_device", deviceId)
                    put("owner_name", ownerName)
                }
            ) { select() }.decodeSingleOrNull<JsonObject>() ?: return@repeat
            val room = toRoom(inserted)
            c.from("room_members").insert(
                buildJsonObject {
                    put("room_id", room.id)
                    put("device_id", deviceId)
                    put("display_name", ownerName)
                    put("is_owner", true)
                }
            )
            return room
        }
        return null
    }

    suspend fun findRoomByCode(code: String): TogetherRoom? {
        val c = client ?: return null
        val rows = c.from("rooms").select(Columns.ALL) {
            filter { eq("code", code.trim().uppercase()) }
            limit(1)
        }.decodeList<JsonObject>()
        return rows.firstOrNull()?.let { toRoom(it) }
    }

    suspend fun upsertMember(roomId: String, deviceId: String, name: String, isOwner: Boolean) {
        val c = client ?: return
        c.from("room_members").upsert(
            buildJsonObject {
                put("room_id", roomId)
                put("device_id", deviceId)
                put("display_name", name)
                put("is_owner", isOwner)
                put("last_seen", java.time.Instant.now().toString())
            }
        )
    }

    suspend fun leaveRoom(roomId: String, deviceId: String) {
        val c = client ?: return
        c.from("room_members").delete {
            filter {
                eq("room_id", roomId)
                eq("device_id", deviceId)
            }
        }
    }

    suspend fun deleteRoom(roomId: String) {
        val c = client ?: return
        c.from("rooms").delete { filter { eq("id", roomId) } }
    }

    suspend fun getRoom(roomId: String): TogetherRoom? {
        val c = client ?: return null
        val rows = c.from("rooms").select(Columns.ALL) {
            filter { eq("id", roomId) }
            limit(1)
        }.decodeList<JsonObject>()
        return rows.firstOrNull()?.let { toRoom(it) }
    }

    suspend fun getMembers(roomId: String): List<TogetherMember> {
        val c = client ?: return emptyList()
        return c.from("room_members").select(Columns.ALL) {
            filter { eq("room_id", roomId) }
            order("display_name", Order.ASCENDING)
        }.decodeList<JsonObject>().map {
            TogetherMember(
                deviceId = it.str("device_id"),
                displayName = it.str("display_name"),
                isOwner = it.boolValue("is_owner")
            )
        }
    }

    suspend fun getQueue(roomId: String): List<TogetherQueueItem> {
        val c = client ?: return emptyList()
        return c.from("queue_items").select(Columns.ALL) {
            filter { eq("room_id", roomId) }
            order("position", Order.ASCENDING)
        }.decodeList<JsonObject>().mapNotNull { row ->
            val track = row.trackValue("track") ?: return@mapNotNull null
            TogetherQueueItem(
                id = row.str("id"),
                track = track,
                addedBy = row.str("added_by"),
                position = row.longValue("position").toInt()
            )
        }
    }

    suspend fun getRequests(roomId: String): List<TogetherRequest> {
        val c = client ?: return emptyList()
        return c.from("song_requests").select(Columns.ALL) {
            filter { eq("room_id", roomId) }
            order("created_at", Order.ASCENDING)
        }.decodeList<JsonObject>().mapNotNull { row ->
            val track = row.trackValue("track") ?: return@mapNotNull null
            TogetherRequest(
                id = row.str("id"),
                track = track,
                requestedBy = row.str("requested_by"),
                status = row.str("status")
            )
        }
    }

    suspend fun addRequest(roomId: String, track: TogetherTrack, requestedBy: String) {
        val c = client ?: return
        val alreadyPending = getRequests(roomId)
            .any { it.status == "pending" && it.track.id == track.id }
        if (alreadyPending) return
        c.from("song_requests").insert(
            buildJsonObject {
                put("room_id", roomId)
                put("track", track.toJson())
                put("requested_by", requestedBy)
                put("status", "pending")
            }
        )
    }

    suspend fun addQueueItem(roomId: String, track: TogetherTrack, addedBy: String, position: Int) {
        val c = client ?: return
        c.from("queue_items").insert(
            buildJsonObject {
                put("room_id", roomId)
                put("track", track.toJson())
                put("added_by", addedBy)
                put("position", position)
            }
        )
    }

    suspend fun acceptRequest(request: TogetherRequest, roomId: String, position: Int) {
        val c = client ?: return
        c.from("song_requests").update(
            { set("status", "accepted") }
        ) { filter { eq("id", request.id) } }
        c.from("queue_items").insert(
            buildJsonObject {
                put("room_id", roomId)
                put("track", request.track.toJson())
                put("added_by", request.requestedBy)
                put("position", position)
            }
        )
    }

    suspend fun rejectRequest(requestId: String) {
        val c = client ?: return
        c.from("song_requests").update(
            { set("status", "rejected") }
        ) { filter { eq("id", requestId) } }
    }

    suspend fun removeQueueItem(itemId: String) {
        val c = client ?: return
        c.from("queue_items").delete { filter { eq("id", itemId) } }
    }

    suspend fun removeQueueForTrack(roomId: String, trackId: String) {
        val items = getQueue(roomId)
        items.filter { it.track.id == trackId }.forEach { removeQueueItem(it.id) }
    }

    suspend fun publishPlayback(
        roomId: String,
        track: TogetherTrack?,
        positionMs: Long,
        isPlaying: Boolean
    ) {
        val c = client ?: return
        c.from("rooms").update(
            {
                set("current_track", track?.toJson())
                set("position_ms", positionMs)
                set("is_playing", isPlaying)
                set("updated_at", java.time.Instant.now().toString())
            }
        ) { filter { eq("id", roomId) } }
    }

    suspend fun getMessages(roomId: String): List<TogetherMessage> {
        val c = client ?: return emptyList()
        return c.from("room_messages").select(Columns.ALL) {
            filter { eq("room_id", roomId) }
            order("created_at", Order.DESCENDING)
            limit(50)
        }.decodeList<JsonObject>().map {
            TogetherMessage(
                id = it.str("id"),
                senderId = it.str("sender_id"),
                senderName = it.str("sender_name"),
                body = it.str("body"),
                createdAtMs = parseTimestamp(it.str("created_at"))
            )
        }.reversed()
    }

    suspend fun sendMessage(roomId: String, senderId: String, senderName: String, body: String) {
        val c = client ?: return
        c.from("room_messages").insert(
            buildJsonObject {
                put("room_id", roomId)
                put("sender_id", senderId)
                put("sender_name", senderName)
                put("body", body)
            }
        )
    }

    fun messageChanges(roomId: String): Flow<Unit> = changes("room_messages", "room_id", roomId)

    fun roomChanges(roomId: String): Flow<Unit> = changes("rooms", "id", roomId)

    fun memberChanges(roomId: String): Flow<Unit> = changes("room_members", "room_id", roomId)

    fun queueChanges(roomId: String): Flow<Unit> = changes("queue_items", "room_id", roomId)

    fun requestChanges(roomId: String): Flow<Unit> = changes("song_requests", "room_id", roomId)

    private fun changes(table: String, column: String, value: String): Flow<Unit> = channelFlow {
        val c = client ?: return@channelFlow
        val channel = c.channel("rt-$table-$value-${System.nanoTime()}")
        val flow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            this.table = table
            filter(column, FilterOperator.EQ, value)
        }
        channel.subscribe()
        try {
            flow.collect { send(Unit) }
        } finally {
            runCatching { channel.unsubscribe() }
        }
    }

    private fun toRoom(row: JsonObject): TogetherRoom = TogetherRoom(
        id = row.str("id"),
        code = row.str("code"),
        ownerDevice = row.str("owner_device"),
        ownerName = row.str("owner_name"),
        currentTrack = row.trackValue("current_track"),
        positionMs = row.longValue("position_ms"),
        isPlaying = row.boolValue("is_playing"),
        updatedAtMs = parseTimestamp(row.str("updated_at"))
    )

    private fun parseTimestamp(value: String): Long = runCatching {
        java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli()
    }.getOrDefault(System.currentTimeMillis())

    companion object {
        @Volatile
        private var INSTANCE: TogetherRepository? = null

        fun getInstance(): TogetherRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TogetherRepository().also { INSTANCE = it }
            }
        }
    }
}
