package fr.ho44.hapanel

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var url: EditText
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var deviceId: EditText
    private lateinit var status: TextView

    private val admin by lazy { ComponentName(this, AdminReceiver::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        url = field(col, "Home Assistant URL (http://192.168.x.x:8123/lovelace/tablet)", prefs.url, InputType.TYPE_TEXT_VARIATION_URI)
        host = field(col, "MQTT host", prefs.mqttHost, InputType.TYPE_TEXT_VARIATION_URI)
        port = field(col, "MQTT port", prefs.mqttPort.toString(), InputType.TYPE_CLASS_NUMBER)
        user = field(col, "MQTT user", prefs.mqttUser, InputType.TYPE_CLASS_TEXT)
        // The saved password is never shown again: empty field, left empty = unchanged.
        password = field(col,
            if (prefs.mqttPassword.isBlank()) "MQTT password" else "MQTT password (saved, empty = unchanged)",
            "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        deviceId = field(col, "Device identifier (device_id)", prefs.deviceId, InputType.TYPE_CLASS_TEXT)

        col.addView(button("Save") { save() })
        col.addView(button("Enable device admin rights (screen off)") {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin))
        })
        col.addView(button("Exempt from battery optimization") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        })
        col.addView(button("EMUI settings: app launch") { openEmuiAppLaunch() })

        status = TextView(this).apply { setPadding(0, pad, 0, 0) }
        col.addView(status)
        col.addView(TextView(this).apply {
            text = "Tablet prerequisites: screen lock set to \"None\" " +
                "(Settings → Security → Screen lock). " +
                "Settings → Battery → App launch → HA Panel → manage manually, enable everything."
            setPadding(0, pad, 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val webView = WebView.getCurrentWebViewPackage()
        status.text = "Device admin: ${if (dpm.isAdminActive(admin)) "active" else "NOT active"}\n" +
            "Battery exemption: ${if (pm.isIgnoringBatteryOptimizations(packageName)) "yes" else "NO"}\n" +
            "System WebView: ${webView?.packageName ?: "?"} ${webView?.versionName ?: ""}"
    }

    private fun save() {
        prefs.url = url.text.toString().trim()
        prefs.mqttHost = host.text.toString().trim()
        prefs.mqttPort = port.text.toString().toIntOrNull() ?: 1883
        prefs.mqttUser = user.text.toString().trim()
        if (password.text.isNotEmpty()) prefs.mqttPassword = password.text.toString()
        prefs.deviceId = deviceId.text.toString().trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (!prefs.isComplete) {
            Toast.makeText(this, "URL, MQTT host and device_id are required, as is the password when an MQTT user is set", Toast.LENGTH_LONG).show()
            return
        }
        // The service re-reads the config and reconnects.
        startForegroundService(Intent(this, PanelService::class.java).setAction(Panel.ACTION_RESTART_MQTT))
        finish()
    }

    private fun openEmuiAppLaunch() {
        val candidates = listOf(
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        )
        for (c in candidates) {
            try {
                startActivity(Intent().setComponent(c))
                return
            } catch (_: Exception) {
            }
        }
        startActivity(Intent(Settings.ACTION_APPLICATION_SETTINGS))
    }

    private fun field(parent: LinearLayout, hint: String, value: String, type: Int): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            setText(value)
            inputType = type
            setSingleLine()
        }
        parent.addView(e, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return e
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }
}
