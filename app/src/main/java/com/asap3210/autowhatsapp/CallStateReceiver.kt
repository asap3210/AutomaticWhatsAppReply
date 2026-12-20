package com.asap3210.autowhatsapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Sigue el estado de las llamadas entrantes:
 * RINGING -> empieza a contar; OFFHOOK -> contestada; IDLE -> fin de llamada.
 * Si la llamada terminó sin contestar, delega en [MissedCallWorker] la decisión de enviar.
 *
 * Android envía este broadcast dos veces por cambio de estado (una con número y otra sin él),
 * por eso el estado se guarda y los duplicados se ignoran.
 */
class CallStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val store = Store(context)
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        val now = System.currentTimeMillis()

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (store.lastCallState != STATE_RINGING) {
                    store.ringStart = now
                    store.ringNumber = null
                    store.answered = false
                    store.lastCallState = STATE_RINGING
                }
                if (!number.isNullOrBlank()) store.ringNumber = number
            }

            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (store.lastCallState == STATE_RINGING) store.answered = true
                store.lastCallState = STATE_OFFHOOK
            }

            TelephonyManager.EXTRA_STATE_IDLE -> {
                val wasRinging = store.lastCallState == STATE_RINGING
                store.lastCallState = STATE_IDLE
                if (!wasRinging || store.answered || store.ringStart == 0L) return

                val ringSeconds = ((now - store.ringStart) / 1000).toInt()
                val request = OneTimeWorkRequestBuilder<MissedCallWorker>()
                    // Pequeña espera para que el registro de llamadas ya tenga la llamada perdida.
                    .setInitialDelay(3, TimeUnit.SECONDS)
                    .setInputData(
                        workDataOf(
                            MissedCallWorker.KEY_NUMBER to (store.ringNumber ?: number),
                            MissedCallWorker.KEY_RING_SECONDS to ringSeconds,
                            MissedCallWorker.KEY_RING_START to store.ringStart,
                        )
                    )
                    .build()
                WorkManager.getInstance(context).enqueue(request)
            }
        }
    }

    companion object {
        const val STATE_RINGING = "RINGING"
        const val STATE_OFFHOOK = "OFFHOOK"
        const val STATE_IDLE = "IDLE"
    }
}
