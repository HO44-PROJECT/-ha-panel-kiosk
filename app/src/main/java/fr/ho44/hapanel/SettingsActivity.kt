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

        url = field(col, "URL Home Assistant (http://192.168.x.x:8123/lovelace/tablette)", prefs.url, InputType.TYPE_TEXT_VARIATION_URI)
        host = field(col, "Hôte MQTT", prefs.mqttHost, InputType.TYPE_TEXT_VARIATION_URI)
        port = field(col, "Port MQTT", prefs.mqttPort.toString(), InputType.TYPE_CLASS_NUMBER)
        user = field(col, "Utilisateur MQTT", prefs.mqttUser, InputType.TYPE_CLASS_TEXT)
        // Le mot de passe enregistré n'est jamais réaffiché : champ vide, laissé vide = inchangé.
        password = field(col,
            if (prefs.mqttPassword.isBlank()) "Mot de passe MQTT" else "Mot de passe MQTT (enregistré, vide = inchangé)",
            "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        deviceId = field(col, "Identifiant de l'appareil (device_id)", prefs.deviceId, InputType.TYPE_CLASS_TEXT)

        col.addView(button("Enregistrer") { save() })
        col.addView(button("Activer les droits administrateur (extinction de l'écran)") {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin))
        })
        col.addView(button("Exempter de l'optimisation batterie") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        })
        col.addView(button("Réglages EMUI : lancement des applis") { openEmuiAppLaunch() })

        status = TextView(this).apply { setPadding(0, pad, 0, 0) }
        col.addView(status)
        col.addView(TextView(this).apply {
            text = "Prérequis tablette : verrouillage de l'écran réglé sur « Aucun » " +
                "(Paramètres → Sécurité → Verrouillage de l'écran). " +
                "Paramètres → Batterie → Lancement d'applis → HA Panel → gestion manuelle, tout activé."
            setPadding(0, pad, 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val webView = WebView.getCurrentWebViewPackage()
        status.text = "Droits admin : ${if (dpm.isAdminActive(admin)) "actifs" else "NON actifs"}\n" +
            "Exemption batterie : ${if (pm.isIgnoringBatteryOptimizations(packageName)) "oui" else "NON"}\n" +
            "WebView système : ${webView?.packageName ?: "?"} ${webView?.versionName ?: ""}"
    }

    private fun save() {
        prefs.url = url.text.toString().trim()
        prefs.mqttHost = host.text.toString().trim()
        prefs.mqttPort = port.text.toString().toIntOrNull() ?: 1883
        prefs.mqttUser = user.text.toString().trim()
        if (password.text.isNotEmpty()) prefs.mqttPassword = password.text.toString()
        prefs.deviceId = deviceId.text.toString().trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (!prefs.isComplete) {
            Toast.makeText(this, "URL, hôte MQTT et device_id sont obligatoires, ainsi que le mot de passe si un utilisateur MQTT est défini", Toast.LENGTH_LONG).show()
            return
        }
        // Le service relit la config et se reconnecte.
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
