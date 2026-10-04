package com.openapps.fintrack.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.openapps.fintrack.domain.repository.FinanceRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ServerService : Service() {
    @Inject lateinit var repository: FinanceRepository

    private val NOTIFICATION_ID = 888
    private val channelId = "server_status"

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Server Status", NotificationManager.IMPORTANCE_LOW)
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val httpPort = intent?.getIntExtra("httpPort", 8080) ?: 8080
        val httpsPort = intent?.getIntExtra("httpsPort", 8443) ?: 8443
        
        val stopIntent = Intent(this, ServerActionReceiver::class.java).apply {
            action = "STOP_SERVER"
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this, 0, stopIntent, 
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("FinTrack Server Online")
            .setContentText("Access from: http://localhost:$httpPort")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Server", stopPendingIntent)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } catch (e: Exception) {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e("ServerService", "Failed to start foreground", e)
        }

        val serverManager = ServerManager.getInstance(this, repository)
        serverManager.startServerInternal(httpPort, httpsPort)

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        val serverManager = ServerManager.getInstance(this, repository)
        serverManager.stopServerSync()
        stopForeground(true)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
