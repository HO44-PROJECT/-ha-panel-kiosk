# HA Panel

App Android kiosque : affiche un dashboard Home Assistant plein écran et laisse HA piloter l'écran via MQTT (HA Discovery).
Cible : Huawei MediaPad M5 lite 10, Android 8.0 (API 26), EMUI 8, non rootée.

## Build et installation

```
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n fr.ho44.hapanel/.MainActivity
```

## Première configuration sur la tablette

1. Au premier lancement l'écran de réglages s'ouvre : URL HA, hôte/port/user/mot de passe MQTT, device_id (défaut `tablette`).
   Ensuite : glissement de gauche à droite à deux doigts.
2. Bouton « droits administrateur » : requis pour éteindre l'écran (`lockNow`).
3. Bouton « exemption batterie » : accepter.
4. **Paramètres → Sécurité → Verrouillage de l'écran → Aucun** (sinon le réveil affiche le verrouillage).
5. **EMUI** : Paramètres → Batterie → Lancement d'applis → HA Panel → *gestion manuelle*, tout activer
   (lancement automatique, lancement secondaire, exécution en arrière-plan). Sans cela EMUI tue le service.
6. Définir HA Panel comme application d'accueil (bouton Home → « Toujours »).
7. Garder *Android System WebView* à jour via le Play Store (version affichée dans les réglages).

## Entités HA

Node `hapanel_<device_id>`, disponibilité `hapanel/<id>/status` (LWT `offline`).
Écran (switch), Batterie (sensor), En charge (binary_sensor), Luminosité (number 0–255), Recharger (button).
Exemple : `switch.hapanel_tablette_ecran`.
