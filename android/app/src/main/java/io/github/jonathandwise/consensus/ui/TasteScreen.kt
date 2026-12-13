package io.github.jonathandwise.consensus.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jonathandwise.consensus.domain.Flags
import io.github.jonathandwise.consensus.domain.Taste
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasteScreen(vm: AppViewModel, onBack: () -> Unit) {
    val saved by vm.taste.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()
    val services by vm.services.collectAsStateWithLifecycle()
    val urlOverride by vm.feedUrlOverride.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Local copy so sliders move smoothly; saved when a gesture ends or a toggle changes.
    var t by remember(saved) { mutableStateOf(saved) }
    fun commit(n: Taste) {
        t = n
        vm.setTaste(n)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Your taste") },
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
                .padding(start = 16.dp, end = 16.dp, bottom = 40.dp),
        ) {
            Hint("Ranking happens on your phone using these settings. Nothing about you is sent anywhere.")

            SectionTitle("Pacing")
            ToggleRow("Rank by pacing", t.usePacing) { commit(t.copy(usePacing = it)) }
            Slider(
                value = t.pacing,
                onValueChange = { t = t.copy(pacing = it) },
                onValueChangeFinished = { vm.setTaste(t) },
                valueRange = 0f..100f,
                enabled = t.usePacing,
            )
            Ends("Slow-burn", "Fast-paced")

            SectionTitle("Tone")
            ToggleRow("Rank by tone", t.useTone) { commit(t.copy(useTone = it)) }
            Slider(
                value = t.tone,
                onValueChange = { t = t.copy(tone = it) },
                onValueChangeFinished = { vm.setTaste(t) },
                valueRange = 0f..100f,
                enabled = t.useTone,
            )
            Ends("Dark & heavy", "Light & funny")

            SectionTitle("Whose opinion counts more")
            Slider(
                value = t.criticWeight,
                onValueChange = { t = t.copy(criticWeight = it) },
                onValueChangeFinished = { vm.setTaste(t) },
                valueRange = 0f..1f,
                steps = 9,
            )
            Ends("Audiences", "Critics")
            Hint("Now: ${(t.criticWeight * 100).roundToInt()}% critics, ${100 - (t.criticWeight * 100).roundToInt()}% audiences.")

            SectionTitle("Genres")
            Hint("Tap once to prefer, twice to hide, three times to reset.")
            if (genres.isEmpty()) Hint("Genres appear once the feed has loaded.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                genres.forEach { g ->
                    val liked = g in t.likedGenres
                    val avoided = g in t.avoidedGenres
                    FilterChip(
                        selected = liked || avoided,
                        onClick = {
                            commit(
                                when {
                                    liked -> t.copy(likedGenres = t.likedGenres - g, avoidedGenres = t.avoidedGenres + g)
                                    avoided -> t.copy(avoidedGenres = t.avoidedGenres - g)
                                    else -> t.copy(likedGenres = t.likedGenres + g)
                                },
                            )
                        },
                        label = { Text(if (liked) "+ $g" else if (avoided) "− $g" else g) },
                        colors = if (avoided) {
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Palette.low.copy(alpha = 0.18f),
                                selectedLabelColor = Palette.low,
                            )
                        } else {
                            FilterChipDefaults.filterChipColors()
                        },
                    )
                }
            }

            SectionTitle("Hide titles flagged for")
            Hint("Flags come from what reviewers mention, plus language and show status.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Flags.labels.forEach { (key, label) ->
                    val on = key in t.hiddenFlags
                    FilterChip(
                        selected = on,
                        onClick = { commit(t.copy(hiddenFlags = if (on) t.hiddenFlags - key else t.hiddenFlags + key)) },
                        label = { Text(label) },
                    )
                }
            }

            SectionTitle("My streaming services")
            if (services.isEmpty()) Hint("Services appear once the feed has loaded.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                services.forEach { p ->
                    val on = p.id in t.myServices
                    FilterChip(
                        selected = on,
                        onClick = { commit(t.copy(myServices = if (on) t.myServices - p.id else t.myServices + p.id)) },
                        label = { Text(p.name) },
                    )
                }
            }
            ToggleRow("Only show what I can stream", t.onlyMyServices) { commit(t.copy(onlyMyServices = it)) }

            SectionTitle("Quality bar")
            Slider(
                value = t.minScore,
                onValueChange = { t = t.copy(minScore = it) },
                onValueChangeFinished = { vm.setTaste(t) },
                valueRange = 0f..90f,
                steps = 17,
            )
            Hint(if (t.minScore < 1f) "Showing every score." else "Hiding titles scored below ${t.minScore.roundToInt()}.")
            ToggleRow("Hide titles with too few ratings", t.hideEarly) { commit(t.copy(hideEarly = it)) }

            OutlinedButton(onClick = { commit(Taste()) }, modifier = Modifier.padding(top = 12.dp)) { Text("Reset taste") }

            // ---------- feed + app ----------
            SectionTitle("Feed")
            var url by remember(urlOverride) { mutableStateOf(urlOverride) }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Feed URL (your Worker)") },
                placeholder = { Text(vm.builtInFeedUrl.ifBlank { "https://consensus.<you>.workers.dev" }) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Hint(
                if (vm.builtInFeedUrl.isBlank()) "No feed URL is built in yet; paste your Worker's URL. Leave empty to see sample data."
                else "Leave empty to use the built-in feed: ${vm.builtInFeedUrl}",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setFeedUrl(url) }) { Text("Save and reload") }
                if (urlOverride.isNotBlank()) OutlinedButton(onClick = { vm.setFeedUrl("") }) { Text("Use built-in") }
            }

            SectionTitle("App")
            Hint("Version ${vm.installedVersion}")
            if (vm.updatesEnabled) {
                OutlinedButton(onClick = {
                    vm.checkForUpdate(true) { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                }) { Text("Check for updates") }
            }

            SectionTitle("About")
            Hint(
                "Consensus lists movies and shows released in the last 90 days and ranks them by what critics and audiences " +
                    "actually say, not by what a streaming service wants to promote. Scores come from MDBList (Rotten Tomatoes, " +
                    "Metacritic, IMDb, Letterboxd, Trakt) and TMDB. Praise, deal-breakers, pacing and tone are written once per " +
                    "title by an AI model reading TMDB reviews and Trakt comments, so they can be wrong.",
            )
            Spacer(Modifier.height(8.dp))
            Hint("This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming availability by JustWatch.")
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Ends(left: String, right: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(left, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(right, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
