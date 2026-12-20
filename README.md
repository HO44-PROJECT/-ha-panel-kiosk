# HA Panel

Android kiosk app: shows a Home Assistant dashboard fullscreen and lets HA control the screen over MQTT (HA Discovery).
Built for a Huawei MediaPad M5 lite 10 (Android 8.0 / API 26, EMUI 8, not rooted), but it should work on any Android 8.0+ tablet.

## Features

- Fullscreen immersive WebView on any Home Assistant URL (the login session persists)
- Screen on/off driven by HA (screen off uses device admin `lockNow`)
- Entities created through MQTT Discovery: screen switch, battery level (with a dynamic icon), charging state, brightness, reload button
- Foreground service with automatic MQTT reconnection and last-will availability
- Starts at boot and can act as the home app
- Hidden settings screen: swipe left to right with two fingers

## Build and install

```
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n fr.ho44.hapanel/.MainActivity
```

A signed release APK can be downloaded from the GitHub Releases page; build one yourself with `./gradlew assembleRelease`.

## First setup on the tablet

1. The settings screen opens on first launch: HA URL, MQTT host/port/user/password, device_id (default `tablet`).
   Afterwards, open it with a two-finger swipe from left to right.
2. "Enable device admin rights" button: required to turn the screen off (`lockNow`).
3. "Exempt from battery optimization" button: accept.
4. **Settings → Security → Screen lock → None**, otherwise waking the screen shows the lock screen.
5. **EMUI**: Settings → Battery → App launch → HA Panel → *manage manually*, enable everything
   (auto-launch, secondary launch, run in background). Without this EMUI kills the service.
6. Optional: set HA Panel as the home app (Home button → "Always").
7. Keep *Android System WebView* up to date through the Play Store (its version is shown in the settings).

## Home Assistant entities

Node `hapanel_<device_id>`, availability topic `hapanel/<id>/status` (last will `offline`).
Screen (switch), Battery (sensor), Charging (binary_sensor), Brightness (number 0–255), Reload (button).
Entity IDs keep the original object ids, e.g. `switch.hapanel_tablet_ecran`, `sensor.hapanel_tablet_batterie`,
`binary_sensor.hapanel_tablet_en_charge`, `number.hapanel_tablet_luminosite`, `button.hapanel_tablet_recharger`.

## License

MIT, see [LICENSE](LICENSE).
