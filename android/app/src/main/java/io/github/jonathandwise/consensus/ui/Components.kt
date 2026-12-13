package io.github.jonathandwise.consensus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.jonathandwise.consensus.data.Images
import io.github.jonathandwise.consensus.data.Provider
import io.github.jonathandwise.consensus.data.Title
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ScoreBadge(score: Int?, size: Dp = 46.dp, early: Boolean = false) {
    val color = Palette.forScore(score)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(if (early) 1.dp else 2.dp, color.copy(alpha = if (early) 0.5f else 1f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = score?.toString() ?: "–",
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.38f).sp,
        )
    }
}

@Composable
fun Poster(title: Title, width: Dp, height: Dp, size: String = "w185") {
    val shape = RoundedCornerShape(8.dp)
    val url = Images.poster(title.poster, size)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = "${title.title} poster",
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(width).height(height),
            )
        } else {
            Text(
                text = title.title.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

enum class TagKind { GOOD, BAD, NOTE }

@Composable
fun Tag(text: String, kind: TagKind) {
    val color = when (kind) {
        TagKind.GOOD -> Palette.good
        TagKind.BAD -> Palette.low
        TagKind.NOTE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = color.copy(alpha = 0.12f),
        contentColor = color,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun ProviderLogos(providers: List<Provider>, size: Dp = 22.dp, max: Int = 5) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        providers.take(max).forEach { p ->
            val url = Images.logo(p.logo)
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = p.name,
                    modifier = Modifier.size(size).clip(RoundedCornerShape(5.dp)),
                )
            }
        }
        if (providers.size > max) {
            Text("+${providers.size - max}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A labelled 0-100 scale with this title's position and (optionally) the person's preference. */
@Composable
fun TraitBar(left: String, right: String, value: Int, you: Float?) {
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(18.dp),
        ) {
            val w = maxWidth
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            if (you != null) {
                Marker(Palette.you, (w - 14.dp) * (you / 100f))
            }
            Marker(MaterialTheme.colorScheme.primary, (w - 14.dp) * (value / 100f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(left, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(right, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Marker(color: Color, x: Dp) {
    Box(
        Modifier
            .offset(x = x, y = 2.dp)
            .size(14.dp)
            .clip(CircleShape)
            .background(color)
            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

object Formats {
    private val day = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val dayYear = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun date(iso: String?): String? = try {
        iso?.let {
            val d = LocalDate.parse(it.take(10))
            if (d.year == LocalDate.now().year) d.format(day) else d.format(dayYear)
        }
    } catch (e: Exception) {
        null
    }

    fun ago(iso: String?): String? = try {
        iso?.let {
            val mins = Duration.between(Instant.parse(it), Instant.now()).toMinutes()
            when {
                mins < 2 -> "just now"
                mins < 60 -> "$mins min ago"
                mins < 48 * 60 -> "${mins / 60} h ago"
                else -> "${mins / 1440} days ago"
            }
        }
    } catch (e: Exception) {
        null
    }

    fun votes(n: Long?): String? = n?.let {
        when {
            it >= 1_000_000 -> String.format(Locale.US, "%.1fM", it / 1_000_000.0)
            it >= 1_000 -> String.format(Locale.US, "%.1fk", it / 1_000.0)
            else -> it.toString()
        }
    }

    fun metaLine(t: Title): String {
        val kind = if (t.isMovie) "Movie" else "TV"
        val when_ = t.seasonLabel ?: if (!t.isMovie) "New series" else t.year?.toString()
        val genres = t.genres.take(2).joinToString(", ")
        return listOfNotNull(kind, when_, genres.ifBlank { null }).joinToString(" · ")
    }

    fun releaseLine(t: Title): String? {
        if (t.isMovie) {
            val th = date(t.released?.theatrical)
            val dg = date(t.released?.digital)
            val parts = listOfNotNull(th?.let { "In theaters $it" }, dg?.let { "Digital $it" })
            return parts.joinToString(" · ").ifBlank { date(t.date)?.let { "Released $it" } }
        }
        val premiered = date(t.date) ?: return null
        val eps = t.episodes?.let { " · $it episodes" } ?: ""
        return "Premiered $premiered$eps"
    }
}
