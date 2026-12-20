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
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshStatus() }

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
            permissionLauncher.launch(requiredPermissions)
        }
        findViewById<Button>(R.id.buttonAccessibility).setOnClickListener { openAccessibilitySettings() }
        findViewById<Button>(R.id.buttonBattery).setOnClickListener { requestIgnoreBattery() }

        // Ajustes de cuándo enviar
        radioTrigger.check(if (store.triggerMode == TriggerMode.RINGS) R.id.radioRings else R.id.radioSeconds)
        radioTrigger.setOnCheckedChangeListener { _, _ -> updateTriggerVisibility() }
        editRings.setText(store.rings.toString())
        editSecondsPerRing.setText(store.secondsPerRing.toString())
        editSeconds.setText(store.seconds.toString())
        editCountryCode.setText(store.countryCode)
        switchBusiness.isChecked = store.useBusiness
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
    }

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
            appendLine("${mark(permissionsOk)} Permisos de llamadas y notificaciones")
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

    private fun openAccessibilitySettings() {
        AlertDialog.Builder(this)
            .setTitle("Activar accesibilidad")
            .setMessage(
                "En la siguiente pantalla busca \"${getString(R.string.accessibility_label)}\" y actívalo.\n\n" +
                    "Si aparece como \"Ajuste restringido\" o no te deja activarlo: ve a Ajustes > Aplicaciones > " +
                    "${getString(R.string.app_name)}, pulsa el menú ⋮ de arriba a la derecha y elige " +
                    "\"Permitir ajustes restringidos\". Después vuelve a intentarlo."
            )
            .setPositiveButton("Abrir ajustes") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton("Info de la app") { _, _ ->
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
            .show()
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
            .setMessage("Se enviará ahora de verdad este WhatsApp a ${contact.name}:\n\n$text")
            .setPositiveButton("Enviar") { _, _ ->
                store.log("${contact.name}: envío de prueba")
                WhatsAppSender.queue(this, contact.name, contact.number, text)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---- Registro ----

    private fun renderLog() {
        val lines = store.logLines
        textLog.text = if (lines.isEmpty()) "Sin actividad todavía." else lines.joinToString("\n")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
