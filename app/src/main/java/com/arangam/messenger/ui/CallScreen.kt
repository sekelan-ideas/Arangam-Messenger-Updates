package com.arangam.messenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.arangam.messenger.call.WebRtcCallEngine
import com.arangam.messenger.ui.theme.SangamTeal
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

private val CallRed = Color(0xFFE53935)
private val CallGreen = Color(0xFF16A34A)
private val CallDockSurface = Color(0xFF111A2E).copy(alpha = 0.86f)
private val CallButtonIdle = Color.White.copy(alpha = 0.14f)
private val CallButtonActive = Color.White
private val CallBgTop = Color(0xFF0A1224)
private val CallBgMid = Color(0xFF102036)
private val CallBgBottom = Color(0xFF070C17)

/**
 * Full-bleed dark-glass call screen powered by peer-to-peer WebRTC (DTLS-SRTP) for HD voice and
 * video, with real peer avatar, tap-to-view profile, accurate connected timer, and single-line controls.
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
    isCaller: Boolean = !incoming,
    peerAvatarUrl: String? = null,
    onViewProfile: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var seconds by remember(callId) { mutableLongStateOf(0L) }
    var muted by remember { mutableStateOf(false) }
    var speaker by remember(isVideo) { mutableStateOf(isVideo && !hasExternalAudioDevice(context)) }
    var cameraOn by remember(isVideo) { mutableStateOf(isVideo) }
    var connLabel by remember(callId) { mutableStateOf("") }
    var remoteVideoReady by remember(callId) { mutableStateOf(false) }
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

    // Start counting duration only once ICE media is actually connected.
    LaunchedEffect(active, connLabel) {
        if (active && connLabel == "Connected") {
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

    val kindLabel = if (isVideo) "video call" else "voice call"
    val statusText = when {
        active && connLabel == "Connected" -> buildString {
            append(formatCallDuration(seconds))
            if (muted) append("  •  Muted")
        }
        active && connLabel.isNotBlank() -> buildString {
            append(connLabel)
            if (muted) append("  •  Muted")
        }
        active -> if (muted) "Connecting…  •  Muted" else "Connecting…"
        incoming -> "Incoming $kindLabel…"
        else -> "Calling…"
    }

    val statusColor = when {
        connLabel == "Connected" -> Color(0xFF4ADE80)
        connLabel == "Connection failed" || connLabel.contains("failed", ignoreCase = true) -> Color(0xFFFCA5A5)
        connLabel == "Reconnecting…" -> Color(0xFFFCD34D)
        else -> Color.White.copy(alpha = 0.78f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(CallBgTop, CallBgMid, CallBgBottom)
                )
            )
    ) {
        // Full-bleed remote video layer behind UI when video call is active
        if (isVideo && active && engine != null) {
            val rtc = engine!!
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        init(rtc.eglContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        setEnableHardwareScaler(true)
                        rtc.attachRemoteRenderer(this)
                    }
                },
                onRelease = { runCatching { it.release() } }
            )
            // Subtle dark scrim top/bottom so text & buttons remain crisp over video
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = if (remoteVideoReady) 0.52f else 0.72f),
                            0.35f to Color.Black.copy(alpha = if (remoteVideoReady) 0.08f else 0.55f),
                            0.72f to Color.Black.copy(alpha = if (remoteVideoReady) 0.14f else 0.62f),
                            1.0f to Color.Black.copy(alpha = 0.76f)
                        )
                    )
            )
        } else {
            // Soft ambient teal glow behind avatar on voice / ringing screens
            Box(
                modifier = Modifier
                    .size(320.dp)
                    .align(Alignment.Center)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                SangamTeal.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: encryption badge + optional Profile button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.10f),
                    modifier = Modifier.border(
                        1.dp,
                        Color.White.copy(alpha = 0.14f),
                        RoundedCornerShape(50)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = Color(0xFF5EEAD4),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Encrypted call",
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (onViewProfile != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.10f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.14f),
                                RoundedCornerShape(50)
                            )
                            .clickable { onViewProfile() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = "View profile",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "Profile",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Video-connecting state: keep peer header & pill cleanly centered (never clipped by PiP)
            if (isVideo && active) {
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(enabled = onViewProfile != null) { onViewProfile?.invoke() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Avatar(peerName, peerAvatarUrl, size = 40)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            peerName,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            statusText,
                            color = statusColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (!remoteVideoReady) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.border(
                            1.dp,
                            Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(50)
                        )
                    ) {
                        Text(
                            text = when (connLabel) {
                                "Connection failed" -> "Could not connect — check network"
                                "Reconnecting…" -> "Reconnecting video…"
                                else -> "Connecting HD video…"
                            },
                            color = Color.White.copy(alpha = 0.92f),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // Local PiP preview tucked cleanly on the right above the dock
                if (engine != null && cameraOn) {
                    val rtc = engine!!
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 104.dp, height = 148.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black)
                                .border(
                                    1.5.dp,
                                    Color.White.copy(alpha = 0.35f),
                                    RoundedCornerShape(18.dp)
                                )
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    SurfaceViewRenderer(ctx).apply {
                                        init(rtc.eglContext, null)
                                        setMirror(true)
                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                        setZOrderMediaOverlay(true)
                                        setEnableHardwareScaler(true)
                                        val radiusPx = 18f * ctx.resources.displayMetrics.density
                                        outlineProvider = object : android.view.ViewOutlineProvider() {
                                            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                                                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                                            }
                                        }
                                        clipToOutline = true
                                        rtc.attachLocalRenderer(this)
                                    }
                                },
                                onRelease = { runCatching { it.release() } }
                            )
                        }
                    }
                }
            } else {
                // Voice / Ringing layout: generous centered peer identity with clickable avatar
                Spacer(Modifier.weight(1f))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .clickable(enabled = onViewProfile != null) { onViewProfile?.invoke() }
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(134.dp)
                            .clip(CircleShape)
                            .background(SangamTeal.copy(alpha = 0.16f))
                            .border(
                                2.dp,
                                if (connLabel == "Connected") Color(0xFF4ADE80).copy(alpha = 0.65f)
                                else Color.White.copy(alpha = 0.22f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Avatar(peerName, peerAvatarUrl, size = 120)
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(
                        peerName,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        statusText,
                        color = statusColor,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center
                    )
                    if (onViewProfile != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tap to view profile",
                            color = Color.White.copy(alpha = 0.48f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Spacer(Modifier.weight(1.15f))
            }

            // Bottom control dock (full-width frosted pill, single-line labels, bold crimson/green)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.12f),
                        RoundedCornerShape(30.dp)
                    ),
                shape = RoundedCornerShape(30.dp),
                color = CallDockSurface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        incoming && !active -> {
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = "Decline",
                                background = CallRed,
                                iconTint = Color.White,
                                size = 64,
                                onClick = onDecline
                            )
                            CallActionButton(
                                icon = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                                label = "Answer",
                                background = CallGreen,
                                iconTint = Color.White,
                                size = 64,
                                onClick = onAnswer
                            )
                        }
                        active -> {
                            CallActionButton(
                                icon = if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                label = if (muted) "Unmute" else "Mute",
                                background = if (muted) CallButtonActive else CallButtonIdle,
                                iconTint = if (muted) CallBgTop else Color.White,
                                onClick = { muted = !muted }
                            )
                            if (isVideo) {
                                CallActionButton(
                                    icon = if (cameraOn) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                                    label = if (cameraOn) "Camera" else "Cam off",
                                    background = if (!cameraOn) CallButtonActive else CallButtonIdle,
                                    iconTint = if (!cameraOn) CallBgTop else Color.White,
                                    onClick = { cameraOn = !cameraOn }
                                )
                                CallActionButton(
                                    icon = Icons.Rounded.Cameraswitch,
                                    label = "Flip",
                                    background = CallButtonIdle,
                                    iconTint = Color.White,
                                    onClick = { engine?.switchCamera() }
                                )
                            } else {
                                CallActionButton(
                                    icon = Icons.Rounded.VolumeUp,
                                    label = if (speaker) "Speaker" else "Earpiece",
                                    background = if (speaker) CallButtonActive else CallButtonIdle,
                                    iconTint = if (speaker) CallBgTop else Color.White,
                                    onClick = { speaker = !speaker }
                                )
                            }
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = "End",
                                background = CallRed,
                                iconTint = Color.White,
                                onClick = onHangUp
                            )
                        }
                        else -> {
                            CallActionButton(
                                icon = if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                label = if (muted) "Unmute" else "Mute",
                                background = if (muted) CallButtonActive else CallButtonIdle,
                                iconTint = if (muted) CallBgTop else Color.White,
                                onClick = { muted = !muted }
                            )
                            CallActionButton(
                                icon = Icons.Rounded.VolumeUp,
                                label = if (speaker) "Speaker" else "Earpiece",
                                background = if (speaker) CallButtonActive else CallButtonIdle,
                                iconTint = if (speaker) CallBgTop else Color.White,
                                onClick = { speaker = !speaker }
                            )
                            CallActionButton(
                                icon = Icons.Rounded.CallEnd,
                                label = "End",
                                background = CallRed,
                                iconTint = Color.White,
                                onClick = onDecline
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun CallActionButton(
    icon: ImageVector,
    label: String,
    background: Color,
    iconTint: Color,
    size: Int = 56,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(72.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(background)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size((size * 0.44f).dp)
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            label,
            color = Color.White.copy(alpha = 0.88f),
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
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
