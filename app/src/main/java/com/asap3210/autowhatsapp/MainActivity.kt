package com.asap3210.autowhatsapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store

    private lateinit var textStatus: TextView
    private lateinit var radioTrigger: RadioGroup
    private lateinit var groupRings: View
    private lateinit var editRings: EditText
    private lateinit var editSecondsPerRing: EditText
    private lateinit var editSeconds: EditText
    private lateinit var editCountryCode: EditText
    private lateinit var switchBusiness: MaterialSwitch
    private lateinit var listMessages: LinearLayout
    private lateinit var listContacts: LinearLayout
    private lateinit var textLog: TextView

    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CALL_LOG)
            if (store.sendSms) add(Manifest.permission.SEND_SMS)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshStatus()
            if (wizardStep == WizardStep.PERMISSIONS) continueWizard()
        }

    private val contactPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data ?: return@registerForActivityResult
            contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null, null, null,
            )?.use {
                if (it.moveToFirst()) addContact(it.getString(0) ?: "", it.getString(1) ?: "")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)

        textStatus = findViewById(R.id.textStatus)
        radioTrigger = findViewById(R.id.radioTrigger)
        groupRings = findViewById(R.id.groupRings)
        editRings = findViewById(R.id.editRings)
        editSecondsPerRing = findViewById(R.id.editSecondsPerRing)
        editSeconds = findViewById(R.id.editSeconds)
        editCountryCode = findViewById(R.id.editCountryCode)
        switchBusiness = findViewById(R.id.switchBusiness)
        listMessages = findViewById(R.id.listMessages)
        listContacts = findViewById(R.id.listContacts)
        textLog = findViewById(R.id.textLog)

        findViewById<MaterialSwitch>(R.id.switchEnabled).apply {
            isChecked = store.enabled
            setOnCheckedChangeListener { _, checked -> store.enabled = checked }
        }

        findViewById<Button>(R.id.buttonPermissions).setOnClickListener {
            wizardStep = WizardStep.PERMISSIONS
            permissionLauncher.launch(requiredPermissions)
        }
        findViewById<Button>(R.id.buttonAccessibility).setOnClickListener {
            wizardStep = WizardStep.NONE
            continueWizard()
        }
        findViewById<Button>(R.id.buttonBattery).setOnClickListener { requestIgnoreBattery() }

        // Ajustes de cuándo enviar
        radioTrigger.check(if (store.triggerMode == TriggerMode.RINGS) R.id.radioRings else R.id.radioSeconds)
        radioTrigger.setOnCheckedChangeListener { _, _ -> updateTriggerVisibility() }
        editRings.setText(store.rings.toString())
        editSecondsPerRing.setText(store.secondsPerRing.toString())
        editSeconds.setText(store.seconds.toString())
        editCountryCode.setText(store.countryCode)
        switchBusiness.isChecked = store.useBusiness
        setupSchedule()
        findViewById<MaterialSwitch>(R.id.switchSendWhatsApp).apply {
            isChecked = store.sendWhatsApp
            setOnCheckedChangeListener { _, checked -> store.sendWhatsApp = checked }
        }
        findViewById<MaterialSwitch>(R.id.switchSendSms).apply {
            isChecked = store.sendSms
            setOnCheckedChangeListener { _, checked ->
                store.sendSms = checked
                refreshStatus()
            }
        }
        updateTriggerVisibility()
        findViewById<Button>(R.id.buttonSaveSettings).setOnClickListener { saveSettings() }

        // Mensajes
        findViewById<Button>(R.id.buttonAddMessage).setOnClickListener {
            val edit = findViewById<EditText>(R.id.editNewMessage)
            val text = edit.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            store.messages = store.messages + text
            edit.setText("")
            renderMessages()
            renderContacts()
        }

        // Números
        findViewById<Button>(R.id.buttonPickContact).setOnClickListener {
            contactPicker.launch(
                Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
            )
        }
        findViewById<Button>(R.id.buttonAddContact).setOnClickListener {
            val nameEdit = findViewById<EditText>(R.id.editContactName)
            val numberEdit = findViewById<EditText>(R.id.editContactNumber)
            if (addContact(nameEdit.text.toString(), numberEdit.text.toString())) {
                nameEdit.setText("")
                numberEdit.setText("")
            }
        }

        findViewById<Button>(R.id.buttonClearLog).setOnClickListener {
            store.clearLog()
            renderLog()
        }

        renderMessages()
        renderContacts()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        renderLog()
        // Al abrir la app o volver de Ajustes, el asistente busca solo lo que falta.
        // Solo se avanza al volver de una pantalla de Ajustes abierta por el asistente;
        // las peticiones de permisos avanzan desde su propio resultado.
        if (!wizardShownOnce) {
            wizardShownOnce = true
            continueWizard()
        } else if (awaitingSettingsReturn) {
            awaitingSettingsReturn = false
            continueWizard()
        }
    }

    private var awaitingSettingsReturn = false

    private var wizardShownOnce = false

    // ---- Estado y permisos ----

    private fun refreshStatus() {
        val permissionsOk = requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        val accessibilityOk = isAccessibilityEnabled()
        val batteryOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val whatsAppOk = isInstalled(store.whatsAppPackage)

        fun mark(ok: Boolean) = if (ok) "✅" else "❌"
        textStatus.text = buildString {
            appendLine("${mark(permissionsOk)} Permisos de llamadas${if (store.sendSms) ", SMS" else ""} y notificaciones")
            appendLine("${mark(accessibilityOk)} Servicio de accesibilidad (para pulsar Enviar)")
            appendLine("${mark(batteryOk)} Sin optimización de batería (recomendado)")
            append("${mark(whatsAppOk)} ${if (store.useBusiness) "WhatsApp Business" else "WhatsApp"} instalado")
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = ComponentName(this, WhatsAppAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    // ---- Asistente de permisos ----
    //
    // Ninguna app puede concederse a sí misma la accesibilidad ni los "ajustes restringidos":
    // el asistente lleva al usuario a cada pantalla, le dice qué pulsar y, al volver,
    // comprueba si ya está hecho y pasa al siguiente paso.

    private enum class WizardStep { NONE, PERMISSIONS, PERMISSIONS_SETTINGS, ACCESSIBILITY, RESTRICTED, ACCESSIBILITY_AGAIN, BATTERY }

    private var wizardStep = WizardStep.NONE
    private var wizardDialog: AlertDialog? = null

    private fun permissionsGranted() = requiredPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun missingPermissionNames(): String = requiredPermissions
        .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        .map {
            when (it) {
                Manifest.permission.SEND_SMS -> "SMS"
                Manifest.permission.READ_CALL_LOG -> "Registro de llamadas"
                Manifest.permission.READ_PHONE_STATE -> "Teléfono"
                else -> "Notificaciones"
            }
        }
        .distinct()
        .joinToString(", ")

    private fun batteryOk() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** Decide el siguiente paso pendiente y lo muestra. Se llama al abrir la app y al volver de Ajustes. */
    private fun continueWizard() {
        wizardDialog?.dismiss()
        val next = when {
            // Si tras pedirlos siguen denegados (Android los bloquea sin preguntar en apps
            // instaladas fuera de Play Store, sobre todo el de SMS), se va a la ficha de la app.
            !permissionsGranted() ->
                if (wizardStep == WizardStep.PERMISSIONS) WizardStep.PERMISSIONS_SETTINGS
                else WizardStep.PERMISSIONS
            !isAccessibilityEnabled() -> when (wizardStep) {
                // Volvemos de intentar activar la accesibilidad y sigue apagada:
                // en Android 13+ casi seguro está bloqueada como "ajuste restringido".
                WizardStep.ACCESSIBILITY ->
                    if (Build.VERSION.SDK_INT >= 33) WizardStep.RESTRICTED else WizardStep.ACCESSIBILITY
                WizardStep.RESTRICTED -> WizardStep.ACCESSIBILITY_AGAIN
                WizardStep.ACCESSIBILITY_AGAIN ->
                    if (Build.VERSION.SDK_INT >= 33) WizardStep.RESTRICTED else WizardStep.ACCESSIBILITY
                else -> WizardStep.ACCESSIBILITY
            }
            !batteryOk() && wizardStep != WizardStep.BATTERY -> WizardStep.BATTERY
            else -> WizardStep.NONE
        }
        if (next == WizardStep.NONE) {
            if (wizardStep != WizardStep.NONE) toast("Todo listo ✅ La app ya puede enviar sola")
            wizardStep = WizardStep.NONE
            return
        }
        showWizardStep(next)
    }

    private fun showWizardStep(step: WizardStep) {
        val label = getString(R.string.accessibility_label)
        val (title, message, button) = when (step) {
            WizardStep.PERMISSIONS -> Triple(
                "Paso 1: permisos",
                "La app necesita ver las llamadas entrantes, enviar SMS y mostrar avisos. Pulsa Continuar y acepta todo lo que te pregunte.",
                "Continuar",
            )
            WizardStep.PERMISSIONS_SETTINGS -> Triple(
                "Paso 1b: desbloquear permisos",
                "Android no ha dejado conceder ${missingPermissionNames()}. Te llevo a la información de la app:\n\n" +
                    "1. Pulsa el menú ⋮ arriba a la derecha y elige \"Permitir ajustes restringidos\" (confírmalo con tu PIN o huella). Si no aparece, sigue con el punto 2.\n" +
                    "2. Entra en Permisos y pon en Permitir: ${missingPermissionNames()}.\n" +
                    "3. Vuelve aquí con la flecha atrás.",
                "Ir a info de la app",
            )
            WizardStep.ACCESSIBILITY -> Triple(
                "Paso 2: accesibilidad",
                "Te llevo a la pantalla de \"$label\". Activa el interruptor y acepta.\n\n" +
                    "Si sale un aviso de \"Ajuste restringido\" o el interruptor no se deja activar, pulsa Aceptar en el aviso y vuelve aquí con la flecha atrás: te llevo a desbloquearlo.",
                "Ir a accesibilidad",
            )
            WizardStep.RESTRICTED -> Triple(
                "Paso 3: permitir ajustes restringidos",
                "Android bloquea la accesibilidad en apps instaladas fuera de Play Store. Te llevo a la información de la app:\n\n" +
                    "1. Pulsa el menú ⋮ arriba a la derecha.\n" +
                    "2. Elige \"Permitir ajustes restringidos\" y confirma con tu PIN o huella.\n" +
                    "3. Vuelve aquí con la flecha atrás.\n\n" +
                    "Si no ves el menú ⋮, vuelve atrás y repite el paso de accesibilidad: la opción solo aparece después de que Android la bloquee una vez.",
                "Ir a info de la app",
            )
            WizardStep.ACCESSIBILITY_AGAIN -> Triple(
                "Paso 4: activar accesibilidad",
                "Ahora sí: te llevo otra vez a \"$label\". Activa el interruptor, acepta y vuelve aquí.",
                "Ir a accesibilidad",
            )
            WizardStep.BATTERY -> Triple(
                "Último paso: batería",
                "Para que Android no cierre la app cuando no la usas, permite que funcione sin optimización de batería. Pulsa Permitir en el siguiente aviso.",
                "Continuar",
            )
            WizardStep.NONE -> return
        }
        wizardStep = step
        wizardDialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(button) { _, _ -> runWizardStep(step) }
            .setNegativeButton("Más tarde") { _, _ -> wizardStep = WizardStep.NONE }
            .show()
    }

    private fun runWizardStep(step: WizardStep) {
        when (step) {
            WizardStep.PERMISSIONS -> permissionLauncher.launch(requiredPermissions)
            WizardStep.PERMISSIONS_SETTINGS -> {
                awaitingSettingsReturn = true
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            WizardStep.ACCESSIBILITY, WizardStep.ACCESSIBILITY_AGAIN -> {
                awaitingSettingsReturn = true
                openAccessibilityPage()
            }
            WizardStep.RESTRICTED -> {
                awaitingSettingsReturn = true
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            WizardStep.BATTERY -> {
                awaitingSettingsReturn = true
                requestIgnoreBattery()
            }
            WizardStep.NONE -> Unit
        }
    }

    /** Abre directamente la ficha del servicio de accesibilidad de esta app, o la lista si no se puede. */
    private fun openAccessibilityPage() {
        val component = ComponentName(this, WhatsAppAccessibilityService::class.java)
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, component.flattenToString())
        try {
            startActivity(direct)
        } catch (e: Exception) {
            val list = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                // Algunos móviles resaltan la opción con esta clave.
                val key = component.flattenToString()
                putExtra(":settings:fragment_args_key", key)
                putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) })
            }
            startActivity(list)
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBattery() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        )
    }

    // ---- Ajustes ----

    private fun updateTriggerVisibility() {
        val rings = radioTrigger.checkedRadioButtonId == R.id.radioRings
        groupRings.visibility = if (rings) View.VISIBLE else View.GONE
        editSeconds.visibility = if (rings) View.GONE else View.VISIBLE
    }

    private fun saveSettings() {
        val rings = editRings.text.toString().toIntOrNull()
        val perRing = editSecondsPerRing.text.toString().toIntOrNull()
        val seconds = editSeconds.text.toString().toIntOrNull()
        if (rings == null || rings < 1 || perRing == null || perRing < 1 || seconds == null || seconds < 1) {
            toast("Revisa los números: tienen que ser 1 o más")
            return
        }
        store.triggerMode =
            if (radioTrigger.checkedRadioButtonId == R.id.radioRings) TriggerMode.RINGS else TriggerMode.SECONDS
        store.rings = rings
        store.secondsPerRing = perRing
        store.seconds = seconds
        store.countryCode = editCountryCode.text.toString().filter { it.isDigit() }.ifEmpty { "34" }
        store.useBusiness = switchBusiness.isChecked
        refreshStatus()
        toast("Guardado: se enviará tras ${store.thresholdSeconds} s sonando sin contestar")
    }

    // ---- Horario de actividad ----

    private fun setupSchedule() {
        val group = findViewById<View>(R.id.groupSchedule)
        val startButton = findViewById<Button>(R.id.buttonScheduleStart)
        val endButton = findViewById<Button>(R.id.buttonScheduleEnd)

        fun fmt(minutes: Int) = String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
        fun render() {
            group.visibility = if (store.scheduleEnabled) View.VISIBLE else View.GONE
            startButton.text = "Desde ${fmt(store.scheduleStart)}"
            endButton.text = "Hasta ${fmt(store.scheduleEnd)}"
        }
        fun pick(initial: Int, onPicked: (Int) -> Unit) {
            android.app.TimePickerDialog(this, { _, h, m ->
                onPicked(h * 60 + m)
                render()
                toast(scheduleSummary())
            }, initial / 60, initial % 60, true).show()
        }

        findViewById<MaterialSwitch>(R.id.switchSchedule).apply {
            isChecked = store.scheduleEnabled
            setOnCheckedChangeListener { _, checked ->
                store.scheduleEnabled = checked
                render()
                if (checked) toast(scheduleSummary())
            }
        }
        startButton.setOnClickListener { pick(store.scheduleStart) { store.scheduleStart = it } }
        endButton.setOnClickListener { pick(store.scheduleEnd) { store.scheduleEnd = it } }
        render()
    }

    private fun scheduleSummary(): String {
        fun fmt(minutes: Int) = String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
        val start = store.scheduleStart
        val end = store.scheduleEnd
        return when {
            start == end -> "Activa todo el día"
            start < end -> "Activa de ${fmt(start)} a ${fmt(end)}"
            else -> "Activa de ${fmt(start)} a ${fmt(end)} del día siguiente"
        }
    }

    // ---- Mensajes ----

    private fun renderMessages() {
        listMessages.removeAllViews()
        store.messages.forEachIndexed { index, message ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(this).apply {
                text = "${index + 1}. $message"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Editar"
                setOnClickListener { editMessage(index) }
            })
            row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Borrar"
                setOnClickListener { deleteMessage(index) }
            })
            listMessages.addView(row)
        }
    }

    private fun editMessage(index: Int) {
        val current = store.messages.getOrNull(index) ?: return
        val input = EditText(this).apply {
            setText(current)
            setSelection(current.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
        }
        val container = android.widget.FrameLayout(this).apply {
            setPadding(48, 16, 48, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Editar mensaje ${index + 1}")
            .setView(container)
            .setPositiveButton("Guardar") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    toast("El mensaje no puede quedar vacío")
                    return@setPositiveButton
                }
                store.messages = store.messages.toMutableList().also { it[index] = text }
                renderMessages()
                renderContacts()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun deleteMessage(index: Int) {
        val messages = store.messages
        if (messages.size <= 1) {
            toast("Tiene que quedar al menos un mensaje")
            return
        }
        store.messages = messages.filterIndexed { i, _ -> i != index }
        // Ajusta el mensaje elegido de cada número tras borrar.
        store.contacts = store.contacts.map {
            when {
                it.messageIndex == index -> it.copy(messageIndex = 0)
                it.messageIndex > index -> it.copy(messageIndex = it.messageIndex - 1)
                else -> it
            }
        }
        renderMessages()
        renderContacts()
    }

    // ---- Números ----

    private fun addContact(name: String, number: String): Boolean {
        val cleanNumber = number.trim()
        if (cleanNumber.count { it.isDigit() } < 6) {
            toast("Número no válido")
            return false
        }
        if (store.contacts.any { PhoneUtils.sameNumber(it.number, cleanNumber) }) {
            toast("Ese número ya está en la lista")
            return false
        }
        store.contacts = store.contacts + WatchedContact(name.trim().ifEmpty { cleanNumber }, cleanNumber, 0)
        renderContacts()
        return true
    }

    private fun renderContacts() {
        listContacts.removeAllViews()
        val messages = store.messages
        val contacts = store.contacts
        if (contacts.isEmpty()) {
            listContacts.addView(TextView(this).apply { text = "Todavía no hay números." })
        }
        contacts.forEachIndexed { index, contact ->
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 16, 0, 16)
            }
            block.addView(TextView(this).apply {
                text = "${contact.name}  (${contact.number})"
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            block.addView(Spinner(this).apply {
                adapter = ArrayAdapter(
                    this@MainActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    messages.mapIndexed { i, m -> "${i + 1}. $m" },
                )
                setSelection(contact.messageIndex.coerceIn(0, (messages.size - 1).coerceAtLeast(0)))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val current = store.contacts
                        if (index < current.size && current[index].messageIndex != position) {
                            store.contacts = current.toMutableList().also {
                                it[index] = it[index].copy(messageIndex = position)
                            }
                        }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
            })
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Probar envío"
                setOnClickListener { testSend(index) }
            })
            buttons.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Quitar"
                setOnClickListener {
                    store.contacts = store.contacts.filterIndexed { i, _ -> i != index }
                    renderContacts()
                }
            })
            block.addView(buttons)
            listContacts.addView(block)
        }
    }

    private fun testSend(index: Int) {
        val contact = store.contacts.getOrNull(index) ?: return
        val text = store.messageFor(contact)
        AlertDialog.Builder(this)
            .setTitle("Probar envío")
            .setMessage("Se enviará ahora de verdad este mensaje a ${contact.name} por ${channelsText()}:\n\n$text")
            .setPositiveButton("Enviar") { _, _ ->
                store.log("${contact.name}: envío de prueba")
                if (store.sendSms) SmsSender.send(this, contact.name, contact.number, text)
                if (store.sendWhatsApp) WhatsAppSender.queue(this, contact.name, contact.number, text)
                renderLog()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun channelsText(): String = listOfNotNull(
        "WhatsApp".takeIf { store.sendWhatsApp },
        "SMS".takeIf { store.sendSms },
    ).joinToString(" y ").ifEmpty { "ningún canal (actívalos en la sección 2)" }

    // ---- Registro ----

    private fun renderLog() {
        val lines = store.logLines
        textLog.text = if (lines.isEmpty()) "Sin actividad todavía." else lines.joinToString("\n")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
