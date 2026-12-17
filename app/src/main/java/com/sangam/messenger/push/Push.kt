package com.sangam.messenger.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sangam.messenger.BuildConfig
import com.sangam.messenger.R
import com.sangam.messenger.data.Sangam
import io.github.jan.supabase.gotrue.auth
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Push notification plumbing. The app asks Google for this device's
 * notification token and uploads it to our server; after sending a message
 * it quietly asks our server to wake the friend's phone. Message content
 * never travels through Firebase - only "you have a message".
 */
object Push {

    /** The chat currently on screen (so we stay quiet for messages you can already see). */
    @Volatile
    var activeChatPeerId: String? = null

    /** The call currently on screen (outgoing or incoming), so we never stack duplicate CallScreens or notifications. */
    @Volatile
    var activeCallId: String? = null

    @Volatile
    var activeCallPeerId: String? = null

    /** Immediately dismiss any ongoing CallStyle notification for this peer (e.g. after answering/hanging up in-app). */
    fun cancelCallNotification(context: android.content.Context, peerId: String?) {
        if (peerId.isNullOrBlank()) return
        runCatching {
            val manager = context.getSystemService(
                android.content.Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.cancel(peerId.hashCode() + 7)
        }
    }

    /** Show a clean Missed Call notification when an incoming call ends before being answered. */
    fun showMissedCallNotification(
        context: android.content.Context,
        peerId: String,
        peerName: String,
        isVideo: Boolean
    ) {
        if (peerId.isBlank()) return
        if (Sangam.isChatMuted(peerId) || Sangam.isBlocked(peerId)) return
        runCatching {
            val manager = context.getSystemService(
                android.content.Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.createNotificationChannel(channel())
            val open = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("sangam://chat?id=" + peerId)
            )
            val pending = PendingIntent.getActivity(
                context,
                peerId.hashCode() + 19,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val label = if (isVideo) "Missed video call" else "Missed voice call"
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_sangam)
                .setColor(TEAL)
                .setSubText("Arangam")
                .setContentTitle(peerName.ifBlank { "Arangam friend" })
                .setContentText(label)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setShowWhen(true)
                .build()
            manager.notify(peerId.hashCode() + 19, notif)
        }
    }

    const val CHANNEL_ID = "sangam_messages"
    const val CALL_CHANNEL_ID = "sangam_calls"

    /** Sangam's own teal, used as the notification accent and LED colour. */
    private val TEAL = 0xFF3CB3D6.toInt()

    /** A short double pulse - a gentle "someone thought of you". */
    private val VIBRATE_PATTERN = longArrayOf(0, 45, 70, 45)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * One shared connection: reusing it makes the wake-up call much faster
     * than building a brand-new client for every message sent.
     */
    private val http by lazy {
        HttpClient(Android) {
            install(HttpTimeout) { requestTimeoutMillis = 10_000 }
        }
    }

    /** The notification channel as Sangam wants it. */
    /** Separate, louder channel so a ringing call can wake the screen. */
    fun callChannel(): NotificationChannel =
        NotificationChannel(
            CALL_CHANNEL_ID, "Incoming calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(
                android.media.RingtoneManager.getDefaultUri(
                    android.media.RingtoneManager.TYPE_RINGTONE
                ),
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = VIBRATE_PATTERN
            enableLights(true)
            lightColor = TEAL
            setBypassDnd(false)
        }

    fun channel(): NotificationChannel =
        NotificationChannel(
            CHANNEL_ID, "Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            if (!Sangam.notifSoundOn()) setSound(null, null)
            if (Sangam.notifVibrateOn()) {
                enableVibration(true)
                vibrationPattern = VIBRATE_PATTERN
            } else enableVibration(false)
            enableLights(true)
            lightColor = TEAL
        }

    /** (Re)create the notification channel with the user's sound and
     *  vibration choices. Channels can't be updated after creation, so we
     *  delete and rebuild it whenever a setting changes. */
    fun applyNotificationSettings(context: android.content.Context) {
        runCatching {
            val manager = context.getSystemService(
                android.content.Context.NOTIFICATION_SERVICE
            ) as android.app.NotificationManager
            manager.deleteNotificationChannel(CHANNEL_ID)
            manager.createNotificationChannel(channel())
        }
    }

    /** Ask Google for this device's push token and upload it to our server. */
    fun registerToken() {
        runCatching {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token -> Sangam.saveFcmToken(token) }
        }
    }

