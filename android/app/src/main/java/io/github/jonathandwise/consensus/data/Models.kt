package io.github.jonathandwise.consensus.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Mirrors the records the Cloudflare Worker writes (worker/src/pipeline.js, buildRecord).

@Serializable
data class Feed(
    val v: Int = 1,
    val generatedAt: String? = null,
    val region: String = "US",
    val windowDays: Int = 90,
    val count: Int = 0,
    val items: List<Title> = emptyList(),
    val note: String? = null,
)

@Serializable
data class Title(
    val key: String,
    val type: String,
    val tmdbId: Int,
    val imdbId: String? = null,
    val title: String,
    val year: Int? = null,
    val date: String? = null,
    val released: Released? = null,
    val season: Int? = null,
    val seasonLabel: String? = null,
    val episodes: Int? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String = "",
    val genres: List<String> = emptyList(),
    val runtime: Int? = null,
    val cert: String? = null,
    val status: String? = null,
    val lang: String? = null,
    val pop: Double = 0.0,
    val scores: Scores = Scores(),
    val ai: AiSummary? = null,
    val flags: List<String> = emptyList(),
    val providers: Providers? = null,
    val tmdbUrl: String? = null,
    val updated: String? = null,
) {
    val isMovie: Boolean get() = type == "movie"
}

@Serializable
data class Released(val theatrical: String? = null, val digital: String? = null)

@Serializable
data class Scores(
    val critic: Int? = null,
    val audience: Int? = null,
    val confidence: Double = 0.0,
    val split: Boolean = false,
    val scope: String = "title",
    val sources: List<ScoreSource> = emptyList(),
)

@Serializable
data class ScoreSource(
    val s: String,
    val label: String,
    val kind: String,
    val score: Int,
    val display: String,
    val votes: Long? = null,
)

@Serializable
data class AiSummary(
    val verdict: String = "",
    val praise: List<String> = emptyList(),
    val dealbreakers: List<String> = emptyList(),
    val pacing: Int = 50,
    val tone: Int = 50,
    val flags: List<String> = emptyList(),
    val divisive: Boolean = false,
    val lowData: Boolean = false,
    val model: String? = null,
    val basedOn: Int = 0,
    val at: String? = null,
)

@Serializable
data class Providers(
    val stream: List<Provider> = emptyList(),
    val rent: List<Provider> = emptyList(),
    val buy: List<Provider> = emptyList(),
    val link: String? = null,
)

@Serializable
data class Provider(val id: Int, val name: String, val logo: String? = null)

val FeedJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

object Images {
    private const val BASE = "https://image.tmdb.org/t/p/"
    fun poster(path: String?, size: String = "w185"): String? = path?.let { BASE + size + it }
    fun backdrop(path: String?): String? = path?.let { BASE + "w780" + it }
    fun logo(path: String?): String? = path?.let { BASE + "w92" + it }
}
