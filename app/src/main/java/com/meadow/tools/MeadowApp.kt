package com.meadow.tools

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.meadow.tools.core.Logs

class MeadowApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        AppGraph.init(this)
        Logs.init(filesDir)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("engine", "读屏引擎", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        lateinit var instance: MeadowApp
            private set
    }
}
