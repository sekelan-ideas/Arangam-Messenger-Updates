package com.arangam.messenger.call

import android.content.Context
import com.arangam.messenger.data.Sangam
import com.arangam.messenger.data.SangamRealtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * Lightweight peer-to-peer WebRTC (DTLS-SRTP) voice & video engine for Sangam Android.
 * Interoperates directly with Chromium RTCPeerConnection on Sangam for Windows using
 * Supabase public.call_signals (offer / answer / ice).
 */
class WebRtcCallEngine(
    private val context: Context,
    private val callId: String,
    private val isCaller: Boolean,
    private val isVideo: Boolean,
    private val onConnectionState: (String) -> Unit,
    private val onRemoteVideoReady: (Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private val pendingIce = mutableListOf<IceCandidate>()
    @Volatile private var remoteDescSet = false
    @Volatile private var disposed = false

    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private val rendererLock = Any()

    fun start() {
        scope.launch(Dispatchers.IO) {
            startInternal()
        }
    }

    private suspend fun startInternal() {
        if (disposed) return
        runCatching {
            if (!initialized) {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
                )
                initialized = true
            }

            val iceServers = Sangam.fetchTurnIceServers()
            if (disposed) return

            val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()
            val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }

            val pc = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
                override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
                private var iceRestarts = 0
                private var lastIceRestartAt = 0L
                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                    when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            iceRestarts = 0
                            onConnectionState("Connected")
                        }
                        PeerConnection.IceConnectionState.CHECKING -> onConnectionState("Connecting…")
                        PeerConnection.IceConnectionState.DISCONNECTED -> onConnectionState("Reconnecting…")
                        PeerConnection.IceConnectionState.FAILED -> {
                            val now = System.currentTimeMillis()
                            if (!disposed && isCaller && iceRestarts < 2 && now - lastIceRestartAt > 2_500L) {
                                iceRestarts++
                                lastIceRestartAt = now
                                onConnectionState("Reconnecting…")
                                scope.launch { createAndSendOffer(iceRestart = true) }
                            } else {
                                onConnectionState("Connection failed")
                            }
                        }
                        else -> {}
                    }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (candidate == null || disposed) return
                    val json = JSONObject().apply {
                        put("candidate", candidate.sdp)
                        put("sdpMid", candidate.sdpMid ?: "")
                        put("sdpMLineIndex", candidate.sdpMLineIndex)
                    }.toString()
                    scope.launch { Sangam.sendCallSignal(callId, "ice", json) }
                }
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {
                    val vt = stream?.videoTracks?.firstOrNull()
                    if (vt != null) attachRemoteVideo(vt)
                }
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(dc: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack) attachRemoteVideo(track)
                }
                override fun onTrack(transceiver: RtpTransceiver?) {
                    val track = transceiver?.receiver?.track()
                    if (track is VideoTrack) attachRemoteVideo(track)
                }
            }) ?: return
            peerConnection = pc

            // Local audio track (with hardware echo cancellation & noise suppression)
            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            }
            audioSource = factory?.createAudioSource(audioConstraints)
            localAudioTrack = factory?.createAudioTrack("sangam_audio", audioSource)?.also {
                it.setEnabled(true)
                pc.addTrack(it, listOf("sangam_stream"))
            }

            // Local video track (Camera2) when video call
            if (isVideo) {
                val capturer = createCameraCapturer()
                if (capturer != null) {
                    videoCapturer = capturer
                    surfaceTextureHelper = SurfaceTextureHelper.create("SangamCapture", eglBase.eglBaseContext)
                    videoSource = factory?.createVideoSource(capturer.isScreencast)
                    capturer.initialize(surfaceTextureHelper, context.applicationContext, videoSource?.capturerObserver)
                    runCatching { capturer.startCapture(640, 480, 24) }
                    localVideoTrack = factory?.createVideoTrack("sangam_video", videoSource)?.also {
                        it.setEnabled(true)
                        pc.addTrack(it, listOf("sangam_stream"))
                        synchronized(rendererLock) {
                            if (!disposed) localRenderer?.let { r -> runCatching { it.addSink(r) } }
                        }
                    }
                }
            }

            // Start encrypted signaling loop (wakes instantly on SangamRealtime + 450ms fallback while connecting)
            SangamRealtime.ensureConnected()
            scope.launch {
                var lastId = 0L
                var receivedValidSignal = false
                var consecutiveAuthFailures = 0
                val startedAt = System.currentTimeMillis()
                while (isActive && !disposed) {
                    val (rows, authFailed) = Sangam.fetchCallSignals(callId, lastId)
                    if (authFailed) {
                        consecutiveAuthFailures++
                        if (rows.isEmpty() && consecutiveAuthFailures >= 3) {
                            onConnectionState("Call security verification failed")
                            peerConnection?.close()
                            break
                        }
                    } else {
                        consecutiveAuthFailures = 0
                    }
                    for (r in rows) {
                        if (r.id > lastId) lastId = r.id
                        receivedValidSignal = true
                        handleRemoteSignal(r.kind, r.payload)
                    }
                    if (!receivedValidSignal && System.currentTimeMillis() - startedAt > 5_000L) {
                        if (Sangam.hasLegacyCallChunks(callId)) {
                            onConnectionState("Update the app to call")
                        }
                    }
                    SangamRealtime.awaitWake(1_500L, 450L)
                }
            }

            // Caller creates and publishes SDP offer immediately
            if (isCaller) {
                createAndSendOffer()
            }
        }
    }

    private fun createCameraCapturer(): CameraVideoCapturer? {
        val enumerator = Camera2Enumerator(context.applicationContext)
        val names = enumerator.deviceNames
        val front = names.firstOrNull { enumerator.isFrontFacing(it) }
        val chosen = front ?: names.firstOrNull() ?: return null
        return enumerator.createCapturer(chosen, null)
    }

    private fun createAndSendOffer(iceRestart: Boolean = false) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null || disposed) return
                pc.setLocalDescription(SimpleSdpObserver(), sdp)
                val json = JSONObject().apply {
                    put("type", "offer")
                    put("sdp", sdp.description)
                }.toString()
                scope.launch { Sangam.sendCallSignal(callId, "offer", json) }
            }
        }, constraints)
    }

    private fun handleRemoteSignal(kind: String, payload: String) {
        val pc = peerConnection ?: return
        runCatching {
            val obj = JSONObject(payload)
            when (kind) {
                "offer" -> {
                    val sdp = SessionDescription(SessionDescription.Type.OFFER, obj.getString("sdp"))
                    pc.setRemoteDescription(object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            remoteDescSet = true
                            flushPendingIce()
                            val constraints = MediaConstraints().apply {
                                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                            }
                            pc.createAnswer(object : SimpleSdpObserver() {
                                override fun onCreateSuccess(ans: SessionDescription?) {
                                    if (ans == null || disposed) return
                                    pc.setLocalDescription(SimpleSdpObserver(), ans)
                                    val ansJson = JSONObject().apply {
                                        put("type", "answer")
                                        put("sdp", ans.description)
                                    }.toString()
                                    scope.launch { Sangam.sendCallSignal(callId, "answer", ansJson) }
                                }
                            }, constraints)
                        }
                    }, sdp)
                }
                "answer" -> {
                    val sdp = SessionDescription(SessionDescription.Type.ANSWER, obj.getString("sdp"))
                    pc.setRemoteDescription(object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            remoteDescSet = true
                            flushPendingIce()
                        }
                    }, sdp)
                }
                "ice" -> {
                    val cand = IceCandidate(
                        obj.optString("sdpMid", ""),
                        obj.optInt("sdpMLineIndex", 0),
                        obj.getString("candidate")
                    )
                    if (remoteDescSet) pc.addIceCandidate(cand)
                    else synchronized(pendingIce) { pendingIce.add(cand) }
                }
            }
        }
    }

    private fun flushPendingIce() {
        val pc = peerConnection ?: return
        synchronized(pendingIce) {
            for (c in pendingIce) pc.addIceCandidate(c)
            pendingIce.clear()
        }
    }

    private fun attachRemoteVideo(track: VideoTrack) {
        if (disposed) return
        synchronized(rendererLock) {
            if (disposed) return
            remoteVideoTrack = track
            track.setEnabled(true)
            remoteRenderer?.let { runCatching { track.addSink(it) } }
        }
        onRemoteVideoReady(true)
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        synchronized(rendererLock) {
            if (disposed) return
            localRenderer = renderer
            localVideoTrack?.let { runCatching { it.addSink(renderer) } }
        }
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        synchronized(rendererLock) {
            if (disposed) return
            remoteRenderer = renderer
            remoteVideoTrack?.let { runCatching { it.addSink(renderer) } }
        }
    }

    fun setMuted(muted: Boolean) {
        runCatching { localAudioTrack?.setEnabled(!muted) }
    }

    fun setCameraEnabled(enabled: Boolean) {
        runCatching { localVideoTrack?.setEnabled(enabled) }
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    /**
     * Non-blocking teardown: immediately marks disposed and detaches renderers so the
     * Android UI thread never freezes on Hang up, then releases camera/WebRTC/EGL off-thread.
     */
    fun dispose() {
        if (disposed) return
        disposed = true
        scope.cancel()
        val lTrack: VideoTrack?
        val rTrack: VideoTrack?
        val lRend: SurfaceViewRenderer?
        val rRend: SurfaceViewRenderer?
        synchronized(rendererLock) {
            lTrack = localVideoTrack
            rTrack = remoteVideoTrack
            lRend = localRenderer
            rRend = remoteRenderer
            localRenderer = null
            remoteRenderer = null
            localVideoTrack = null
            remoteVideoTrack = null
        }
        runCatching { if (lRend != null && lTrack != null) lTrack.removeSink(lRend) }
        runCatching { if (rRend != null && rTrack != null) rTrack.removeSink(rRend) }
        val capturer = videoCapturer.also { videoCapturer = null }
        val sth = surfaceTextureHelper.also { surfaceTextureHelper = null }
        val aTrack = localAudioTrack.also { localAudioTrack = null }
        val aSrc = audioSource.also { audioSource = null }
        val vSrc = videoSource.also { videoSource = null }
        val pc = peerConnection.also { peerConnection = null }
        val fac = factory.also { factory = null }
        Thread({
            runCatching { capturer?.stopCapture() }
            runCatching { capturer?.dispose() }
            runCatching { sth?.dispose() }
            runCatching { aTrack?.dispose() }
            runCatching { lTrack?.dispose() }
            runCatching { aSrc?.dispose() }
            runCatching { vSrc?.dispose() }
            runCatching { pc?.close() }
            runCatching { pc?.dispose() }
            runCatching { fac?.dispose() }
            runCatching { eglBase.release() }
        }, "SangamWebRtcDispose").apply {
            isDaemon = true
            start()
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }

    companion object {
        @Volatile private var initialized = false
    }
}
