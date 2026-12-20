package com.asap3210.autowhatsapp

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat

/**
 * Abre WhatsApp con el mensaje escrito y pulsa "Enviar".
 * Solo actúa cuando hay un envío pendiente creado por la propia app y WhatsApp se abrió hace poco.
 * Si el móvil está bloqueado, espera a que se desbloquee.
 */
class WhatsAppAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: Store

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Deja un momento para que se cierre la pantalla de bloqueo.
            handler.postDelayed({ launchPendingIfPossible() }, 1500)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = Store(this)
        instance = this
        ContextCompat.registerReceiver(
            this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        launchPendingIfPossible()
    }

    override fun onDestroy() {
        instance = null
        runCatching { unregisterReceiver(unlockReceiver) }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    /** Abre WhatsApp para el envío pendiente si el móvil está desbloqueado. */
    fun launchPendingIfPossible() {
        if (!store.hasPending()) return
        val name = store.pendingName ?: ""
        val number = store.pendingNumber ?: return
        val text = store.pendingText ?: return

        if (!WhatsAppSender.isDeviceUnlocked(this)) {
            store.log("$name: móvil bloqueado, se enviará al desbloquearlo")
            return
        }
        try {
            startActivity(WhatsAppSender.buildWhatsAppIntent(this, number, text))
        } catch (e: Exception) {
            store.log("$name: no se pudo abrir WhatsApp (${e.javaClass.simpleName}), aviso para enviar a mano")
            WhatsAppSender.notifyManualSend(this, name, number, text)
            store.clearPending()
            return
        }
        store.pendingLaunchedAt = System.currentTimeMillis()

        // Si en este tiempo no se ha encontrado el botón Enviar, pasa al plan B.
        handler.postDelayed({
            if (store.pendingNumber == number && store.pendingLaunchedAt != 0L) {
                store.log("$name: no se encontró el botón Enviar, aviso para enviar a mano")
                WhatsAppSender.notifyManualSend(this, name, number, text)
                store.clearPending()
            }
        }, SEND_TIMEOUT_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::store.isInitialized) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != store.whatsAppPackage) return

        val launchedAt = store.pendingLaunchedAt
        if (launchedAt == 0L || System.currentTimeMillis() - launchedAt > SEND_TIMEOUT_MS) return

        val root = rootInActiveWindow ?: return
        val sendButton = findSendButton(root, pkg) ?: return
        if (!sendButton.isEnabled) return

        if (sendButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            store.log("${store.pendingName}: WhatsApp enviado")
            store.clearPending()
            // Vuelve a la pantalla de inicio para no dejar WhatsApp abierto.
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 800)
        }
    }

    private fun findSendButton(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull()?.let { return it }
        for (label in SEND_LABELS) {
            root.findAccessibilityNodeInfosByText(label)
                .firstOrNull { it.isClickable && it.contentDescription?.toString().equals(label, ignoreCase = true) }
                ?.let { return it }
        }
        return null
    }

    companion object {
        @Volatile
        var instance: WhatsAppAccessibilityService? = null
            private set

        private const val SEND_TIMEOUT_MS = 30_000L
        private val SEND_LABELS = listOf("Enviar", "Send")
    }
}
