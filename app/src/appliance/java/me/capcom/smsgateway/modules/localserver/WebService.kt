package me.capcom.smsgateway.modules.localserver

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

/** Manifest-disabled placeholder; this build has no local HTTP implementation. */
class WebService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }

    companion object {
        private val status = MutableLiveData<Boolean>(false)
        val STATUS: LiveData<Boolean> = status

        @Suppress("UNUSED_PARAMETER")
        fun start(context: Context) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun stop(context: Context) = Unit
    }
}
