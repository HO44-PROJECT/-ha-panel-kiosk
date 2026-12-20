package fr.ho44.hapanel

import android.content.Context

/** Persisted configuration (SharedPreferences). */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("hapanel", Context.MODE_PRIVATE)

    var url: String
        get() = sp.getString("url", "") ?: ""
        set(v) = sp.edit().putString("url", v).apply()
    var mqttHost: String
        get() = sp.getString("mqttHost", "") ?: ""
        set(v) = sp.edit().putString("mqttHost", v).apply()
    var mqttPort: Int
        get() = sp.getInt("mqttPort", 1883)
        set(v) = sp.edit().putInt("mqttPort", v).apply()
    var mqttUser: String
        get() = sp.getString("mqttUser", "") ?: ""
        set(v) = sp.edit().putString("mqttUser", v).apply()
    var mqttPassword: String
        get() = sp.getString("mqttPassword", "") ?: ""
        set(v) = sp.edit().putString("mqttPassword", v).apply()
    var deviceId: String
        get() = sp.getString("deviceId", "tablet") ?: "tablet"
        set(v) = sp.edit().putString("deviceId", v).apply()
    /** Brightness 0–255. */
    var brightness: Int
        get() = sp.getInt("brightness", 255)
        set(v) = sp.edit().putInt("brightness", v).apply()

    /** An MQTT user without a password means an incomplete config: no connection until it is set. */
    val isComplete: Boolean get() = url.isNotBlank() && mqttHost.isNotBlank() && deviceId.isNotBlank() &&
        (mqttUser.isBlank() || mqttPassword.isNotBlank())
}