    /** Fire-and-forget: tell our server this peer should get a notification (message or high-priority call). */
    fun fire(
        peerId: String,
        type: String = "message",
        callId: String? = null,
        callKind: String? = null
    ) {
        scope.launch {
            runCatching {
                val session = Sangam.client.auth.currentSessionOrNull() ?: return@launch
                val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/push"
                val payload = org.json.JSONObject().apply {
                    put("to", peerId)
                    put("type", type)
                    if (!callId.isNullOrBlank()) put("call_id", callId)
                    if (!callKind.isNullOrBlank()) put("call_kind", callKind)
                }.toString()
                http.post(url) {
                    header(HttpHeaders.Authorization, "Bearer " + session.accessToken)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            }
        }
    }
}

/**
 * Receives Firebase messages and shows them as Android notifications:
 * Sangam's own look - the Tamil letter in the status bar, a teal accent,
 * and a proper conversation-style card.
 */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        Sangam.saveFcmToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Showing a notification must never be able to crash the app.
        runCatching { showNotification(message) }
    }

    private fun showNotification(message: RemoteMessage) {
        runCatching { Sangam.init(applicationContext) }
        val data = message.data
        val peerId = data["peer"] ?: return
        val isCallPush = data["type"] == "call"
        val pushCallId = data["call_id"]?.takeIf { it.isNotBlank() }
        val pushCallKind = data["call_kind"]?.takeIf { it.isNotBlank() }
        val pushCallerName = data["caller_name"]?.takeIf { it.isNotBlank() }

        // If the user is already in a call with this peer on screen, skip duplicate banners.
        if (isCallPush && Push.activeCallPeerId == peerId) return

        // Ask the app what was actually sent, so the card says what it is
        // (photo, video, voice note, document...) instead of a blank line.
        val resolved: Pair<String, String>? = if (isCallPush) {
            // Fast verification on cold start: suppress only if call is explicitly no longer ringing.
            val statusCheck = runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(4_000) {
                        Sangam.restoreSession()
                        if (pushCallId != null) Sangam.callStatus(pushCallId)
                        else Sangam.incomingCall()?.takeIf { it.caller == peerId }?.status
                    }
                }
            }.getOrNull()
            if (statusCheck != null && statusCheck != "ringing") {
                return
            }
            val label = if (pushCallKind == "video") "\uD83C\uDFA5  Incoming video call"
            else "\uD83D\uDCDE  Incoming voice call"
            (pushCallerName ?: "Arangam friend") to label
        } else {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(8_000) {
                        // This may be a fresh process - load the session and keys
                        // first, or there is nothing to read the message with.
                        Sangam.restoreSession()
                        Sangam.previewFor(peerId)
                    }
                }
            }.getOrNull()
        }
        // Only post a notification when there is an active incoming call or a fresh unread message.
        if (resolved == null) return
        val title = resolved.first
        val body = resolved.second

        // This chat has been muted in its ⋮ menu.
        if (Sangam.isChatMuted(peerId)) return
        // This person has been blocked - no notification for them either.
        if (Sangam.isBlocked(peerId)) return

        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        // A ringing voice or video call gets a CallStyle full-screen card with Answer & Decline.
        val isCall = isCallPush || body.contains("Incoming voice call") || body.contains("Incoming video call")
        if (isCall) {
            if (Push.activeCallPeerId == peerId) return
            manager.createNotificationChannel(Push.callChannel())
            val notifId = peerId.hashCode() + 7
            val answerIntent = Intent(this, com.sangam.messenger.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("incoming_call_peer_id", peerId)
                if (!pushCallId.isNullOrBlank()) putExtra("incoming_call_id", pushCallId)
                putExtra("incoming_call_auto_answer", true)
            }
            val answerPending = PendingIntent.getActivity(
                this, notifId, answerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declineIntent = Intent(this, CallActionReceiver::class.java).apply {
                action = CallActionReceiver.ACTION_DECLINE_CALL
                putExtra(CallActionReceiver.EXTRA_PEER_ID, peerId)
                putExtra(CallActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val declinePending = PendingIntent.getBroadcast(
                this, notifId + 1, declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val callerPerson = Person.Builder()
                .setName(title)
                .setImportant(true)
                .build()
            val callStyle = NotificationCompat.CallStyle
                .forIncomingCall(callerPerson, declinePending, answerPending)
                .setIsVideo(body.contains("Incoming video call"))
            val callCard = NotificationCompat.Builder(this, Push.CALL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_sangam)
                .setColor(0xFF3CB3D6.toInt())
                .setSubText("Arangam Call")
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(callStyle)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setAutoCancel(true)
                .setTimeoutAfter(45_000L)
                .setFullScreenIntent(answerPending, true)
                .setContentIntent(answerPending)
                .build()
            manager.notify(notifId, callCard)
            return
        }

        // If this chat is already open on screen, the message is visible - stay quiet.
        if (Push.activeChatPeerId == peerId) return

        manager.createNotificationChannel(Push.channel())

        val open = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("sangam://chat?id=" + peerId)
        )

        val pending = PendingIntent.getActivity(
            this,
            peerId.hashCode(),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Privacy option: hide the text of the message if turned off.
        val shownBody = if (Sangam.notifShowText()) body else "New encrypted message"

        // Sangam rich conversation card showing who sent it and what they sent.
        val me = Person.Builder().setName("You").build()
        val sender = Person.Builder().setName(title).setImportant(true).build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Arangam · " + title)
            .addMessage(shownBody, System.currentTimeMillis(), sender)

        val notification = NotificationCompat.Builder(this, Push.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sangam)
            .setColor(0xFF3CB3D6.toInt())
            .setSubText("Arangam")
            .setStyle(style)
            .setContentTitle(title)
            .setContentText(shownBody)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(R.drawable.ic_stat_sangam, "Open chat", pending)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setShowWhen(true)
            .setLights(0xFF3CB3D6.toInt(), 400, 400)
            .build()

        manager.notify(peerId.hashCode(), notification)
    }
}


/** Handles Decline taps directly from the Android CallStyle notification. */
class CallActionReceiver : android.content.BroadcastReceiver() {
    companion object {
        const val ACTION_DECLINE_CALL = "com.sangam.messenger.ACTION_DECLINE_CALL"
        const val EXTRA_PEER_ID = "peer_id"
        const val EXTRA_NOTIF_ID = "notif_id"
    }

    override fun onReceive(context: android.content.Context, intent: Intent) {
        if (intent.action != ACTION_DECLINE_CALL) return
        val peerId = intent.getStringExtra(EXTRA_PEER_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, peerId.hashCode() + 7)
        runCatching {
            val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notifId)
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                Sangam.restoreSession()
                Sangam.declineLatestCallFrom(peerId)
            } finally {
                pending.finish()
            }
        }
    }
}
