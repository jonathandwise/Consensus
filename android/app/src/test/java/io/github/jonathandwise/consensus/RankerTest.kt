package io.github.jonathandwise.consensus

import kotlinx.serialization.decodeFromString
import io.github.jonathandwise.consensus.data.Feed
import io.github.jonathandwise.consensus.data.FeedJson
import io.github.jonathandwise.consensus.domain.Kind
import io.github.jonathandwise.consensus.domain.Ranker
import io.github.jonathandwise.consensus.domain.SortMode
import io.github.jonathandwise.consensus.domain.Taste
import io.github.jonathandwise.consensus.domain.ViewFilter
import io.github.jonathandwise.consensus.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class RankerTest {
    private fun load(path: String): Feed = FeedJson.decodeFromString(File(path).readText())

    // The Worker's own test pipeline wrote this file, so this checks the app can read real Worker output.
    private val workerFeed by lazy { load("src/test/resources/worker_feed.json") }
    private val sampleFeed by lazy { load("src/main/assets/sample_feed.json") }
    private val workerDay = LocalDate.of(2026, 12, 12)

    @Test
    fun parsesWorkerFeed() {
        assertEquals(workerFeed.count, workerFeed.items.size)
        val m = workerFeed.items.first { it.key == "movie:101" }
        assertEquals("Movie 101", m.title)
        assertNotNull(m.ai)
        assertTrue(m.ai!!.praise.isNotEmpty())
        assertTrue(m.scores.sources.isNotEmpty())
        assertEquals("Netflix", m.providers!!.stream.first().name)
        val show = workerFeed.items.first { it.key == "tv:251" }
        assertEquals("Season 2", show.seasonLabel)
    }

    @Test
    fun parsesSampleFeed() {
        assertTrue(sampleFeed.items.size >= 5)
        assertTrue(sampleFeed.items.all { it.title.startsWith("Sample:") })
    }

    @Test
    fun consensusBlendsCriticsAndAudiences() {
        val t = sampleFeed.items.first { it.title.contains("Turbo") } // critics 58, audiences 79
        assertEquals(79, Ranker.consensus(t, 0f))
        assertEquals(58, Ranker.consensus(t, 1f))
        assertEquals(69, Ranker.consensus(t, 0.5f))
    }

    @Test
    fun tasteChangesTheOrder() {
        val today = Ranker.parseDate(sampleFeed.generatedAt)!!
        val fast = Taste(usePacing = true, pacing = 95f, useTone = true, tone = 85f)
        val slow = Taste(usePacing = true, pacing = 20f, useTone = true, tone = 30f)
        val byFast = Ranker.rank(sampleFeed.items, fast, ViewFilter(), today).map { it.title.title }
        val bySlow = Ranker.rank(sampleFeed.items, slow, ViewFilter(), today).map { it.title.title }
        assertTrue(byFast.indexOf("Sample: Turbo Tuesday") < byFast.indexOf("Sample: The Lantern Keeper"))
        assertTrue(bySlow.indexOf("Sample: The Lantern Keeper") < bySlow.indexOf("Sample: Turbo Tuesday"))
    }

    @Test
    fun filtersHideWhatThePersonAsked() {
        val today = Ranker.parseDate(sampleFeed.generatedAt)!!
        val taste = Taste(avoidedGenres = setOf("Horror"), hiddenFlags = setOf("subtitles"), hideEarly = true)
        val shown = Ranker.rank(sampleFeed.items, taste, ViewFilter(), today).map { it.title.title }
        assertFalse(shown.contains("Sample: Echo Chamber"))
        assertFalse(shown.contains("Sample: Paper Moons"))
        assertFalse(shown.contains("Sample: Launch Window"))
        val tvOnly = Ranker.rank(sampleFeed.items, Taste(), ViewFilter(kind = Kind.TV), today)
        assertTrue(tvOnly.all { !it.title.isMovie })
        val recent = Ranker.rank(sampleFeed.items, Taste(), ViewFilter(windowDays = 30), today)
        assertFalse(recent.any { it.title.title == "Sample: Paper Moons" }) // 70 days old
    }

    @Test
    fun onlyMyServicesAndMinimumScore() {
        val today = Ranker.parseDate(sampleFeed.generatedAt)!!
        val flix = sampleFeed.items.flatMap { it.providers?.stream.orEmpty() }.first { it.name == "FlixHub" }.id
        val mine = Ranker.rank(sampleFeed.items, Taste(myServices = setOf(flix), onlyMyServices = true), ViewFilter(), today)
        assertTrue(mine.isNotEmpty())
        assertTrue(mine.all { r -> r.title.providers!!.stream.any { it.id == flix } })
        val strict = Ranker.rank(sampleFeed.items, Taste(minScore = 80f), ViewFilter(sort = SortMode.CONSENSUS), today)
        assertTrue(strict.all { (it.consensus ?: 100) >= 80 })
        assertTrue(strict.zipWithNext().all { (a, b) -> (a.consensus ?: -1) >= (b.consensus ?: -1) })
    }

    @Test
    fun workerFeedRanksWithoutErrors() {
        val r = Ranker.rank(workerFeed.items, Taste(usePacing = true, pacing = 30f), ViewFilter(), workerDay)
        assertEquals(workerFeed.items.size, r.size)
        assertNull(Ranker.match(workerFeed.items.first(), Taste()))
    }

    @Test
    fun versionCompare() {
        assertTrue(Updater.compare("1.0.12", "1.0.9") > 0)
        assertEquals(0, Updater.compare("1.0.3", "1.0.3"))
        assertTrue(Updater.compare("1.0.3", "1.0.0-dev") > 0)
        assertEquals("Fixed it", Updater.cleanNotes("Fixed it\nCo-Authored-By: x\n---\nfooter"))
    }
}
