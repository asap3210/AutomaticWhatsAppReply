package com.asap3210.autowhatsapp

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager

/**
 * Actividad invisible que enciende la pantalla y quita la pantalla de bloqueo cuando
 * no hace falta PIN, patrón ni huella (bloqueo por deslizar o Smart Lock activo).
 * Después pide al servicio de accesibilidad que abra WhatsApp y envíe.
 */
class WakeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        val store = Store(this)
        val keyguard = getSystemService(KeyguardManager::class.java)
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                WhatsAppAccessibilityService.instance?.let {
                    it.relockAfterSend = true
                    it.launchPendingIfPossible()
                }
                finish()
            }

            override fun onDismissError() {
                store.log("No se pudo quitar la pantalla de bloqueo, se enviará al desbloquear")
                finish()
            }

            override fun onDismissCancelled() {
                store.log("Desbloqueo cancelado, se enviará al desbloquear")
                finish()
            }
        })
    }
}
