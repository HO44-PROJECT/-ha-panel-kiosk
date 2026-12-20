package fr.ho44.hapanel

/** État partagé entre le service et l'activité (même processus) et noms des broadcasts internes. */
object Panel {
    /** État d'écran demandé : tant qu'il vaut true, l'activité garde l'écran allumé. */
    @Volatile var screenWanted = true

    const val ACTION_APPLY = "fr.ho44.hapanel.APPLY"       // réapplique écran + luminosité
    const val ACTION_RELOAD = "fr.ho44.hapanel.RELOAD"     // recharge la WebView
    const val ACTION_RESTART_MQTT = "fr.ho44.hapanel.RESTART_MQTT"
}
