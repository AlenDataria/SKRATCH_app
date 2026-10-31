package com.alen.musicapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlin.concurrent.thread

// Keeps downloads going when the app is closed, one song at a time, from the Downloads queue.
// shortcut: the queue lives in memory, so songs still queued are lost if Android kills the process.
class DownloadService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Download", NotificationManager.IMPORTANCE_LOW)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification("Download in corso", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification("Download in corso", 0))
        }
        // Downloads.enqueue starts the service only when no worker is running, so each start owns one worker.
        thread {
            while (true) {
                val song = Downloads.next() ?: break
                var shown = -1
                Downloads.download(this, song) { p ->
                    val percent = (p * 100).toInt()
                    if (percent != shown) { // Android throttles notifications updated too often
                        shown = percent
                        notify(song.title, percent)
                    }
                }
            }
            // stopSelf(startId) is ignored if a newer start arrived, so a fresh worker isn't cut off.
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun notification(title: String, percent: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setProgress(100, percent, false)
        .setOngoing(true)
        .setSilent(true)
        .build()

    @Suppress("MissingPermission") // without the notification permission Android just doesn't show it
    private fun notify(title: String, percent: Int) {
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(title, percent))
    }
}

private const val CHANNEL = "downloads"
private const val NOTIFICATION_ID = 2
