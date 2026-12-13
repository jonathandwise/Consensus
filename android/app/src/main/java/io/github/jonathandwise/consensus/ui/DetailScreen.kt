package io.github.jonathandwise.consensus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.jonathandwise.consensus.data.Images
import io.github.jonathandwise.consensus.data.Provider
import io.github.jonathandwise.consensus.data.Title
import io.github.jonathandwise.consensus.domain.Flags
import io.github.jonathandwise.consensus.domain.Ranker
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: AppViewModel, t: Title, onBack: () -> Unit) {
    val taste by vm.taste.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val consensus = Ranker.consensus(t, taste.criticWeight)
    val match = Ranker.match(t, taste)
    val early = Ranker.isEarly(t)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            Images.backdrop(t.backdrop)?.let { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(180.dp).padding(bottom = 12.dp),
                )
            }

            Row {
                Poster(t, width = 100.dp, height = 150.dp, size = "w342")
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(Formats.metaLine(t), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val facts = listOfNotNull(
                        t.cert?.takeIf { it.isNotBlank() },
                        t.runtime?.let { if (t.isMovie) "${it / 60}h ${it % 60}m" else "~$it min episodes" },
                        t.status?.takeIf { !t.isMovie },
                    )
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Formats.releaseLine(t)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(t.genres.joinToString(", "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ---------- consensus ----------
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScoreBadge(consensus, size = 64.dp, early = early)
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val sub = listOfNotNull(
                        t.scores.critic?.let { "Critics $it" },
                        t.scores.audience?.let { "Audiences $it" },
                    ).joinToString(" · ").ifBlank { "No scores yet" }
                    Text(sub, style = MaterialTheme.typography.titleSmall)
                    Text(
                        when {
                            early -> "Early: only a few ratings so far"
                            t.scores.confidence >= 0.7 -> "Solid consensus from many ratings"
                            else -> "Moderate number of ratings"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (t.scores.split) Text("Critics and audiences disagree", style = MaterialTheme.typography.labelMedium, color = Palette.mid)
                    if (t.scores.scope == "series") Text("Scores cover the whole series", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    match?.let { Text("Fits your taste: ${(it * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                }
            }

            // ---------- AI summary ----------
            val ai = t.ai
            if (ai != null && !ai.lowData && ai.verdict.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ai.verdict, style = MaterialTheme.typography.bodyLarge)
                        if (ai.praise.isNotEmpty()) {
                            Text("People praise", style = MaterialTheme.typography.labelLarge, color = Palette.good)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ai.praise.forEach { Tag(it, TagKind.GOOD) }
                            }
                        }
                        if (ai.dealbreakers.isNotEmpty()) {
                            Text("Possible deal-breakers", style = MaterialTheme.typography.labelLarge, color = Palette.low)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ai.dealbreakers.forEach { Tag(it, TagKind.BAD) }
                            }
                        }
                        if (ai.divisive) Text("Reactions are sharply split.", style = MaterialTheme.typography.labelMedium, color = Palette.mid)
                        Text(
                            "AI summary of ${ai.basedOn} reviews and comments${ai.at?.let { ", ${Formats.date(it)}" } ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (ai == null) "Review summary coming soon." else "Not enough reviews yet for a summary.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (ai != null) {
                SectionTitle("Feel")
                TraitBar("Slow-burn", "Fast-paced", ai.pacing, if (taste.usePacing) taste.pacing else null)
                Spacer(Modifier.height(8.dp))
                TraitBar("Dark & heavy", "Light & funny", ai.tone, if (taste.useTone) taste.tone else null)
                if (taste.usePacing || taste.useTone) {
                    Text("Teal = this title · amber = your setting", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (t.flags.isNotEmpty()) {
                SectionTitle("Heads-up")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    t.flags.forEach { Tag(Flags.label(it), TagKind.NOTE) }
                }
            }

            // ---------- where to watch ----------
            val p = t.providers
            SectionTitle("Where to watch (US)")
            if (p == null || (p.stream.isEmpty() && p.rent.isEmpty() && p.buy.isEmpty())) {
                Text(if (t.isMovie) "Not streaming or for rent yet (may still be in theaters)." else "No streaming info yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                ProviderGroup("Stream", p.stream)
                ProviderGroup("Rent", p.rent)
                ProviderGroup("Buy", p.buy)
                p.link?.let { link ->
                    OutlinedButton(onClick = { uri.openUri(link) }, modifier = Modifier.padding(top = 6.dp)) { Text("All options") }
                }
            }

            // ---------- scores by source ----------
            if (t.scores.sources.isNotEmpty()) {
                SectionTitle("Scores")
                t.scores.sources.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(10.dp)) {}
                        Column(Modifier.weight(1f)) {
                            Text(s.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                listOfNotNull(if (s.kind == "critic") "Critics" else "Audience", Formats.votes(s.votes)?.let { "$it ${if (s.kind == "critic") "reviews" else "votes"}" }).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(s.display, style = MaterialTheme.typography.titleSmall, color = Palette.forScore(s.score))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            if (t.overview.isNotBlank()) {
                SectionTitle("Story")
                Text(t.overview, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                t.tmdbUrl?.let { link -> OutlinedButton(onClick = { uri.openUri(link) }) { Text("TMDB") } }
                t.imdbId?.let { id -> OutlinedButton(onClick = { uri.openUri("https://www.imdb.com/title/$id/") }) { Text("IMDb") } }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming data by JustWatch.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProviderGroup(label: String, list: List<Provider>) {
    if (list.isEmpty()) return
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
        Column {
            ProviderLogos(list, size = 30.dp, max = 6)
            Text(
                list.take(4).joinToString(", ") { it.name },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
