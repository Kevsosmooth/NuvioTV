package com.nuvio.tv.data.local

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedSeenEntry
import com.nuvio.tv.domain.feed.rank.FeedSeenOutcome
import kotlin.math.abs

/**
 * Encodes a [FeedProfile] to one JSON string and back.
 *
 * Decoding never throws: null, blank, malformed or wrongly shaped input yields an empty profile,
 * and a single bad field or entry falls back to its default without losing the rest.
 *
 * Caps are applied on [encode]:
 * - `seenAtMs` keeps the [MAX_SEEN] entries with the newest timestamps.
 * - `hiddenIds` keeps the last [MAX_HIDDEN] ids in the set's iteration order. A Kotlin set built
 *   with `+` or `setOf` iterates in insertion order, so that is the most recently hidden ids.
 *   Decoding rebuilds an insertion-ordered set, so the order survives a round trip.
 * - `seenLog` keeps the [MAX_SEEN_LOG] aliases with the newest entries, each stored compactly as
 *   `[atMs, outcome letter]`.
 * - `affinity` keeps the [MAX_AFFINITY] keys with the largest magnitude.
 */
object FeedProfileCodec {
    const val MAX_SEEN = 500
    const val MAX_HIDDEN = 2000
    const val MAX_SEEN_LOG = 3000
    const val MAX_AFFINITY = 300

    private const val LEARNED_GENRE_WEIGHTS = "learnedGenreWeights"
    private const val TYPE_AFFINITY = "typeAffinity"
    private const val EVENT_COUNT = "eventCount"
    private const val SEEN_AT_MS = "seenAtMs"
    private const val HIDDEN_IDS = "hiddenIds"
    private const val SEED_GENRES = "seedGenres"
    private const val LAST_DECAY_MS = "lastDecayMs"
    private const val HOME_FOCUS_DAY = "homeFocusDay"
    private const val HOME_FOCUS_GAINS = "homeFocusGains"
    private const val SEEN_LOG = "seenLog"
    private const val AFFINITY = "affinity"

    private val OUTCOME_CODES = mapOf(
        FeedSeenOutcome.SHOWN to "S",
        FeedSeenOutcome.SKIPPED to "K",
        FeedSeenOutcome.WATCHED to "W",
        FeedSeenOutcome.FINISHED to "F"
    )
    private val OUTCOMES_BY_CODE = OUTCOME_CODES.entries.associate { (outcome, code) -> code to outcome }

    fun encode(profile: FeedProfile): String {
        val root = JsonObject()
        root.add(LEARNED_GENRE_WEIGHTS, doubleMap(profile.learnedGenreWeights))
        root.add(TYPE_AFFINITY, doubleMap(profile.typeAffinity))
        root.addProperty(EVENT_COUNT, profile.eventCount)
        root.add(SEEN_AT_MS, seenMap(profile.seenAtMs))
        root.add(HIDDEN_IDS, hiddenArray(profile.hiddenIds))
        root.add(SEED_GENRES, seedGenreMap(profile.seedGenres))
        root.addProperty(LAST_DECAY_MS, profile.lastDecayMs)
        root.addProperty(HOME_FOCUS_DAY, profile.homeFocusDay)
        root.add(HOME_FOCUS_GAINS, doubleMap(profile.homeFocusGains))
        root.add(SEEN_LOG, seenLogMap(profile.seenLog))
        root.add(AFFINITY, affinityMap(profile.affinity))
        return root.toString()
    }

    fun decode(raw: String?): FeedProfile {
        if (raw.isNullOrBlank()) return FeedProfile()
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull()
        if (root == null || !root.isJsonObject) return FeedProfile()
        val obj = root.asJsonObject
        return FeedProfile(
            learnedGenreWeights = readDoubleMap(obj[LEARNED_GENRE_WEIGHTS]),
            typeAffinity = readDoubleMap(obj[TYPE_AFFINITY]),
            eventCount = readNumber(obj[EVENT_COUNT]) { it.toInt() } ?: 0,
            seenAtMs = readLongMap(obj[SEEN_AT_MS]),
            hiddenIds = readStringSet(obj[HIDDEN_IDS]),
            seedGenres = readSeedGenres(obj[SEED_GENRES]),
            lastDecayMs = readNumber(obj[LAST_DECAY_MS]) { it.toLong() } ?: 0L,
            homeFocusDay = readNumber(obj[HOME_FOCUS_DAY]) { it.toLong() } ?: 0L,
            homeFocusGains = readDoubleMap(obj[HOME_FOCUS_GAINS]),
            seenLog = readSeenLog(obj[SEEN_LOG]),
            affinity = readDoubleMap(obj[AFFINITY])
        )
    }

