package com.asap3210.autowhatsapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Decide si una llamada sin contestar debe generar un WhatsApp y, si es así, lo envía. */
class MissedCallWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.enabled) return Result.success()

        val ringSeconds = inputData.getInt(KEY_RING_SECONDS, 0)
        val ringStart = inputData.getLong(KEY_RING_START, 0L)
        val number = inputData.getString(KEY_NUMBER) ?: numberFromCallLog(ringStart)

        if (number.isNullOrBlank()) {
            store.log("Llamada sin contestar de número oculto o desconocido")
            return Result.success()
        }

        val contact = store.contacts.firstOrNull { PhoneUtils.sameNumber(it.number, number) }
            ?: return Result.success() // No es un número seleccionado.

        if (!contact.isWithinSchedule()) {
            store.log("${contact.name}: llamada fuera de su horario (${contact.scheduleText()}), no se envía nada")
            return Result.success()
        }

        val threshold = store.thresholdSeconds
        if (ringSeconds < threshold) {
            store.log("${contact.name}: sonó ${ringSeconds}s (< ${threshold}s), no se envía nada")
            return Result.success()
        }

        val text = store.messageFor(contact)
        store.log("${contact.name}: sonó ${ringSeconds}s sin contestar, enviando mensaje")
        if (store.sendSms) SmsSender.send(applicationContext, contact.name, contact.number, text)
        if (store.sendWhatsApp) WhatsAppSender.queue(applicationContext, contact.name, contact.number, text)
        return Result.success()
    }

    /** Si el broadcast no traía el número, se busca la última llamada entrante en el registro. */
    private fun numberFromCallLog(since: Long): String? {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) return null
        val cursor = applicationContext.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
            "${CallLog.Calls.DATE} >= ?",
            arrayOf((since - 10_000).toString()),
            "${CallLog.Calls.DATE} DESC",
        ) ?: return null
        cursor.use {
            while (it.moveToNext()) {
                val type = it.getInt(1)
                if (type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE ||
                    type == CallLog.Calls.INCOMING_TYPE
                ) return it.getString(0)
            }
        }
        return null
    }

    companion object {
        const val KEY_NUMBER = "number"
        const val KEY_RING_SECONDS = "ring_seconds"
        const val KEY_RING_START = "ring_start"
    }
}
