package io.github.jonathandwise.consensus.domain

import io.github.jonathandwise.consensus.data.Title
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything the person has set on the Taste screen. Ranking happens on the phone, from these. */
data class Taste(
    val usePacing: Boolean = false,
    val pacing: Float = 50f,
    val useTone: Boolean = false,
    val tone: Float = 50f,
    val criticWeight: Float = 0.5f, // 0 = audiences only, 1 = critics only
    val likedGenres: Set<String> = emptySet(),
    val avoidedGenres: Set<String> = emptySet(),
    val hiddenFlags: Set<String> = emptySet(),
    val myServices: Set<Int> = emptySet(),
    val onlyMyServices: Boolean = false,
    val minScore: Float = 0f,
    val hideEarly: Boolean = false,
)

enum class Kind(val label: String) { ALL("All"), MOVIES("Movies"), TV("TV") }

enum class SortMode(val label: String) { BEST("Best for me"), CONSENSUS("Top rated"), NEWEST("Newest") }

data class ViewFilter(
    val kind: Kind = Kind.ALL,
    val windowDays: Int = 90,
    val sort: SortMode = SortMode.BEST,
)

data class Ranked(
    val title: Title,
    val consensus: Int?,
    val match: Int?, // 0-100, null when no taste settings apply
    val early: Boolean,
    val rank: Float,
)

object Ranker {
    private const val NEUTRAL = 55f

    fun consensus(t: Title, criticWeight: Float): Int? {
        val c = t.scores.critic
        val a = t.scores.audience
        return when {
            c != null && a != null -> (criticWeight * c + (1 - criticWeight) * a).roundToInt()
            c != null -> c
            a != null -> a
            else -> null
        }
    }

    /** How well a title fits the person's taste, 0..1, or null if nothing to compare. */
    fun match(t: Title, taste: Taste): Float? {
        var sum = 0f
        var n = 0f
        val ai = t.ai
        if (taste.usePacing && ai != null) {
            sum += 1f - abs(taste.pacing - ai.pacing) / 100f
            n += 1f
        }
        if (taste.useTone && ai != null) {
            sum += 1f - abs(taste.tone - ai.tone) / 100f
            n += 1f
        }
        if (taste.likedGenres.isNotEmpty()) {
            sum += if (t.genres.any { it in taste.likedGenres }) 1f else 0.35f
            n += 1f
        }
        return if (n == 0f) null else sum / n
    }

    fun isEarly(t: Title): Boolean = t.scores.confidence < 0.3 || (t.scores.critic == null && t.scores.audience == null)

    /** Why a title is hidden by the person's settings, or null if it should show. */
    fun hiddenBy(t: Title, taste: Taste, consensus: Int?): String? {
        t.genres.firstOrNull { it in taste.avoidedGenres }?.let { return "Genre: $it" }
        t.flags.firstOrNull { it in taste.hiddenFlags }?.let { return Flags.label(it) }
        if (taste.onlyMyServices && taste.myServices.isNotEmpty()) {
            val streams = t.providers?.stream.orEmpty().map { it.id }
            if (streams.none { it in taste.myServices }) return "Not on your services"
        }
        if (taste.hideEarly && isEarly(t)) return "Too few ratings yet"
        if (consensus != null && consensus < taste.minScore) return "Below your minimum score"
        return null
    }

    fun rank(items: List<Title>, taste: Taste, filter: ViewFilter, today: LocalDate): List<Ranked> {
        val from = today.minusDays(filter.windowDays.toLong())
        return items.asSequence()
            .filter {
                when (filter.kind) {
                    Kind.ALL -> true
                    Kind.MOVIES -> it.isMovie
                    Kind.TV -> !it.isMovie
                }
            }
            .filter { t -> parseDate(t.date)?.let { !it.isBefore(from) } ?: true }
            .mapNotNull { t ->
                val c = consensus(t, taste.criticWeight)
                if (hiddenBy(t, taste, c) != null) return@mapNotNull null
                val m = match(t, taste)
                val early = isEarly(t)
                // Thin evidence pulls a score toward neutral so 3 rave reviews don't top the list.
                val adjusted = c?.let { NEUTRAL + (it - NEUTRAL) * (0.6f + 0.4f * t.scores.confidence.toFloat()) } ?: (NEUTRAL - 10f)
                val rank = when (filter.sort) {
                    SortMode.BEST -> if (m != null) 0.55f * adjusted + 0.45f * (m * 100f) else adjusted
                    SortMode.CONSENSUS -> (c ?: -1).toFloat()
                    SortMode.NEWEST -> (parseDate(t.date)?.toEpochDay() ?: 0L).toFloat()
                }
                Ranked(t, c, m?.let { (it * 100).roundToInt() }, early, rank)
            }
            .sortedWith(compareByDescending<Ranked> { it.rank }.thenByDescending { it.title.pop })
            .toList()
    }

    fun parseDate(s: String?): LocalDate? = try {
        s?.let { LocalDate.parse(it.take(10)) }
    } catch (e: Exception) {
        null
    }
}
