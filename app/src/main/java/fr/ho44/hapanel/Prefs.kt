package fr.ho44.hapanel

import android.content.Context

/** Configuration persistée (SharedPreferences). */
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
        get() = sp.getString("deviceId", "tablette") ?: "tablette"
        set(v) = sp.edit().putString("deviceId", v).apply()
    /** Luminosité 0–255. */
    var brightness: Int
        get() = sp.getInt("brightness", 255)
        set(v) = sp.edit().putInt("brightness", v).apply()

    /** Un utilisateur MQTT sans mot de passe = config incomplète : pas de connexion tant qu'il manque. */
    val isComplete: Boolean get() = url.isNotBlank() && mqttHost.isNotBlank() && deviceId.isNotBlank() &&
        (mqttUser.isBlank() || mqttPassword.isNotBlank())
}
