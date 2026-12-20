package com.asap3210.autowhatsapp

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WatchedContact(
    val name: String,
    val number: String,
    val messageIndex: Int,
    /** Si es false, se responde a cualquier hora. */
    val scheduleEnabled: Boolean = false,
    /** Minutos desde medianoche. */
    val scheduleStart: Int = 9 * 60,
    val scheduleEnd: Int = 21 * 60,
) {
    /** true si a esta hora toca responder a este número. El rango puede cruzar la medianoche. */
    fun isWithinSchedule(now: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        if (!scheduleEnabled) return true
        val t = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        return when {
            scheduleStart == scheduleEnd -> true
            scheduleStart < scheduleEnd -> t in scheduleStart until scheduleEnd
            else -> t >= scheduleStart || t < scheduleEnd
        }
    }

    fun scheduleText(): String {
        fun fmt(m: Int) = String.format(java.util.Locale.ROOT, "%02d:%02d", m / 60, m % 60)
        return when {
            !scheduleEnabled || scheduleStart == scheduleEnd -> "a cualquier hora"
            scheduleStart < scheduleEnd -> "de ${fmt(scheduleStart)} a ${fmt(scheduleEnd)}"
            else -> "de ${fmt(scheduleStart)} a ${fmt(scheduleEnd)} (día siguiente)"
        }
    }
}

enum class TriggerMode { RINGS, SECONDS }

