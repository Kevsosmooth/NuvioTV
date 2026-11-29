package com.nuvio.tv.data.trailer

import java.net.URI
import java.time.Instant

private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")

internal fun isValidUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url.startsWith("http://") || url.startsWith("https://")
}

internal fun summarizeUrl(url: String): String {
    return runCatching {
        val uri = URI(url)
        val host = uri.host ?: "unknown-host"
        val path = uri.path ?: "/"
        "$host$path"
    }.getOrDefault(url.take(80))
}

internal fun obfuscateYoutubeKey(key: String): String {
    if (key.length <= 4) return "****"
    return "***${key.takeLast(4)}"
}

/**
 * Extracts the YouTube URL expiration timestamp from the `/expire/EPOCH/` path segment.
 */
internal fun extractUrlExpireInstant(source: TrailerPlaybackSource): Instant? {
    val url = source.videoUrl
    val expireRegex = Regex("/expire/(\\d+)/")
    val match = expireRegex.find(url) ?: return null
    val epoch = match.groupValues[1].toLongOrNull() ?: return null
    return Instant.ofEpochSecond(epoch)
}

internal fun extractYouTubeVideoId(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.matches(YOUTUBE_VIDEO_ID_REGEX)) return trimmed

    return runCatching {
        val uri = URI(trimmed)
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return@runCatching null
        when {
            host == "youtu.be" -> {
                val id = uri.path?.trim('/')?.substringBefore('/')?.trim().orEmpty()
                id.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
            }

            host == "youtube.com" || host.endsWith(".youtube.com") -> {
                val path = uri.path.orEmpty()
                val query = uri.rawQuery.orEmpty()

                if (path.startsWith("/watch")) {
                    query.split("&")
                        .asSequence()
                        .mapNotNull { entry ->
                            val index = entry.indexOf('=')
                            if (index <= 0) return@mapNotNull null
                            val key = entry.substring(0, index)
                            val value = entry.substring(index + 1)
                            if (key == "v") value else null
                        }
                        .firstOrNull { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                } else {
                    val segments = path.trim('/').split("/")
                    val candidate = when (segments.firstOrNull()?.lowercase()) {
                        "embed", "shorts", "live" -> segments.getOrNull(1)
                        else -> null
                    }
                    candidate?.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                }
            }

            else -> null
        }
    }.getOrNull()
}
