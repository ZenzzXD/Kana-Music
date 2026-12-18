package zen.kana.app.data.together

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import zen.kana.app.data.model.Track

@Immutable
data class TogetherTrack(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val durationSeconds: Long
) {
    fun toTrack(): Track = Track(
        id = id,
        url = "https://music.youtube.com/watch?v=$id",
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds
    )

    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("title", title)
        put("artist", artist)
        put("thumbnailUrl", thumbnailUrl)
        put("durationSeconds", durationSeconds)
    }

    companion object {
        fun fromTrack(track: Track): TogetherTrack = TogetherTrack(
            id = track.id,
            title = track.title,
            artist = track.artist,
            thumbnailUrl = track.thumbnailUrl,
            durationSeconds = track.durationSeconds
        )

        fun fromJson(obj: JsonObject?): TogetherTrack? {
            if (obj == null) return null
            val id = obj["id"]?.jsonPrimitive?.contentOrNullSafe() ?: return null
            if (id.isBlank()) return null
            return TogetherTrack(
                id = id,
                title = obj["title"]?.jsonPrimitive?.contentOrNullSafe() ?: "",
                artist = obj["artist"]?.jsonPrimitive?.contentOrNullSafe() ?: "",
                thumbnailUrl = obj["thumbnailUrl"]?.jsonPrimitive?.contentOrNullSafe() ?: "",
                durationSeconds = obj["durationSeconds"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }
    }
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

@Immutable
data class TogetherRoom(
    val id: String,
    val code: String,
    val ownerDevice: String,
    val ownerName: String,
    val currentTrack: TogetherTrack?,
    val positionMs: Long,
    val isPlaying: Boolean,
    val updatedAtMs: Long
)

@Immutable
data class TogetherQueueItem(
    val id: String,
    val track: TogetherTrack,
    val addedBy: String,
    val position: Int
)

@Immutable
data class TogetherRequest(
    val id: String,
    val track: TogetherTrack,
    val requestedBy: String,
    val status: String
)

@Immutable
data class TogetherMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val body: String,
    val createdAtMs: Long
)

@Immutable
data class TogetherMember(
    val deviceId: String,
    val displayName: String,
    val isOwner: Boolean
)

internal fun JsonObject.str(key: String): String {
    val element = this[key] ?: return ""
    return if (element is kotlinx.serialization.json.JsonNull) "" else element.jsonPrimitive.content
}

internal fun JsonObject.longValue(key: String): Long = this[key]?.jsonPrimitive?.longOrNull ?: 0L

internal fun JsonObject.boolValue(key: String): Boolean =
    this[key]?.jsonPrimitive?.booleanOrNull ?: false

internal fun JsonObject.trackValue(key: String): TogetherTrack? =
    (this[key] as? JsonObject)?.let { TogetherTrack.fromJson(it) }