    private fun doubleMap(values: Map<String, Double>): JsonObject {
        val out = JsonObject()
        values.forEach { (key, value) -> if (value.isFinite()) out.addProperty(key, value) }
        return out
    }

    private fun seenMap(values: Map<String, Long>): JsonObject {
        val out = JsonObject()
        values.entries
            .sortedByDescending { it.value }
            .take(MAX_SEEN)
            .forEach { out.addProperty(it.key, it.value) }
        return out
    }

    private fun seenLogMap(values: Map<String, FeedSeenEntry>): JsonObject {
        val out = JsonObject()
        values.entries
            .sortedByDescending { it.value.atMs }
            .take(MAX_SEEN_LOG)
            .forEach { (alias, entry) ->
                val pair = JsonArray()
                pair.add(entry.atMs)
                pair.add(OUTCOME_CODES.getValue(entry.outcome))
                out.add(alias, pair)
            }
        return out
    }

    private fun affinityMap(values: Map<String, Double>): JsonObject = doubleMap(
        values.entries
            .filter { it.value.isFinite() }
            .sortedByDescending { abs(it.value) }
            .take(MAX_AFFINITY)
            .associate { it.key to it.value }
    )

    private fun hiddenArray(values: Set<String>): JsonArray {
        val out = JsonArray()
        values.toList().takeLast(MAX_HIDDEN).forEach { out.add(it) }
        return out
    }

    private fun seedGenreMap(values: Map<String, List<String>>): JsonObject {
        val out = JsonObject()
        values.forEach { (seed, genres) ->
            val array = JsonArray()
            genres.forEach { array.add(it) }
            out.add(seed, array)
        }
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

    private fun readDoubleMap(element: JsonElement?): Map<String, Double> {
        if (element == null || !element.isJsonObject) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        element.asJsonObject.entrySet().forEach { (key, value) ->
            val number = readNumber(value) { it.toDouble() }
            if (number != null && number.isFinite()) out[key] = number
        }
        return out
    }

    private fun readLongMap(element: JsonElement?): Map<String, Long> {
        if (element == null || !element.isJsonObject) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        element.asJsonObject.entrySet().forEach { (key, value) ->
            readNumber(value) { it.toLong() }?.let { out[key] = it }
        }
        return out
    }

    private fun readSeenLog(element: JsonElement?): Map<String, FeedSeenEntry> {
        if (element == null || !element.isJsonObject) return emptyMap()
        val out = LinkedHashMap<String, FeedSeenEntry>()
        element.asJsonObject.entrySet().forEach { (alias, value) ->
            if (!value.isJsonArray || value.asJsonArray.size() != 2) return@forEach
            val atMs = readNumber(value.asJsonArray[0]) { it.toLong() }
            val outcome = readString(value.asJsonArray[1])?.let(OUTCOMES_BY_CODE::get)
            if (atMs != null && outcome != null) out[alias] = FeedSeenEntry(atMs, outcome)
        }
        return out
    }

    private fun readStringSet(element: JsonElement?): Set<String> {
        if (element == null || !element.isJsonArray) return emptySet()
        val out = LinkedHashSet<String>()
        element.asJsonArray.forEach { item -> readString(item)?.let(out::add) }
        return out
    }

    private fun readSeedGenres(element: JsonElement?): Map<String, List<String>> {
        if (element == null || !element.isJsonObject) return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        element.asJsonObject.entrySet().forEach { (seed, value) ->
            if (value.isJsonArray) out[seed] = value.asJsonArray.mapNotNull(::readString)
        }
        return out
    }
}
