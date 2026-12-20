# HA Panel — Spécification

App Android kiosque pour afficher un dashboard Home Assistant sur une tablette murale, avec l'écran piloté par HA via MQTT.
Elle remplace Fully Kiosk Browser (dont la licence Plus est payante) pour un usage simple et contrôlé.

## Cible

- **Appareil** : Huawei MediaPad M5 lite 10, Android 8.0 (API 26), EMUI 8, non rooté
- **Usage** : tablette fixée au mur, branchée en permanence (la charge est pilotée par HA avec une prise connectée, hors périmètre de l'app)
- **Réseau** : LAN uniquement, broker MQTT déjà utilisé par HA

## Stack

- Kotlin, **Views** (pas de Compose), un seul module `app`
- `minSdk 26`, `targetSdk` = la dernière version stable supportée par l'AGP du projet
- Package : `fr.ho44.hapanel`
- MQTT : **HiveMQ MQTT Client** (`com.hivemq:hivemq-mqtt-client`). Vérifier qu'il est compatible avec minSdk 26 (core library desugaring si nécessaire). En cas de souci, proposer une alternative maintenue. Ne pas utiliser Paho Android Service, qui est abandonné.
- Aucune dépendance superflue

## Fonctionnalités v1

### 1. Affichage du dashboard
- `MainActivity` affiche une `WebView` plein écran en mode immersif sticky (barres système masquées)
- `javaScriptEnabled`, `domStorageEnabled` : indispensables pour que la session HA persiste (token stocké en localStorage)
- L'URL HA est configurable (ex. `http://192.168.x.x:8123/lovelace/tablette`)
- Rechargement automatique sur erreur réseau (backoff) et sur `onRenderProcessGone`
- Navigation retour désactivée, pas de sortie accidentelle de l'app

### 2. Mode kiosque / démarrage
- L'app se déclare comme **launcher** (intent-filter `MAIN` + `HOME` + `DEFAULT`) pour démarrer au boot et revenir sur le bouton Home
- Receiver `BOOT_COMPLETED` pour démarrer le service MQTT

### 3. Contrôle de l'écran
- **Allumage** :
  - API 26 : flags fenêtre `FLAG_TURN_SCREEN_ON | FLAG_SHOW_WHEN_LOCKED` (car `setTurnScreenOn`/`setShowWhenLocked` n'existent qu'à partir de l'API 27, donc check de version)
  - plus un `WakeLock` bref avec `ACQUIRE_CAUSES_WAKEUP` pour réveiller l'écran depuis le service
  - puis `FLAG_KEEP_SCREEN_ON` sur l'activité tant que l'état demandé est ON
- **Extinction** : retirer `FLAG_KEEP_SCREEN_ON` puis `DevicePolicyManager.lockNow()`
  - nécessite un `DeviceAdminReceiver` (policy `force-lock`) et un écran guidant l'activation des droits admin
- **État réel** : `PowerManager.isInteractive`, plus un receiver `ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF` pour publier l'état même si l'écran change hors MQTT
- Prérequis côté tablette, à documenter dans l'écran de config : verrouillage de l'écran réglé sur « Aucun »

### 4. MQTT + HA Discovery
- Le **service au premier plan** (notification persistante discrète) maintient la connexion MQTT
  - reconnexion automatique
  - `foregroundServiceType="specialUse"` déclaré pour les targetSdk récents
- `node_id` = `hapanel_<device_id>`, où `device_id` est configurable (défaut : `tablette`)
- **Availability** : `hapanel/<device_id>/status`, `online`/`offline` retained, avec `offline` en LWT
- Entités publiées en discovery (`homeassistant/<component>/<node_id>/<object>/config`, retained), toutes rattachées à un même bloc `device` (nom, modèle, fabricant, `sw_version` = versionName) :

| Entité | Composant | Topics | Détails |
|---|---|---|---|
| Écran | `switch` | state `hapanel/<id>/screen/state`, cmd `hapanel/<id>/screen/set` | payload `ON`/`OFF` |
| Batterie | `sensor` | `hapanel/<id>/battery/level` | `device_class: battery`, `unit: %`, `state_class: measurement` |
| En charge | `binary_sensor` | `hapanel/<id>/battery/charging` | `device_class: battery_charging` |
| Luminosité | `number` | state/cmd `hapanel/<id>/brightness/...` | 0–255, appliquée via `window.attributes.screenBrightness` (pas de permission système) |
| Recharger | `button` | cmd `hapanel/<id>/reload` | recharge la WebView |

- Batterie : écouter `ACTION_BATTERY_CHANGED` (sticky) et publier uniquement sur changement, en retained
- Republier toutes les configs de discovery à chaque connexion, et quand HA publie `online` sur `homeassistant/status`

### 5. Configuration
- Écran de réglages accessible par un **geste caché** (glissement de gauche à droite à deux doigts ; un glissement à un doigt reste transmis à la page), et automatiquement au premier lancement si la config est incomplète
- Champs : URL HA, hôte/port/user/mot de passe MQTT, `device_id`
- Stockage dans `SharedPreferences`
- Boutons d'aide :
  - activer les droits admin de l'appareil
  - demander l'exemption d'optimisation batterie (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
  - ouvrir les réglages EMUI de gestion des applis

## Robustesse (EMUI)
- EMUI tue agressivement les apps en arrière-plan, d'où le service au premier plan et l'exemption batterie
- Documenter dans le README l'étape manuelle : Paramètres → Batterie → Lancement d'applis → HA Panel → gestion manuelle, tout activé
- La WebView système doit être à jour (Android System WebView via le Play Store) : afficher sa version dans l'écran de config

## Hors périmètre v1
- Pilotage de la charge (géré dans HA : prise connectée + capteur batterie, coupure à 80 %, relance à 30 %)
- Détection de mouvement par la caméra (on utilise un capteur de présence Zigbee existant)
- TLS MQTT, multi-dashboards, mises à jour OTA

## Critères d'acceptation
1. Après un reboot, la tablette démarre sur le dashboard sans intervention.
2. L'appareil « HA Panel » apparaît dans HA avec ses 5 entités, et `offline` est signalé en moins de 1 min si l'app est tuée.
3. `switch.turn_off` éteint l'écran en moins de 2 s. `switch.turn_on` le rallume directement sur le dashboard, sans écran de verrouillage.
4. L'état du switch reste juste si l'écran s'éteint ou s'allume par le bouton physique.
5. Le niveau de batterie remonte à chaque variation.
6. La session HA survit à un reboot (pas de re-login).
7. Après une coupure Wi-Fi ou un redémarrage du broker, MQTT et la WebView se reconnectent seuls.

## Exemple d'usage côté HA

```yaml
alias: Tablette - écran sur présence
mode: restart
triggers:
  - trigger: state
    entity_id: binary_sensor.presence_entree
    to: "on"
    id: "on"
  - trigger: state
    entity_id: binary_sensor.presence_entree
    to: "off"
    for: "00:02:00"
    id: "off"
actions:
  - action: "switch.turn_{{ trigger.id }}"
    target:
      entity_id: switch.hapanel_tablette_ecran
```

## Méthode de travail
- Avancer par étapes testables :
  1. WebView kiosque
  2. Contrôle écran + device admin
  3. Service MQTT + discovery
  4. Écran de config
  5. Robustesse
- À chaque étape : compilation OK, puis test sur la tablette via `adb`
- Pas de code mort ni d'abstraction prématurée : app mono-activité, un service, un receiver admin, un receiver boot
