package com.ntv2.app.feature.update.installer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ntv2.app.R

/**
 * O próprio app acabou de ser atualizado (o sistema o encerrou para trocar o APK): tenta abrir de novo.
 * No Android 10+ o sistema pode barrar abrir uma tela a partir de segundo plano; por isso também
 * avisa por notificação "toque para abrir" (onde o app tem permissão de notificar).
 */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { context.startActivity(launch) }.onFailure { Log.w(TAG, "Não reabriu sozinho", it) }
        runCatching { notifyUpdated(context, launch) }.onFailure { Log.w(TAG, "Sem notificação de atualizado", it) }
    }

    private fun notifyUpdated(context: Context, launch: Intent) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Atualizações do app", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_nbr_download)
            .setContentTitle("NTV atualizado")
            .setContentText("Toque para abrir a nova versão.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60 * 1000L)
            .build()
        @Suppress("MissingPermission") // areNotificationsEnabled() acima cobre a permissão do Android 13+.
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val TAG = "AppUpdatedReceiver"
        private const val CHANNEL = "app_updates"
        const val NOTIFICATION_ID = 4107
    }
}
