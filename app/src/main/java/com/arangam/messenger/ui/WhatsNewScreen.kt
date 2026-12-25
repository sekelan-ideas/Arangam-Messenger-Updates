package com.arangam.messenger.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arangam.messenger.BuildConfig
import com.arangam.messenger.vm.UpdateViewModel

data class ReleaseNotes(val version: String, val items: List<String>)

val releaseNotes: List<ReleaseNotes> = listOf(
    ReleaseNotes(BuildConfig.VERSION_NAME, listOf(
        "Security hardening: fail-closed call encryption, strict TOFU identity pinning & Edge Function rate limits",
        "Hardened Supabase Storage RLS migration (0007_security_hardening.sql) preventing media overwrites",
        "Full Arangam identity migration (com.arangam.messenger, arangam://, Arangam-Messenger repos)",
        "Premium Android MessagingStyle notifications with inline Reply & Mark as read",
        "Native Windows notifications with inline Reply, Mark as read & click-to-open chat",
        "Pure Arangam APK, ZIP & backup filenames across Android, Windows & CI releases",
        "Hardened atomic in-app APK updater with corruption & magic-header verification",
        "Windows taskbar unread badge count & reliable encrypted backup export",
        "Rebranded to Arangam with new pure Tamil logo adapted for light & dark themes",
        "Full-screen Android CallStyle incoming-call notifications with Answer & Decline",
        "Encrypted WebRTC call signaling (AES-256-GCM + AAD) & short-lived TURN support",
        "Windows incoming-call desktop alerts, repeating ringtone & Ctrl+F in-chat search",
        "Hardened APK-only in-app updater, CI crypto verification & store packaging"
    ))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New updates") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SangamMark(36)
                Spacer(Modifier.size(10.dp))
                Text(
                    "Arangam " + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Where friends and family meet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            val uvm: UpdateViewModel = viewModel()
            val context = LocalContext.current
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Button(onClick = { uvm.check() }, enabled = !uvm.checking) {
                        if (uvm.checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Check for updates")
                        }
                    }
                    uvm.update?.let { info ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Version " + info.version + " is available",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (info.notes.isNotBlank()) {
                            Text(
                                info.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { uvm.downloadAndInstall(context) },
                            enabled = !uvm.downloading
                        ) {
                            if (uvm.downloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Download and install")
                            }
                        }
                    }
                    when (uvm.status) {
                        "latest" -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "You are on the latest version",
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        "error" -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Download failed — check your connection and try again.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            releaseNotes.firstOrNull()?.let { latest ->
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    cornerRadius = 18
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            "Last updated · Version " + latest.version,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        latest.items.forEach { item ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text("•", color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
