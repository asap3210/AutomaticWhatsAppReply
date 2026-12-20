package com.asap3210.autowhatsapp

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object WhatsAppSender {
    private const val CHANNEL_ID = "envios"

    /** Guarda el envío como pendiente e intenta hacerlo ya. */
    fun queue(context: Context, name: String, number: String, text: String) {
        val store = Store(context)
        store.pendingName = name
        store.pendingNumber = number
        store.pendingText = text
        store.pendingCreatedAt = System.currentTimeMillis()
        store.pendingLaunchedAt = 0L

        val service = WhatsAppAccessibilityService.instance
        if (service == null) {
            store.log("$name: el servicio de accesibilidad no está activo, aviso para enviar a mano")
            notifyManualSend(context, name, number, text)
            store.clearPending()
            return
        }
        service.resetUnlockAttempt()
        service.launchPendingIfPossible()
    }

    fun isDeviceUnlocked(context: Context): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    fun buildWhatsAppIntent(context: Context, number: String, text: String): Intent {
        val store = Store(context)
        val phone = PhoneUtils.toInternational(number, store.countryCode)
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$phone&text=${Uri.encode(text)}")
        return Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(store.whatsAppPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
    }

    /** Plan B: notificación que, al tocarla, abre WhatsApp con el mensaje ya escrito. */
    fun notifyManualSend(context: Context, name: String, number: String, text: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Mensajes por enviar", NotificationManager.IMPORTANCE_HIGH)
        )
        val pending = PendingIntent.getActivity(
            context,
            number.hashCode(),
            buildWhatsAppIntent(context, number, text),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("Toca para enviar el WhatsApp a $name")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(number.hashCode(), notification)
    }
}
