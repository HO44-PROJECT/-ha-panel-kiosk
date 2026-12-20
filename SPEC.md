# HA Panel — Specification

Android kiosk app that shows a Home Assistant dashboard on a wall-mounted tablet, with the screen driven by HA over MQTT.
It replaces Fully Kiosk Browser (whose Plus license is paid) for a simple, controlled use.

## Target

- **Device**: Huawei MediaPad M5 lite 10, Android 8.0 (API 26), EMUI 8, not rooted
- **Use**: tablet fixed to a wall, permanently plugged in (charging is handled by HA with a smart plug, out of the app's scope)
- **Network**: LAN only, using the MQTT broker already used by HA

## Stack

- Kotlin, **Views** (no Compose), a single `app` module
- `minSdk 26`, `targetSdk` = the latest stable version supported by the project's AGP
- Package: `fr.ho44.hapanel`
- MQTT: **HiveMQ MQTT Client** (`com.hivemq:hivemq-mqtt-client`). Do not use Paho Android Service, which is abandoned.
- No unnecessary dependency

## v1 features

### 1. Dashboard display
- `MainActivity` shows a fullscreen `WebView` in sticky immersive mode (system bars hidden)
- `javaScriptEnabled`, `domStorageEnabled`: required for the HA session to persist (token stored in localStorage)
- The HA URL is configurable (e.g. `http://192.168.x.x:8123/lovelace/tablet`)
- Automatic reload on network error (backoff) and on `onRenderProcessGone`
- Back navigates the page history and never leaves the app

### 2. Kiosk mode / startup
- The app declares itself as a **launcher** (`MAIN` + `HOME` + `DEFAULT` intent filter, plus `LAUNCHER` so it can be reopened) to start at boot and come back on the Home button
- A `BOOT_COMPLETED` receiver starts the MQTT service

### 3. Screen control
- **Turn on**:
  - API 26: window flags `FLAG_TURN_SCREEN_ON | FLAG_SHOW_WHEN_LOCKED` (`setTurnScreenOn`/`setShowWhenLocked` only exist from API 27, hence a version check)
  - plus a short `WakeLock` with `ACQUIRE_CAUSES_WAKEUP` to wake the screen from the service
  - then `FLAG_KEEP_SCREEN_ON` on the activity while the requested state is ON
- **Turn off**: clear `FLAG_KEEP_SCREEN_ON` then `DevicePolicyManager.lockNow()`
  - requires a `DeviceAdminReceiver` (`force-lock` policy) and a screen guiding the admin rights activation
- **Actual state**: `PowerManager.isInteractive`, plus an `ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF` receiver so the state is published even when the screen changes outside MQTT
- Tablet prerequisite, documented in the settings screen: screen lock set to "None"

### 4. MQTT + HA Discovery
- The **foreground service** (discreet persistent notification) keeps the MQTT connection
  - automatic reconnection
  - `foregroundServiceType="specialUse"` declared for recent targetSdk
- `node_id` = `hapanel_<device_id>`, where `device_id` is configurable (default: `tablet`)
- **Availability**: `hapanel/<device_id>/status`, `online`/`offline` retained, with `offline` as last will
- Entities published through discovery (`homeassistant/<component>/<node_id>/<object>/config`, retained), all attached to one `device` block (name, model, manufacturer, `sw_version` = versionName):

| Entity | Component | Topics | Details |
|---|---|---|---|
| Screen | `switch` | state `hapanel/<id>/screen/state`, cmd `hapanel/<id>/screen/set` | payload `ON`/`OFF` |
| Battery | `sensor` | `hapanel/<id>/battery/level` | `device_class: battery`, `unit: %`, `state_class: measurement`, dynamic `icon` (`mdi:battery-charging-XX` / `mdi:battery-XX`) |
| Charging | `binary_sensor` | `hapanel/<id>/battery/charging` | `device_class: battery_charging` |
| Brightness | `number` | state/cmd `hapanel/<id>/brightness/...` | 0–255, applied through `window.attributes.screenBrightness` (no system permission) |
| Reload | `button` | cmd `hapanel/<id>/reload` | reloads the WebView |

- Object ids (and so entity ids) are `ecran`, `batterie`, `en_charge`, `luminosite`, `recharger`; they are kept as is for compatibility with existing installs
- Battery: listen to `ACTION_BATTERY_CHANGED` (sticky) and publish on change only, retained
- Republish all discovery configs on every connection, when HA publishes `online` on `homeassistant/status`, and when the battery icon changes

### 5. Configuration
- Settings screen opened by a **hidden gesture** (two-finger swipe from left to right; a one-finger swipe is still passed to the page), and automatically on first launch when the config is incomplete
- Fields: HA URL, MQTT host/port/user/password, `device_id`
- The saved password is never displayed again (empty field = unchanged)
- Stored in `SharedPreferences`
- Helper buttons:
  - enable the device admin rights
  - request the battery optimization exemption (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
  - open the EMUI app launch settings

## Robustness (EMUI)
- EMUI aggressively kills background apps, hence the foreground service and the battery exemption
- The manual step is documented in the README: Settings → Battery → App launch → HA Panel → manage manually, everything enabled
- The system WebView must be up to date (Android System WebView through the Play Store): its version is shown in the settings screen

## Out of scope for v1
- Charge control (handled in HA: smart plug + battery sensor, cut at 80 %, restart at 30 %)
- Motion detection through the camera (an existing Zigbee presence sensor is used)
- MQTT TLS, multiple dashboards, OTA updates

## Acceptance criteria
1. After a reboot, the tablet starts on the dashboard without intervention.
2. The "HA Panel" device appears in HA with its 5 entities, and `offline` is reported within 1 min if the app is killed.
3. `switch.turn_off` turns the screen off in under 2 s. `switch.turn_on` turns it back on directly on the dashboard, without a lock screen.
4. The switch state stays correct when the screen turns off or on through the physical button.
5. The battery level is reported on every change.
6. The HA session survives a reboot (no new login).
7. After a Wi-Fi outage or a broker restart, MQTT and the WebView reconnect on their own.

## HA usage example

```yaml
alias: Tablet - screen on presence
mode: restart
triggers:
  - trigger: state
    entity_id: binary_sensor.entrance_presence
    to: "on"
    id: "on"
  - trigger: state
    entity_id: binary_sensor.entrance_presence
    to: "off"
    for: "00:02:00"
    id: "off"
actions:
  - action: "switch.turn_{{ trigger.id }}"
    target:
      entity_id: switch.hapanel_tablet_ecran
```

## Working method
- Move forward in testable steps:
  1. Kiosk WebView
  2. Screen control + device admin
  3. MQTT service + discovery
  4. Settings screen
  5. Robustness
- At each step: build OK, then test on the tablet through `adb`
- No dead code or premature abstraction: single activity, one service, one admin receiver, one boot receiver
