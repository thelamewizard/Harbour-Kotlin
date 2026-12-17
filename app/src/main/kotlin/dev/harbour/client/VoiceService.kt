package dev.harbour.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.drawable.Icon
import java.lang.ref.WeakReference

/** Microphone only. No camera service or automatic restart. */
class VoiceService : Service() {
    companion object {
        const val START = "dev.harbour.client.preview.VOICE"
        private const val STOP = "dev.harbour.client.preview.END"
        const val SESSION = "voiceSession"
        private const val CHANNEL = "voice"
        internal var owner = WeakReference<MainActivity>(null)
    }
    private var active = 0L
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val screen = owner.get()
        val session = intent?.getLongExtra(SESSION, 0L) ?: 0L
        if (screen == null || session == 0L || intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == STOP) {
            if (session == active) {
                active = 0L
                screen.endVoice(session)
                stopSelf()
            } else if (active == 0L) stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action != START || !screen.access.awaitingVoice(session)) {
            if (active == 0L) stopSelf()
            return START_NOT_STICKY
        }
        try {
            getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
                NotificationChannel(CHANNEL, "Voice session", NotificationManager.IMPORTANCE_LOW)
            )
            val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val stop = PendingIntent.getService(
                this, session.toInt(),
                Intent(this, VoiceService::class.java).setAction(STOP).putExtra(SESSION, session), immutable
            )
            val open = PendingIntent.getActivity(
                this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                immutable
            )
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_voice).setContentTitle("Harbour Test voice session")
                .setContentText("Microphone access enabled for discord.com")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_voice), "End session", stop
                ).build()).build()
            startForeground(72, notification)
            active = session
            if (!screen.access.voiceReady(session)) {
                active = 0L
                stopSelf()
            }
        } catch (_: RuntimeException) {
            active = 0L
            screen.access.failed(session)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val ended = active
        active = 0L
        if (ended != 0L) owner.get()?.endVoice(ended)
        super.onDestroy()
    }
}
