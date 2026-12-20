package fr.ho44.hapanel

/** State shared between the service and the activity (same process) and internal broadcast names. */
object Panel {
    /** Requested screen state: while true, the activity keeps the screen on. */
    @Volatile var screenWanted = true

    const val ACTION_APPLY = "fr.ho44.hapanel.APPLY"       // re-apply screen state + brightness
    const val ACTION_RELOAD = "fr.ho44.hapanel.RELOAD"     // reload the WebView
    const val ACTION_RESTART_MQTT = "fr.ho44.hapanel.RESTART_MQTT"
}
