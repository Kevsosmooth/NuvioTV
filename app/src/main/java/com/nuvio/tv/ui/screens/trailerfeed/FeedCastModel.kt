package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.domain.model.Meta

/** One cast card: [role] is the character, [photo] may be missing (add-on members often have none). */
data class FeedCastPerson(
    val name: String,
    val role: String? = null,
    val photo: String? = null
)

/** What the cast panel shows for the current title. The Cast button appears only when [hasPeople]. */
data class FeedCastModel(
    val people: List<FeedCastPerson> = emptyList(),
    val directors: List<String> = emptyList()
) {
    val hasPeople: Boolean get() = people.isNotEmpty()
}

internal const val FEED_CAST_MAX_PEOPLE = 20

/** Crew roles the mapper prepends to castMembers; the panel shows them in the director line instead. */
private val CrewRoles = setOf("director", "writer", "creator")

/**
 * The cast panel model for [meta]: the rich castMembers (crew separated out) when there are any,
 * else the plain cast names without photos; the director line comes from meta.director.
 */
fun feedCastOf(meta: Meta): FeedCastModel {
    val members = meta.castMembers
        .filter { member -> member.name.isNotBlank() && !isCrew(member.character) }
        .map { member ->
            FeedCastPerson(
                name = member.name.trim(),
                role = member.character?.trim()?.takeIf { it.isNotEmpty() },
                photo = member.photo?.takeIf { it.isNotBlank() }
            )
        }
    val people = members.ifEmpty {
        meta.cast.map { it.trim() }.filter { it.isNotEmpty() }.map { FeedCastPerson(name = it) }
    }
    return FeedCastModel(
        people = people.distinctBy { it.name to it.role }.take(FEED_CAST_MAX_PEOPLE),
        directors = meta.director.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    )
}

private fun isCrew(character: String?): Boolean = character?.trim()?.lowercase() in CrewRoles
