package com.nuvio.tv.data.local

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.session.FeedSnapshot

/**
 * Encodes a [FeedSnapshot] to one JSON string and back, schema
 * `{v:1, savedAtMs, positionMs, items:[FeedCandidate...]}` with the current title first.
 *
 * [encode] keeps at most [MAX_ITEMS] candidates. Decoding never throws: null, blank, malformed
 * input, an unknown version, a missing `savedAtMs` or no readable candidate yields null. A candidate
 * without ids, type, name or a known source is dropped; when that is the head, the rest is kept
 * and [FeedSnapshot.positionMs] falls back to 0 because it belonged to the dropped title.
 */
object FeedSnapshotCodec {
    const val VERSION = 1
    const val MAX_ITEMS = 8

    private const val V = "v"
    private const val SAVED_AT_MS = "savedAtMs"
    private const val POSITION_MS = "positionMs"
    private const val ITEMS = "items"

    private const val IDS = "ids"
    private const val TYPE = "type"
    private const val NAME = "name"
    private const val GENRES = "genres"
    private const val YEAR = "year"
    private const val RATING = "rating"
    private const val SOURCE = "source"
    private const val SOURCE_RANK = "sourceRank"
    private const val SOURCE_SIZE = "sourceSize"
    private const val SEED_NAME = "seedName"
    private const val SEED_STRENGTH = "seedStrength"
    private const val HAS_TRAILER_IDS = "hasTrailerIds"
    private const val GENRES_INHERITED = "genresInherited"
    private const val VOTE_COUNT = "voteCount"
    private const val DIRECTORS = "directors"
    private const val CAST = "cast"
    private const val FRANCHISE = "franchise"
    private const val FOLLOW_UP_OF = "followUpOf"

    fun encode(snapshot: FeedSnapshot): String {
        val root = JsonObject()
        root.addProperty(V, VERSION)
        root.addProperty(SAVED_AT_MS, snapshot.savedAtMs)
        root.addProperty(POSITION_MS, snapshot.positionMs.coerceAtLeast(0L))
        val items = JsonArray()
        snapshot.candidates.take(MAX_ITEMS).forEach { items.add(candidateJson(it)) }
        root.add(ITEMS, items)
        return root.toString()
    }

    fun decode(raw: String?): FeedSnapshot? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull()
        if (root == null || !root.isJsonObject) return null
        val obj = root.asJsonObject
        if (readNumber(obj[V]) { it.toInt() } != VERSION) return null
        val savedAtMs = readNumber(obj[SAVED_AT_MS]) { it.toLong() } ?: return null
        val entries = obj[ITEMS]?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val decoded = entries.take(MAX_ITEMS).map(::readCandidate)
        val candidates = decoded.filterNotNull()
        if (candidates.isEmpty()) return null
        val headKept = decoded.first() != null
        val positionMs = readNumber(obj[POSITION_MS]) { it.toLong() }?.coerceAtLeast(0L) ?: 0L
        return FeedSnapshot(
            candidates = candidates,
            positionMs = if (headKept) positionMs else 0L,
            savedAtMs = savedAtMs
        )
    }

    private fun candidateJson(candidate: FeedCandidate): JsonObject {
        val out = JsonObject()
        out.add(IDS, stringArray(candidate.ids))
        out.addProperty(TYPE, candidate.type)
        out.addProperty(NAME, candidate.name)
        out.add(GENRES, stringArray(candidate.genres))
        candidate.year?.let { out.addProperty(YEAR, it) }
        candidate.rating?.takeIf { it.isFinite() }?.let { out.addProperty(RATING, it) }
        out.addProperty(SOURCE, candidate.source.name)
        out.addProperty(SOURCE_RANK, candidate.sourceRank)
        out.addProperty(SOURCE_SIZE, candidate.sourceSize)
        candidate.seedName?.let { out.addProperty(SEED_NAME, it) }
        if (candidate.seedStrength.isFinite()) out.addProperty(SEED_STRENGTH, candidate.seedStrength)
        out.addProperty(HAS_TRAILER_IDS, candidate.hasTrailerIds)
        out.addProperty(GENRES_INHERITED, candidate.genresInherited)
        candidate.voteCount?.let { out.addProperty(VOTE_COUNT, it) }
        out.add(DIRECTORS, stringArray(candidate.directors))
        out.add(CAST, stringArray(candidate.cast))
        candidate.franchise?.let { out.addProperty(FRANCHISE, it) }
        candidate.followUpOf?.let { out.addProperty(FOLLOW_UP_OF, it) }
        return out
    }

    private fun readCandidate(element: JsonElement): FeedCandidate? {
        if (!element.isJsonObject) return null
        val obj = element.asJsonObject
        val ids = readStrings(obj[IDS]).toCollection(LinkedHashSet())
        val type = readString(obj[TYPE])
        val name = readString(obj[NAME])
        val source = readString(obj[SOURCE])?.let { raw -> FeedSourceKind.entries.firstOrNull { it.name == raw } }
        if (ids.isEmpty() || type == null || name == null || source == null) return null
        return FeedCandidate(
            ids = ids,
            type = type,
            name = name,
            genres = readStrings(obj[GENRES]),
            year = readNumber(obj[YEAR]) { it.toInt() },
            rating = readNumber(obj[RATING]) { it.toFloat() }?.takeIf { it.isFinite() },
            source = source,
            sourceRank = readNumber(obj[SOURCE_RANK]) { it.toInt() } ?: 0,
            sourceSize = readNumber(obj[SOURCE_SIZE]) { it.toInt() } ?: 0,
            seedName = readString(obj[SEED_NAME]),
            seedStrength = readNumber(obj[SEED_STRENGTH]) { it.toDouble() }?.takeIf { it.isFinite() } ?: 0.0,
            hasTrailerIds = readBoolean(obj[HAS_TRAILER_IDS]) ?: false,
            genresInherited = readBoolean(obj[GENRES_INHERITED]) ?: false,
            voteCount = readNumber(obj[VOTE_COUNT]) { it.toInt() },
            directors = readStrings(obj[DIRECTORS]),
            cast = readStrings(obj[CAST]),
            franchise = readString(obj[FRANCHISE]),
            followUpOf = readString(obj[FOLLOW_UP_OF])
        )
    }

    private fun stringArray(values: Collection<String>): JsonArray {
        val out = JsonArray()
        values.forEach { out.add(it) }
        return out
    }

    private fun <T> readNumber(element: JsonElement?, convert: (Number) -> T): T? {
        if (element == null || !element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) return null
        return runCatching { convert(element.asNumber) }.getOrNull()
    }

    private fun readString(element: JsonElement?): String? {
        if (element == null || !element.isJsonPrimitive || !element.asJsonPrimitive.isString) return null
        return element.asString
    }

    private fun readBoolean(element: JsonElement?): Boolean? {
        if (element == null || !element.isJsonPrimitive || !element.asJsonPrimitive.isBoolean) return null
        return element.asBoolean
    }

    private fun readStrings(element: JsonElement?): List<String> {
        if (element == null || !element.isJsonArray) return emptyList()
        return element.asJsonArray.mapNotNull(::readString)
    }
}