/** Todos los ajustes y el estado de la app, guardados en SharedPreferences. */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("auto_whatsapp", Context.MODE_PRIVATE)

    // ---- Ajustes ----

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    var triggerMode: TriggerMode
        get() = TriggerMode.valueOf(prefs.getString("trigger_mode", TriggerMode.RINGS.name)!!)
        set(v) = prefs.edit().putString("trigger_mode", v.name).apply()

    var rings: Int
        get() = prefs.getInt("rings", 2)
        set(v) = prefs.edit().putInt("rings", v).apply()

    var secondsPerRing: Int
        get() = prefs.getInt("seconds_per_ring", 5)
        set(v) = prefs.edit().putInt("seconds_per_ring", v).apply()

    var seconds: Int
        get() = prefs.getInt("seconds", 10)
        set(v) = prefs.edit().putInt("seconds", v).apply()

    var countryCode: String
        get() = prefs.getString("country_code", "34")!!
        set(v) = prefs.edit().putString("country_code", v).apply()

    var sendWhatsApp: Boolean
        get() = prefs.getBoolean("send_whatsapp", true)
        set(v) = prefs.edit().putBoolean("send_whatsapp", v).apply()

    var sendSms: Boolean
        get() = prefs.getBoolean("send_sms", true)
        set(v) = prefs.edit().putBoolean("send_sms", v).apply()

    var useBusiness: Boolean
        get() = prefs.getBoolean("use_business", false)
        set(v) = prefs.edit().putBoolean("use_business", v).apply()

    val whatsAppPackage: String
        get() = if (useBusiness) "com.whatsapp.w4b" else "com.whatsapp"

    /** Segundos que tiene que sonar la llamada sin contestar para enviar el mensaje. */
    val thresholdSeconds: Int
        get() = when (triggerMode) {
            TriggerMode.RINGS -> rings * secondsPerRing
            TriggerMode.SECONDS -> seconds
        }

    var messages: List<String>
        get() {
            val raw = prefs.getString("messages", null) ?: return DEFAULT_MESSAGES
            val arr = JSONArray(raw)
            return List(arr.length()) { arr.getString(it) }
        }
        set(v) = prefs.edit().putString("messages", JSONArray(v).toString()).apply()

    var contacts: List<WatchedContact>
        get() {
            val arr = JSONArray(prefs.getString("contacts", "[]"))
            return List(arr.length()) {
                val o = arr.getJSONObject(it)
                WatchedContact(
                    o.getString("name"),
                    o.getString("number"),
                    o.optInt("message", 0),
                    o.optBoolean("schedule", false),
                    o.optInt("start", 9 * 60),
                    o.optInt("end", 21 * 60),
                )
            }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach {
                arr.put(
                    JSONObject().put("name", it.name).put("number", it.number).put("message", it.messageIndex)
                        .put("schedule", it.scheduleEnabled).put("start", it.scheduleStart).put("end", it.scheduleEnd)
                )
            }
            prefs.edit().putString("contacts", arr.toString()).apply()
        }

    fun messageFor(contact: WatchedContact): String {
        val list = messages
        if (list.isEmpty()) return DEFAULT_MESSAGES.first()
        return list[contact.messageIndex.coerceIn(0, list.size - 1)]
    }

    // ---- Estado de la llamada en curso ----

    var lastCallState: String
        get() = prefs.getString("call_state", "IDLE")!!
        set(v) = prefs.edit().putString("call_state", v).commit().let { }

    var ringStart: Long
        get() = prefs.getLong("ring_start", 0L)
        set(v) = prefs.edit().putLong("ring_start", v).commit().let { }

    var ringNumber: String?
        get() = prefs.getString("ring_number", null)
        set(v) = prefs.edit().putString("ring_number", v).commit().let { }

    var answered: Boolean
        get() = prefs.getBoolean("answered", false)
        set(v) = prefs.edit().putBoolean("answered", v).commit().let { }

    // ---- Envío pendiente ----

    var pendingNumber: String?
        get() = prefs.getString("pending_number", null)
        set(v) = prefs.edit().putString("pending_number", v).commit().let { }

    var pendingText: String?
        get() = prefs.getString("pending_text", null)
        set(v) = prefs.edit().putString("pending_text", v).commit().let { }

    var pendingName: String?
        get() = prefs.getString("pending_name", null)
        set(v) = prefs.edit().putString("pending_name", v).commit().let { }

    /** Momento en que se creó el envío pendiente. */
    var pendingCreatedAt: Long
        get() = prefs.getLong("pending_created", 0L)
        set(v) = prefs.edit().putLong("pending_created", v).commit().let { }

    /** Momento en que se abrió WhatsApp para enviarlo (0 = aún no abierto). */
    var pendingLaunchedAt: Long
        get() = prefs.getLong("pending_launched", 0L)
        set(v) = prefs.edit().putLong("pending_launched", v).commit().let { }

    fun hasPending(): Boolean {
        if (pendingNumber == null) return false
        if (System.currentTimeMillis() - pendingCreatedAt > PENDING_EXPIRY_MS) {
            log("Envío a ${pendingName ?: pendingNumber} caducado sin enviar")
            clearPending()
            return false
        }
        return true
    }

    fun clearPending() {
        prefs.edit()
            .remove("pending_number").remove("pending_text").remove("pending_name")
            .remove("pending_created").remove("pending_launched")
            .commit()
    }

    // ---- Registro ----

    val logLines: List<String>
        get() {
            val arr = JSONArray(prefs.getString("log", "[]"))
            return List(arr.length()) { arr.getString(it) }
        }

    @Synchronized
    fun log(line: String) {
        val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale("es", "ES")).format(Date())
        val lines = (listOf("$stamp  $line") + logLines).take(50)
        prefs.edit().putString("log", JSONArray(lines).toString()).apply()
    }

    fun clearLog() = prefs.edit().remove("log").apply()

    companion object {
        const val PENDING_EXPIRY_MS = 6 * 60 * 60 * 1000L // 6 horas

        val DEFAULT_MESSAGES = listOf(
            "Hola, en estos momentos no te puedo contestar. Cuando pueda te llamo. Si quieres mándame un mensaje y cuando pueda te contesto. Un beso 😘 (Mensaje automático)",
            "Hola, en estos momentos no te puedo contestar. Cuando pueda te llamo. Gracias. (Mensaje automático)",
            "Mensaje automático: no he podido contestar tu llamada. Te respondo en cuanto pueda.",
            "Mensaje automático: ahora mismo estoy ocupado. Te llamo en cuanto pueda.",
            "Mensaje automático: estoy conduciendo. Te devuelvo la llamada cuando pueda.",
            "Mensaje automático: estoy en una reunión. Te contesto en cuanto termine.",
        )
    }
}
