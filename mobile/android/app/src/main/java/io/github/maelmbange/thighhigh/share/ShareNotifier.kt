package io.github.maelmbange.thighhigh.share

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.maelmbange.thighhigh.MainActivity
import io.github.maelmbange.thighhigh.R

/**
 * "Demande de réception" as a notification, when the app isn't on screen:
 * the same question with [Refuser] and [Accepter] (docs/share.md, screen 3).
 */
class ShareNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    private fun channel() {
        val system = context.getSystemService(NotificationManager::class.java)
        if (system.getNotificationChannel(CHANNEL) == null) {
            system.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.share_channel), NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }

    fun showPrompt(offer: Incoming) {
        val title = context.resources.getQuantityString(
            R.plurals.share_request, offer.toReceive, offer.from.name, offer.toReceive, formatSize(offer.bytes),
        )
        val seconds = ((offer.deadline - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        val text = listOfNotNull(
            offer.playlist?.let { context.getString(R.string.share_playlist_name, it) },
            context.getString(R.string.share_answer_within, seconds),
        ).joinToString(" · ")
        post(offer.id, title, text, offer.covers.firstOrNull { it != null })
    }

    fun showRelayPrompt(ask: RelayPrompt) {
        post(ask.id, context.getString(R.string.share_relay_title), context.getString(R.string.share_relay_request, ask.from.name) + " " + ask.url, null)
    }

    /** "<Nom> veut s'associer à cet appareil", with the code to compare. */
    fun showPairRequest(ask: PairRequest) {
        post(
            ask.id,
            context.getString(R.string.share_pair_request, ask.name),
            context.getString(R.string.share_pair_request_code, ask.code.chunked(3).joinToString(" ")),
            null,
            context.getString(R.string.share_pair_accept),
        )
    }

    private fun post(id: Long, title: String, text: String, cover: android.graphics.Bitmap?, acceptLabel: String = context.getString(R.string.share_accept)) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        channel()
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(accept: Boolean) = PendingIntent.getBroadcast(
            context, if (accept) 1 else 2,
            Intent(context, ShareActionReceiver::class.java)
                .putExtra(ShareActionReceiver.EXTRA_ID, id)
                .putExtra(ShareActionReceiver.EXTRA_ACCEPT, accept),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setLargeIcon(cover)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .addAction(0, context.getString(R.string.share_decline), action(false))
            .addAction(0, acceptLabel, action(true))
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun cancelPrompt() = manager.cancel(NOTIFICATION_ID)

    private companion object {
        const val CHANNEL = "share"
        const val NOTIFICATION_ID = 7301
    }
}

/** The notification's two buttons. */
class ShareActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L).takeIf { it >= 0 } ?: return
        onAnswer(id, intent.getBooleanExtra(EXTRA_ACCEPT, false))
        NotificationManagerCompat.from(context).cancel(7301)
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_ACCEPT = "accept"
        /** Set by [ShareController] (it lives as long as the process). */
        @Volatile var onAnswer: (Long, Boolean) -> Unit = { _, _ -> }
    }
}

/** "8,4 Mo", as the mockups write sizes. */
fun formatSize(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return when {
        bytes < 1_000_000 -> "%d Ko".format(java.util.Locale.FRANCE, (bytes / 1000).coerceAtLeast(1))
        mb < 10 -> "%.1f Mo".format(java.util.Locale.FRANCE, mb)
        mb < 1000 -> "%d Mo".format(java.util.Locale.FRANCE, mb.toLong())
        else -> "%.1f Go".format(java.util.Locale.FRANCE, mb / 1000)
    }
}
