package com.asap3210.autowhatsapp

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.os.Build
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

    /** Evita repetir el intento de desbloqueo en bucle para el mismo envío. */
    private var unlockAttempted = false

    /** true si la app quitó la pantalla de bloqueo y debe volver a bloquear tras enviar. */
    var relockAfterSend = false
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

    fun resetUnlockAttempt() {
        unlockAttempted = false
    }

    /** Abre WhatsApp para el envío pendiente si el móvil está desbloqueado. */
    fun launchPendingIfPossible() {
        if (!store.hasPending()) return
        val name = store.pendingName ?: ""
        val number = store.pendingNumber ?: return
        val text = store.pendingText ?: return
        if (isWaitingToSend()) return // WhatsApp ya está abierto para este envío.

        if (!WhatsAppSender.isDeviceUnlocked(this)) {
            val keyguard = getSystemService(KeyguardManager::class.java)
            if (!keyguard.isDeviceLocked && !unlockAttempted) {
                // Bloqueo sin PIN/patrón/huella, o Smart Lock activo: se puede quitar la
                // pantalla de bloqueo sin credenciales, enviar y volver a bloquear.
                unlockAttempted = true
                store.log("$name: móvil bloqueado sin contraseña, despertando pantalla para enviar")
                startActivity(Intent(this, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                store.log("$name: móvil bloqueado con PIN, patrón o huella, se enviará al desbloquearlo")
            }
            return
        }
        unlockAttempted = false
        try {
            startActivity(WhatsAppSender.buildWhatsAppIntent(this, number, text))
        } catch (e: Exception) {
            store.log("$name: no se pudo abrir WhatsApp (${e.javaClass.simpleName}), aviso para enviar a mano")
            WhatsAppSender.notifyManualSend(this, name, number, text)
            store.clearPending()
            return
        }
        store.pendingLaunchedAt = System.currentTimeMillis()

        // Además de reaccionar a los eventos, revisa la pantalla cada medio segundo por si
        // WhatsApp no envía eventos cuando el chat termina de cargarse.
        handler.post(pollRunnable)

        // Si en este tiempo no se ha encontrado el botón Enviar, pasa al plan B.
        handler.postDelayed({
            if (store.pendingNumber == number && store.pendingLaunchedAt != 0L) {
                store.log("$name: no se pudo pulsar Enviar (${describeSendCandidates()}), aviso para enviar a mano")
                WhatsAppSender.notifyManualSend(this, name, number, text)
                store.clearPending()
            }
        }, SEND_TIMEOUT_MS)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!isWaitingToSend()) return
            trySend()
            if (isWaitingToSend()) handler.postDelayed(this, 500)
        }
    }

    private fun isWaitingToSend(): Boolean {
        val launchedAt = store.pendingLaunchedAt
        return launchedAt != 0L && System.currentTimeMillis() - launchedAt <= SEND_TIMEOUT_MS
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::store.isInitialized) return
        if (event.packageName?.toString() != store.whatsAppPackage) return
        if (isWaitingToSend()) trySend()
    }

    private fun trySend() {
        val root = whatsAppRoot() ?: return
        val button = findSendButton(root) ?: return
        val target = clickableSelfOrParent(button) ?: return
        if (!target.isEnabled) return

        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            store.log("${store.pendingName}: WhatsApp enviado")
            store.clearPending()
            handler.removeCallbacks(pollRunnable)
            // Vuelve a la pantalla de inicio para no dejar WhatsApp abierto.
            val relock = relockAfterSend
            relockAfterSend = false
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
                // Si la app quitó la pantalla de bloqueo, la vuelve a poner.
                if (relock && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }, 500)
                }
            }, 800)
        }
    }

    /** Raíz de la ventana de WhatsApp, aunque no sea la ventana activa. */
    private fun whatsAppRoot(): AccessibilityNodeInfo? {
        val pkg = store.whatsAppPackage
        rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg }?.let { return it }
        return windows.mapNotNull { it.root }.firstOrNull { it.packageName?.toString() == pkg }
    }

    private fun findSendButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val pkg = store.whatsAppPackage
        for (id in SEND_IDS) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").firstOrNull()?.let { return it }
        }
        return findByDescription(root, 0)
    }

    /** Recorre la pantalla buscando un elemento cuya descripción sea "Enviar"/"Send". */
    private fun findByDescription(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 40) return null
        val desc = node.contentDescription?.toString()?.trim()
        if (desc != null && SEND_LABELS.any { desc.equals(it, ignoreCase = true) }) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findByDescription(child, depth + 1)?.let { return it }
        }
        return null
    }

    private fun clickableSelfOrParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var steps = 0
        while (current != null && steps < 5) {
            if (current.isClickable) return current
            current = current.parent
            steps++
        }
        return null
    }

    /** Texto de diagnóstico para el registro cuando no se consigue enviar. */
    private fun describeSendCandidates(): String {
        val root = whatsAppRoot() ?: return "ventana de WhatsApp no visible"
        val found = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || found.size >= 5) return
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            if (id.contains("send", ignoreCase = true) || desc.contains("envi", ignoreCase = true) ||
                desc.contains("send", ignoreCase = true)
            ) found += "${id.substringAfter(":id/")}|$desc|click=${node.isClickable}"
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return if (found.isEmpty()) "sin botón Enviar a la vista" else found.joinToString("; ")
    }

    companion object {
        @Volatile
        var instance: WhatsAppAccessibilityService? = null
            private set

        private const val SEND_TIMEOUT_MS = 30_000L
        private val SEND_LABELS = listOf("Enviar", "Send")
        private val SEND_IDS = listOf("send", "send_container", "conversation_send", "send_button")
    }
}
