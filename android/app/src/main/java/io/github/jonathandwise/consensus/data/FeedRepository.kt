package io.github.jonathandwise.consensus.data

import kotlinx.serialization.decodeFromString
import android.content.Context
import io.github.jonathandwise.consensus.domain.Ranker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

enum class FeedSource { NETWORK, CACHE, SAMPLE }

data class FeedResult(
    val feed: Feed,
    val source: FeedSource,
    val error: String? = null,
)

class FeedRepository(private val context: Context, val http: OkHttpClient = defaultClient()) {
    private val cacheFile = File(context.filesDir, "feed.json")

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        /** Accepts the Worker's base URL or its /feed URL. */
        fun normalize(url: String): String {
            val u = url.trim().trimEnd('/')
            if (u.isEmpty()) return ""
            val withScheme = if (u.startsWith("http://") || u.startsWith("https://")) u else "https://$u"
            return if (withScheme.endsWith("/feed")) withScheme else "$withScheme/feed"
        }
    }

    suspend fun cached(): Feed? = withContext(Dispatchers.IO) {
        if (!cacheFile.exists()) return@withContext null
        runCatching { FeedJson.decodeFromString<Feed>(cacheFile.readText()) }.getOrNull()
    }

    /** Made-up demo titles, with dates shifted so they always look recent. */
    suspend fun sample(): Feed = withContext(Dispatchers.IO) {
        val feed = context.assets.open("sample_feed.json").bufferedReader().use { FeedJson.decodeFromString<Feed>(it.readText()) }
        val made = Ranker.parseDate(feed.generatedAt) ?: return@withContext feed
        val shift = ChronoUnit.DAYS.between(made, LocalDate.now())
        fun moved(d: String?): String? = Ranker.parseDate(d)?.plusDays(shift)?.toString()
        feed.copy(
            generatedAt = Instant.now().toString(),
            items = feed.items.map { t ->
                t.copy(
                    date = moved(t.date),
                    released = t.released?.let { r -> r.copy(theatrical = moved(r.theatrical), digital = moved(r.digital)) },
                )
            },
        )
    }

    /** Downloads the feed; on failure falls back to the last good copy. */
    suspend fun refresh(url: String): FeedResult = withContext(Dispatchers.IO) {
        val target = normalize(url)
        if (target.isEmpty()) return@withContext FeedResult(sample(), FeedSource.SAMPLE)
        try {
            val req = Request.Builder().url(target).header("Accept", "application/json").build()
            val body = http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw IllegalStateException("Feed returned HTTP ${res.code}")
                res.body?.string() ?: throw IllegalStateException("Empty feed")
            }
            val feed = FeedJson.decodeFromString<Feed>(body)
            if (feed.items.isNotEmpty()) cacheFile.writeText(body)
            FeedResult(feed, FeedSource.NETWORK)
        } catch (e: Exception) {
            val old = cached()
            val msg = e.message ?: e.javaClass.simpleName
            if (old != null) FeedResult(old, FeedSource.CACHE, "Showing saved copy: $msg")
            else FeedResult(Feed(), FeedSource.NETWORK, "Couldn't load the feed: $msg")
        }
    }
}
