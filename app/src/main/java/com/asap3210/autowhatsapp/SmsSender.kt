package com.asap3210.autowhatsapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

/** Envía el mensaje por SMS. Funciona aunque el móvil esté bloqueado. */
object SmsSender {
    fun send(context: Context, name: String, number: String, text: String) {
        val store = Store(context)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            store.log("$name: falta el permiso de SMS, no se envía el SMS")
            return
        }
        try {
            val sms: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val phone = "+" + PhoneUtils.toInternational(number, store.countryCode)
            val smsText = withoutEmoji(text)
            val parts = sms.divideMessage(smsText)
            if (parts.size > 1) {
                sms.sendMultipartTextMessage(phone, null, parts, null, null)
            } else {
                sms.sendTextMessage(phone, null, smsText, null, null)
            }
            store.log("$name: SMS enviado (${parts.size} SMS)")
        } catch (e: Exception) {
            store.log("$name: error al enviar el SMS (${e.javaClass.simpleName})")
        }
    }

    /** Quita emojis (solo en el SMS): con emoji el SMS ocupa más del doble. */
    fun withoutEmoji(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val type = Character.getType(cp)
            val isEmoji = Character.isSupplementaryCodePoint(cp) ||
                type == Character.OTHER_SYMBOL.toInt() ||
                cp == 0x200D || // unión de emojis
                cp in 0xFE00..0xFE0F // selectores de variante
            if (!isEmoji) out.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return out.toString().replace(Regex(" {2,}"), " ").replace(" .", ".").trim()
    }
}
