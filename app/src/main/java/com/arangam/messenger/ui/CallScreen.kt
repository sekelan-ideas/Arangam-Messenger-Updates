package com.arangam.messenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.arangam.messenger.call.WebRtcCallEngine
import com.arangam.messenger.ui.theme.SangamTeal
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * The call screen, powered by peer-to-peer WebRTC (DTLS-SRTP) for smooth HD voice and video,
 * with Mute, Speaker, Camera, and Flip controls.
 */
@android.annotation.SuppressLint("MissingPermission")
@Composable
fun CallScreen(
    peerName: String,
    incoming: Boolean,
    isVideo: Boolean = false,
    active: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    callId: String? = null,
    isCaller: Boolean = !incoming
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var seconds by remember { mutableLongStateOf(0L) }
    var muted by remember { mutableStateOf(false) }
    var speaker by remember(isVideo) { mutableStateOf(isVideo && !hasExternalAudioDevice(context)) }
    var cameraOn by remember(isVideo) { mutableStateOf(isVideo) }
    var connLabel by remember { mutableStateOf("") }
    var remoteVideoReady by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf<WebRtcCallEngine?>(null) }

    var hasMicPerm by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCamPerm by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.CAMERA
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        res[android.Manifest.permission.RECORD_AUDIO]?.let { hasMicPerm = it }
        res[android.Manifest.permission.CAMERA]?.let { hasCamPerm = it }
    }
    LaunchedEffect(isVideo) {
        val needed = mutableListOf<String>()
        if (!hasMicPerm) needed.add(android.Manifest.permission.RECORD_AUDIO)
        if (isVideo && !hasCamPerm) needed.add(android.Manifest.permission.CAMERA)
        if (needed.isNotEmpty()) permLauncher.launch(needed.toTypedArray())
    }

    LaunchedEffect(active) {
        if (active) {
            while (true) {
                delay(1000)
                seconds += 1
            }
        }
    }

    LaunchedEffect(active, speaker) {
        if (active) setCallSpeaker(context, speaker)
    }

    LaunchedEffect(muted, engine) {
        engine?.setMuted(muted)
    }

    LaunchedEffect(cameraOn, engine) {
        engine?.setCameraEnabled(cameraOn)
    }

    // Play the phone's ringtone while an incoming call is ringing.
    DisposableEffect(incoming, active) {
        val ringtone = if (incoming && !active) {
            runCatching {
                val uri = android.media.RingtoneManager.getDefaultUri(
                    android.media.RingtoneManager.TYPE_RINGTONE
                )
                android.media.RingtoneManager.getRingtone(context, uri)?.also { it.play() }
            }.getOrNull()
        } else null
        onDispose { runCatching { ringtone?.stop() } }
    }

    // Play a soft outgoing ringback tone while waiting for the peer to answer.
    LaunchedEffect(incoming, active) {
        if (!incoming && !active) {
            val toneGen = runCatching {
                android.media.ToneGenerator(android.media.AudioManager.STREAM_VOICE_CALL, 55)
            }.getOrNull()
            try {
                while (true) {
                    runCatching { toneGen?.startTone(android.media.ToneGenerator.TONE_SUP_RINGTONE, 1200) }
                    delay(3500)
                }
            } finally {
                runCatching { toneGen?.stopTone() }
                runCatching { toneGen?.release() }
            }
        }
    }

    // Boot peer-to-peer WebRTC (DTLS-SRTP) once call is active
    DisposableEffect(active, callId, hasMicPerm, isVideo) {
        if (!active || callId.isNullOrBlank() || !hasMicPerm) {
            onDispose { }
        } else {
            val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            runCatching {
                am.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
                setCallSpeaker(context, speaker)
            }
            val rtc = WebRtcCallEngine(
                context = context,
                callId = callId,
                isCaller = isCaller,
                isVideo = isVideo && hasCamPerm,
                onConnectionState = { label -> connLabel = label },
                onRemoteVideoReady = { ready -> remoteVideoReady = ready }
            )
            engine = rtc
            rtc.start()
            onDispose {
                rtc.dispose()
                engine = null
                remoteVideoReady = false
                runCatching {
                    setCallSpeaker(context, false)
                    am.mode = android.media.AudioManager.MODE_NORMAL
                }
            }
        }
    }

    val kindLabel = if (isVideo) "video call" else "call"
    val status = when {
        active -> buildString {
            append(formatCallDuration(seconds))
            if (muted) append("  •  Muted")
            else if (connLabel.isNotBlank()) append("  •  $connLabel")
        }
        incoming -> "Incoming $kindLabel…"
        else -> "Calling…"
    }

    AuroraBackground(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 28) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 36.dp)
                ) {
                    if (isVideo && active && engine != null) {
                        val rtc = engine!!
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color.Black.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    SurfaceViewRenderer(ctx).apply {
                                        init(rtc.eglContext, null)
                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                        setEnableHardwareScaler(true)
                                        rtc.attachRemoteRenderer(this)
                                    }
                                },
                                onRelease = { runCatching { it.release() } },
                                modifier = Modifier.fillMaxSize()
                            )
                            if (!remoteVideoReady) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = CircleShape,
                                        color = SangamTeal,
                                        modifier = Modifier.size(72.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                peerName.take(1).uppercase(),
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "Connecting HD video…",
                                        color = Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            if (cameraOn && hasCamPerm) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp)
                                        .width(90.dp)
                                        .height(120.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black)
                                ) {
                                    AndroidView(
                                        factory = { ctx ->
                                            SurfaceViewRenderer(ctx).apply {
                                                init(rtc.eglContext, null)
                                                setZOrderMediaOverlay(true)
                                                setMirror(true)
                                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                                setEnableHardwareScaler(true)
                                                rtc.attachLocalRenderer(this)
                                            }
                                        },
                                        onRelease = { runCatching { it.release() } },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    } else {
                        GlassPill(modifier = Modifier.padding(bottom = 18.dp)) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SangamMark(18)
                                Text(
                                    com.arangam.messenger.core.EncryptionLabels.callBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(132.dp)
                                .background(SangamTeal.copy(alpha = 0.12f), CircleShape)
                                .padding(10.dp)
                                .background(SangamTeal.copy(alpha = 0.22f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = SangamTeal,
                                modifier = Modifier.size(92.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        peerName.take(1).uppercase(),
                                        fontSize = 38.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        peerName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            status,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Spacer(Modifier.weight(1f))
                        if (incoming && !active) {
                            CallButton("Decline", MaterialTheme.colorScheme.error, onDecline)
                            CallButton("Answer", Color(0xFF2E9E4F), onAnswer)
                        } else if (active) {
                            CallButton(
                                label = if (muted) "Unmute" else "Mute",
                                tint = if (muted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                                textColor = if (muted) Color.White else MaterialTheme.colorScheme.onSurface,
                                onClick = { muted = !muted }
                            )
                            if (isVideo) {
                                CallButton(
                                    label = if (cameraOn) "Cam Off" else "Cam On",
                                    tint = if (cameraOn) SangamTeal else MaterialTheme.colorScheme.surfaceVariant,
                                    textColor = if (cameraOn) Color.White else MaterialTheme.colorScheme.onSurface,
                                    onClick = { cameraOn = !cameraOn }
                                )
                                CallButton(
                                    label = "Flip",
                                    tint = MaterialTheme.colorScheme.surfaceVariant,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                    onClick = { engine?.switchCamera() }
                                )
                            } else {
                                CallButton(
                                    label = if (speaker) "Earpiece" else "Speaker",
                                    tint = if (speaker) SangamTeal else MaterialTheme.colorScheme.surfaceVariant,
                                    textColor = if (speaker) Color.White else MaterialTheme.colorScheme.onSurface,
                                    onClick = { speaker = !speaker }
                                )
                            }
                            CallButton("Hang up", MaterialTheme.colorScheme.error, onHangUp)
                        } else {
                            CallButton("Hang up", MaterialTheme.colorScheme.error, onHangUp)
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CallButton(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    textColor: Color = Color.White
) {
    val iconVec = when (label) {
        "Answer" -> Icons.Rounded.Call
        "Decline", "Hang up" -> Icons.Rounded.CallEnd
        "Mute" -> Icons.Rounded.Mic
        "Unmute" -> Icons.Rounded.MicOff
        "Speaker" -> Icons.Rounded.VolumeUp
        "Earpiece" -> Icons.Rounded.Hearing
        "Cam Off" -> Icons.Rounded.Videocam
        "Cam On" -> Icons.Rounded.VideocamOff
        "Flip" -> Icons.Rounded.Cameraswitch
        else -> Icons.Rounded.Call
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = CircleShape,
            color = tint,
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = iconVec,
                    contentDescription = label,
                    tint = textColor,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatCallDuration(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return (if (m < 10) "0" else "") + m + ":" + (if (s < 10) "0" else "") + s
}

private fun hasExternalAudioDevice(context: android.content.Context): Boolean = runCatching {
    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        am.availableCommunicationDevices.any { dev ->
            dev.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                dev.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET ||
                dev.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
        }
    } else {
        @Suppress("DEPRECATION")
        am.isBluetoothScoOn || am.isWiredHeadsetOn
    }
}.getOrDefault(false)

private fun setCallSpeaker(context: android.content.Context, speakerOn: Boolean) {
    runCatching {
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val devices = am.availableCommunicationDevices
            if (speakerOn) {
                val spk = devices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (spk != null) am.setCommunicationDevice(spk)
            } else {
                val preferred = devices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
                } ?: devices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (preferred != null) am.setCommunicationDevice(preferred)
                else am.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            run {
                if (speakerOn) {
                    runCatching { am.stopBluetoothSco(); am.isBluetoothScoOn = false }
                    am.isSpeakerphoneOn = true
                } else {
                    am.isSpeakerphoneOn = false
                    if (am.isBluetoothScoAvailableOffCall) {
                        runCatching { am.startBluetoothSco(); am.isBluetoothScoOn = true }
                    }
                }
            }
        }
    }
}
