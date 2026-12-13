package io.github.jonathandwise.consensus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jonathandwise.consensus.ui.AppViewModel
import io.github.jonathandwise.consensus.ui.ConsensusTheme
import io.github.jonathandwise.consensus.ui.DetailScreen
import io.github.jonathandwise.consensus.ui.FeedScreen
import io.github.jonathandwise.consensus.ui.TasteScreen
import io.github.jonathandwise.consensus.ui.UpdateState

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ConsensusTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ConsensusApp(vm)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }
}

@Composable
private fun ConsensusApp(vm: AppViewModel) {
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showTaste by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val openTitle = openKey?.let { vm.find(it) }

    when {
        showTaste -> {
            BackHandler { showTaste = false }
            TasteScreen(vm, onBack = { showTaste = false })
        }
        openTitle != null -> {
            BackHandler { openKey = null }
            DetailScreen(vm, openTitle, onBack = { openKey = null })
        }
        else -> FeedScreen(vm, listState, onOpen = { openKey = it }, onTaste = { showTaste = true })
    }

    UpdateDialog(vm)
}

@Composable
private fun UpdateDialog(vm: AppViewModel) {
    val state by vm.update.collectAsStateWithLifecycle()
    when (val u = state) {
        UpdateState.None -> Unit
        is UpdateState.Offer -> AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Update available") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Version ${u.info.version} · you have ${vm.installedVersion} · ${u.info.size / 1_000_000} MB")
                    if (u.info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(u.info.notes, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.startUpdate(u.info) }) { Text("Update now") } },
            dismissButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text("Later") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading ${u.info.version}") },
            text = {
                Column {
                    if (u.percent >= 0) {
                        LinearProgressIndicator(progress = { u.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
        )
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = {},
            title = { Text("One-time step") },
            text = {
                Text("Allow Consensus to install updates: tap Open settings, turn on \"Allow from this source\", then come back. The install starts automatically.")
            },
            confirmButton = { TextButton(onClick = { vm.openInstallSettings() }) { Text("Open settings") } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Update failed") },
            text = { Text("${u.message}. Check your connection and try again.") },
            confirmButton = { TextButton(onClick = { vm.startUpdate(u.info) }) { Text("Try again") } },
            dismissButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text("Later") } },
        )
    }
}
