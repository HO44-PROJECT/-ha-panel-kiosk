package fr.ho44.hapanel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.hivemq.client.mqtt.MqttGlobalPublishFilter
import com.hivemq.client.mqtt.lifecycle.MqttDisconnectSource
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient
import com.hivemq.client.mqtt.mqtt3.Mqtt3Client
import org.json.JSONObject

/** Foreground service: keeps the MQTT connection and drives the screen. Everything runs on the main thread. */
class PanelService : Service() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    // MQTT publishes: a dedicated thread, because publish() can block the caller.
    private val ioThread = HandlerThread("hapanel-mqtt-publish").apply { start() }
    private val ioHandler = Handler(ioThread.looper)
    private var client: Mqtt3AsyncClient? = null
    // Keeps the CPU awake with the screen off, otherwise keepalives are missed and the broker drops us.
    private var wakeLock: PowerManager.WakeLock? = null

    private var id = ""
    private val node get() = "hapanel_$id"
    private fun topic(path: String) = "hapanel/$id/$path"

    // Last published values (publish on change only).
    private var lastScreen: String? = null
    private var lastLevel = -1
    private var lastCharging: String? = null
    private var level = -1
    private var charging = "OFF"
    private var publishedIcon: String? = null

    /** Battery icon like the HA app: mdi:battery-charging-XX when charging, mdi:battery-XX otherwise. */
    private fun batteryIcon(): String {
        if (level < 0) return "mdi:battery-unknown"
        val b = ((level + 5) / 10 * 10).coerceIn(0, 100)
        return if (charging == "ON") {
            if (b == 0) "mdi:battery-charging-outline" else "mdi:battery-charging-$b"
        } else when (b) {
            0 -> "mdi:battery-outline"
            100 -> "mdi:battery"
            else -> "mdi:battery-$b"
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    charging = if (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL) "ON" else "OFF"
                    publishStates(force = false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    // Whatever woke the screen, keep it on.
                    Panel.screenWanted = true
                    broadcast(Panel.ACTION_APPLY)
                    publishStates(force = false)
                }
                Intent.ACTION_SCREEN_OFF -> publishStates(force = false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        val channel = NotificationChannel(CHANNEL, "Home Assistant connection", NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("HA Panel")
            .setSmallIcon(applicationInfo.icon)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hapanel:mqtt").apply { acquire() }
        registerReceiver(stateReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val restart = intent?.action == Panel.ACTION_RESTART_MQTT
        if (prefs.isComplete && (restart || client == null)) connect()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterReceiver(stateReceiver)
        disconnect()
        wakeLock?.let { if (it.isHeld) it.release() }
        ioThread.quitSafely()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- connection

    private fun connect() {
        disconnect()
        id = prefs.deviceId
        Log.i(TAG, "connect() -> ${prefs.mqttHost}:${prefs.mqttPort} user='${prefs.mqttUser}' id=$node")
        lastScreen = null; lastLevel = -1; lastCharging = null

        // Credentials are read from Prefs on every (re)connection: each attempt rebuilds the client.
        val user = prefs.mqttUser
        val password = prefs.mqttPassword
        val builder = Mqtt3Client.builder()
            .identifier(node)
            .serverHost(prefs.mqttHost)
            .serverPort(prefs.mqttPort)
        if (user.isNotBlank()) {
            builder.simpleAuth().username(user).password(password.toByteArray()).applySimpleAuth()
        }
        lateinit var c: Mqtt3AsyncClient
        c = builder
            .addConnectedListener { handler.post { if (client === c) onConnected() } }
            .addDisconnectedListener { ctx ->
                Log.w(TAG, "Disconnected (${ctx.source}): ${ctx.cause}")
                // No library auto-reconnect: rebuild the client so credentials are re-read and re-sent.
                if (ctx.source != MqttDisconnectSource.USER) {
                    handler.postDelayed({ if (client === c) connect() }, 10_000)
                }
            }
            .buildAsync()
        client = c

        c.publishes(MqttGlobalPublishFilter.ALL) { msg ->
            val payload = String(msg.payloadAsBytes)
            handler.post { onMessage(msg.topic.toString(), payload) }
        }

        Log.i(TAG, "client built, sending CONNECT")
        val connect = c.connectWith().keepAlive(30)
        if (prefs.mqttUser.isNotBlank()) {
            connect.simpleAuth().username(prefs.mqttUser).password(prefs.mqttPassword.toByteArray()).applySimpleAuth()
        }
        connect.willPublish().topic(topic("status")).payload("offline".toByteArray())
            .qos(MqttQos.AT_LEAST_ONCE).retain(true).applyWillPublish()
            .send()
            .whenComplete { _, error ->
                // Automatic reconnect does not cover a first failure: retry ourselves.
                if (error != null) {
                    Log.w(TAG, "MQTT connection failed: $error")
                    handler.postDelayed({ if (client === c) connect() }, 10_000)
                } else {
                    Log.i(TAG, "MQTT connected")
                }
            }
    }

    private fun disconnect() {
        val c = client ?: return
        client = null
        val status = topic("status")
        ioHandler.post {
            if (c.state.isConnected) {
                c.publishWith().topic(status).payload("offline".toByteArray())
                    .qos(MqttQos.AT_LEAST_ONCE).retain(true).send()
                    .whenComplete { _, _ -> c.disconnect() }
            } else {
                c.disconnect()
            }
        }
    }

    private fun onConnected() {
        Log.i(TAG, "onConnected: discovery + states")
        listOf(topic("screen/set"), topic("brightness/set"), topic("reload"), "homeassistant/status")
            .forEach { client?.subscribeWith()?.topicFilter(it)?.qos(MqttQos.AT_LEAST_ONCE)?.send() }
        publishDiscovery()
        publish(topic("status"), "online")
        publishStates(force = true)
    }

    private fun onMessage(topic: String, payload: String) {
        when (topic) {
            topic("screen/set") -> if (payload == "ON") screenOn() else if (payload == "OFF") screenOff()
            topic("brightness/set") -> payload.trim().toFloatOrNull()?.let {
                prefs.brightness = it.toInt().coerceIn(0, 255)
                broadcast(Panel.ACTION_APPLY)
                publish(topic("brightness/state"), prefs.brightness.toString())
            }
            topic("reload") -> broadcast(Panel.ACTION_RELOAD)
            "homeassistant/status" -> if (payload == "online") {
                publishDiscovery()
                publishStates(force = true)
            }
        }
    }

    // ---------------------------------------------------------------- screen

    @Suppress("DEPRECATION")
    private fun screenOn() {
        Panel.screenWanted = true
        val pm = getSystemService(PowerManager::class.java)
        pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "hapanel:wake")
            .acquire(3_000)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        broadcast(Panel.ACTION_APPLY)
        publishStates(force = false)
    }

    private fun screenOff() {
        Panel.screenWanted = false
        broadcast(Panel.ACTION_APPLY) // the activity clears FLAG_KEEP_SCREEN_ON
        handler.postDelayed({
            val dpm = getSystemService(DevicePolicyManager::class.java)
            if (dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))) dpm.lockNow()
        }, 150)
    }

    // ---------------------------------------------------------------- publishing

    private fun publishStates(force: Boolean) {
        val screen = if (getSystemService(PowerManager::class.java).isInteractive) "ON" else "OFF"
        if (force || screen != lastScreen) { lastScreen = screen; publish(topic("screen/state"), screen) }
        if (level >= 0 && (force || level != lastLevel)) { lastLevel = level; publish(topic("battery/level"), level.toString()) }
        if (force || charging != lastCharging) { lastCharging = charging; publish(topic("battery/charging"), charging) }
        if (force) publish(topic("brightness/state"), prefs.brightness.toString())
        // The icon only exists in the discovery config: republish it when the icon changes.
        if (!force && client?.state?.isConnected == true && batteryIcon() != publishedIcon) publishDiscovery()
    }

    private fun publishDiscovery() {
        val device = JSONObject()
            .put("identifiers", org.json.JSONArray().put(node))
            .put("name", "HA Panel")
            .put("model", Build.MODEL)
            .put("manufacturer", Build.MANUFACTURER)
            .put("sw_version", packageManager.getPackageInfo(packageName, 0).versionName)

        fun entity(component: String, obj: String, name: String, extra: JSONObject.() -> Unit) {
            val config = JSONObject()
                .put("name", name)
                .put("unique_id", "${node}_$obj")
                .put("default_entity_id", "$component.${node}_$obj")
                .put("has_entity_name", true)
                .put("availability_topic", topic("status"))
                .put("device", device)
                .apply(extra)
            publish("homeassistant/$component/$node/$obj/config", config.toString())
        }

        entity("switch", "ecran", "Screen") {
            put("state_topic", topic("screen/state")).put("command_topic", topic("screen/set"))
            put("icon", "mdi:tablet")
        }
        entity("sensor", "batterie", "Battery") {
            put("state_topic", topic("battery/level")).put("device_class", "battery")
            put("unit_of_measurement", "%").put("state_class", "measurement")
            batteryIcon().also { publishedIcon = it; put("icon", it) }
        }
        entity("binary_sensor", "en_charge", "Charging") {
            put("state_topic", topic("battery/charging")).put("device_class", "battery_charging")
        }
        entity("number", "luminosite", "Brightness") {
            put("state_topic", topic("brightness/state")).put("command_topic", topic("brightness/set"))
            put("min", 0).put("max", 255).put("step", 1).put("icon", "mdi:brightness-6")
        }
        entity("button", "recharger", "Reload") {
            put("command_topic", topic("reload")).put("device_class", "restart")
        }
    }

    private fun publish(topic: String, payload: String) {
        val c = client ?: return
        if (!c.state.isConnected) return // the full state is republished on every connection
        ioHandler.post {
            c.publishWith().topic(topic).payload(payload.toByteArray())
                .qos(MqttQos.AT_LEAST_ONCE).retain(true).send()
        }
    }

    private fun broadcast(action: String) = sendBroadcast(Intent(action).setPackage(packageName))

    private companion object {
        const val CHANNEL = "mqtt"
        const val TAG = "HAPanel"
    }
}
