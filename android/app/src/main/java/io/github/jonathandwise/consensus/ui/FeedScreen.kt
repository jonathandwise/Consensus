package io.github.jonathandwise.consensus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jonathandwise.consensus.data.FeedSource
import io.github.jonathandwise.consensus.domain.Kind
import io.github.jonathandwise.consensus.domain.Ranked
import io.github.jonathandwise.consensus.domain.SortMode
import io.github.jonathandwise.consensus.domain.ViewFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(vm: AppViewModel, listState: LazyListState, onOpen: (String) -> Unit, onTaste: () -> Unit) {
    val state by vm.feed.collectAsStateWithLifecycle()
    val ranked by vm.ranked.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val taste by vm.taste.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Consensus", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                    IconButton(onClick = onTaste) { Icon(Icons.Filled.Settings, contentDescription = "Your taste and settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "filters") { FilterBar(filter) { vm.setFilter(it) } }

            if (state.loading) {
                item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            if (state.source == FeedSource.SAMPLE) {
                item(key = "sample") {
                    Banner("Sample data. These titles are made up so you can try the app. Deploy the feed Worker (see the README) or paste its URL in Settings.")
                }
            }
            state.error?.let { err -> item(key = "error") { Banner(err) } }
            state.feed.note?.let { note -> item(key = "note") { Banner(note) } }

            item(key = "summary") {
                val tasteOn = taste.usePacing || taste.useTone || taste.likedGenres.isNotEmpty()
                val parts = listOfNotNull(
                    "${ranked.size} of ${state.feed.items.size} titles",
                    Formats.ago(state.feed.generatedAt)?.let { "updated $it" },
                    if (filter.sort == SortMode.BEST && !tasteOn) "set your taste for personal ranking" else null,
                )
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            items(ranked, key = { it.title.key }) { r -> TitleCard(r) { onOpen(r.title.key) } }

            if (!state.loading && ranked.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (state.feed.items.isEmpty()) "Nothing in the feed yet." else "Nothing matches your filters.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = if (state.feed.items.isEmpty()) ({ vm.refresh() }) else onTaste) {
                            Text(if (state.feed.items.isEmpty()) "Try again" else "Adjust your taste")
                        }
                    }
                }
            }

            item(key = "credits") {
                Text(
                    "Data from TMDB, MDBList and Trakt. Streaming data by JustWatch. Summaries are AI-generated from public reviews and comments.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun FilterBar(filter: ViewFilter, onChange: (ViewFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Kind.entries.forEach { k ->
                FilterChip(selected = filter.kind == k, onClick = { onChange(filter.copy(kind = k)) }, label = { Text(k.label) })
            }
            Spacer(Modifier.width(6.dp))
            listOf(30, 60, 90).forEach { d ->
                FilterChip(selected = filter.windowDays == d, onClick = { onChange(filter.copy(windowDays = d)) }, label = { Text("${d}d") })
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SortMode.entries.forEach { s ->
                FilterChip(selected = filter.sort == s, onClick = { onChange(filter.copy(sort = s)) }, label = { Text(s.label) })
            }
        }
    }
}

@Composable
private fun Banner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TitleCard(r: Ranked, onClick: () -> Unit) {
    val t = r.title
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(10.dp)) {
            Poster(t, width = 72.dp, height = 108.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            Formats.metaLine(t),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ScoreBadge(r.consensus, early = r.early)
                }
                val badges = listOfNotNull(
                    r.match?.let { "Fits you $it%" },
                    if (r.early) "Early ratings" else null,
                    if (t.scores.split) "Critics ≠ audiences" else null,
                )
                if (badges.isNotEmpty()) {
                    Text(
                        badges.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (r.match != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                t.ai?.verdict?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val praise = t.ai?.praise.orEmpty().take(3)
                val bad = t.ai?.dealbreakers.orEmpty().take(2)
                if (praise.isNotEmpty() || bad.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        praise.forEach { Tag(it, TagKind.GOOD) }
                        bad.forEach { Tag(it, TagKind.BAD) }
                    }
                }
                val streams = t.providers?.stream.orEmpty()
                if (streams.isNotEmpty()) ProviderLogos(streams)
            }
        }
    }
}
