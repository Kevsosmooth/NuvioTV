package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCastModelTest {
    @Test
    fun castMembersWinAndCrewMovesToTheDirectorLine() {
        val model = feedCastOf(
            meta(
                director = listOf("Jane Roe"),
                cast = listOf("Plain Name"),
                castMembers = listOf(
                    MetaCastMember(name = "Jane Roe", character = "Director"),
                    MetaCastMember(name = "Sam Pen", character = "Writer"),
                    MetaCastMember(name = "Ann Lead", character = "Hero", photo = "https://img/ann.jpg", tmdbId = 7),
                    MetaCastMember(name = "Jane Roe", character = "Mentor")
                )
            )
        )

        assertEquals(
            listOf(
                FeedCastPerson(name = "Ann Lead", role = "Hero", photo = "https://img/ann.jpg"),
                FeedCastPerson(name = "Jane Roe", role = "Mentor")
            ),
            model.people
        )
        assertEquals(listOf("Jane Roe"), model.directors)
        assertTrue(model.hasPeople)
    }

    @Test
    fun plainCastNamesAreTheFallbackWithoutPhotos() {
        val model = feedCastOf(
            meta(
                cast = listOf(" Ann Lead ", "", "Bo Side", "Bo Side"),
                castMembers = listOf(MetaCastMember(name = "Jane Roe", character = "Director"))
            )
        )

        assertEquals(listOf(FeedCastPerson("Ann Lead"), FeedCastPerson("Bo Side")), model.people)
    }

    @Test
    fun addOnMembersWithoutIdOrPhotoStillShow() {
        val model = feedCastOf(meta(castMembers = listOf(MetaCastMember(name = "Add On", character = " "))))

        assertEquals(listOf(FeedCastPerson(name = "Add On")), model.people)
    }

    @Test
    fun aTitleWithoutCastHasNoPanelEvenWithADirector() {
        val model = feedCastOf(meta(director = listOf("Jane Roe")))

        assertFalse(model.hasPeople)
        assertEquals(listOf("Jane Roe"), model.directors)
    }

    @Test
    fun peopleAreCapped() {
        val model = feedCastOf(meta(cast = (1..40).map { "Actor $it" }))

        assertEquals(FEED_CAST_MAX_PEOPLE, model.people.size)
        assertEquals("Actor 1", model.people.first().name)
    }

    private fun meta(
        director: List<String> = emptyList(),
        cast: List<String> = emptyList(),
        castMembers: List<MetaCastMember> = emptyList()
    ) = Meta(
        id = "tt0000001",
        type = ContentType.MOVIE,
        name = "Sample",
        poster = null,
        posterShape = PosterShape.LANDSCAPE,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = null,
        genres = emptyList(),
        runtime = null,
        director = director,
        cast = cast,
        castMembers = castMembers,
        videos = emptyList(),
        country = null,
        awards = null,
        language = null,
        links = emptyList()
    )
}
