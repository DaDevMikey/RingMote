# RingMote

RingMote turns Samsung Galaxy Ring gestures into phone, media, presentation, or automation actions. It uses the ring’s existing Bluetooth bond. The Android package name is `io.github.dadevmikey.ringmote`.

## Get started

RingMote uses its own Android package. If you have an earlier development build, stop its listening session before starting RingMote. Select your already bonded ring during RingMote setup.

1. Pair the ring in Galaxy Wearable, open RingMote, allow Bluetooth access, and select the bonded ring to open Home. To choose a ring later, open **Settings → Galaxy Ring → Choose ring**.
2. Select an action mode on Home. Map **One double-pinch** and **Two double-pinches** on Home for Phone Controls, or in Settings for the other modes. Turn on gesture listening from Home.
3. Touch your thumb and finger together twice for one double-pinch. For the second action, do two distinct double-pinches, with a release between them, within the pairing window. Use **Training** to see how many gestures the ring reported and the measured gap.
4. Stop listening from Home, its notification, or the RingMote Quick Settings tile. On Android 13 and later, **Settings → Quick Settings → Add Quick Settings tile** opens Android’s pinning prompt.

## Actions

| Mode | Actions |
| --- | --- |
| Phone Controls | Toggle the flashlight, ring the phone, start or cancel a preset timer, raise or lower media volume, or toggle media mute. |
| Media Control | Play/pause, next track, and previous track in the active media session. |
| Presentation Clicker | Send Right Arrow, Left Arrow, or Spacebar through the phone’s Bluetooth keyboard profile. |
| Webhook / Custom | POST to a URL for either gesture or send a targeted Android broadcast. |

Select **Phone Controls** on Home to configure the two gesture actions and the timer duration. The default mapping is flashlight for one double-pinch and find-my-phone for two. Repeat the timer gesture to cancel it and repeat the find-my-phone gesture to silence it. Alerts use the phone’s alarm audio settings. The timer, alert, and any flashlight enabled by RingMote end when the listening session ends. Android may defer timer wakeups in deep idle.

Presentation mode needs Android 9+ and a phone with Bluetooth HID Device support. Use **Pair a computer**, then select the phone from the computer’s Bluetooth settings.

Webhook requests send `{"gesture":"single"}` or `{"gesture":"double"}` as JSON with HTTP POST. The targeted broadcast uses the same value in the string extra `io.github.dadevmikey.ringmote.extra.PINCH`. Leave a URL empty to skip HTTP for that gesture.

## Bluetooth and privacy

Home shows the battery percentage reported by the selected ring during a connected session. Listening requests low-power BLE and defaults to an eight-hour limit. Android or the ring can end the connection. Force-stop, Bluetooth loss, and process termination can prevent the normal gesture-disable command from reaching the ring.

RingMote stores its preferences locally. It sends HTTP requests and Android broadcasts only when a configured gesture triggers them. Legacy Android versions require location permission for BLE discovery.

Read the [privacy policy](PRIVACY.md) before enabling a webhook. The Play Console Data Safety form should describe the optional, user-configured webhook transfer and the Bluetooth device data used to connect to the ring.

## Google Play release notes

The Play build targets Android 16 (API 36), uses an Android App Bundle, and declares \`connectedDevice\` for the user-started foreground listening session. In Play Console, complete the foreground service declaration with a short video showing ring selection, starting listening, a gesture action, and stopping the session. Explain that the service keeps the Bluetooth connection to the selected wearable alive and can be stopped from the app or its notification.

## Build

Use JDK 17, Android SDK Platform 35, and Android SDK Build-Tools 34.0.0. Set `ANDROID_HOME` or open the project in Android Studio.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android 8.0 is the minimum app version. The public source and release use the original vector artwork. A local debug build may use private artwork overrides under `app/src/debug/res`. Those specific overrides are ignored by Git. To prepare a release build, run `./gradlew :app:assembleRelease` and sign the resulting APK with your release keystore.

## Credits and license

- RingMote by [DaDevMikey and contributors](https://github.com/DaDevMikey/RingMote). Original source and ring artwork use the [MIT License](LICENSE).
- One UI-inspired Compose palette, shapes, and navigation draw from [OneUIDesignUpdated](https://github.com/DaDevMikey/oneui-design-updated/tree/07f227af). Its MIT notice is [bundled with the app](app/src/main/assets/licenses/oneui-design-updated.txt).
- Navigation and action glyphs use [OneUI Icons](https://github.com/OneUIProject/oneui-icons). Its MIT notice is [bundled with the app](app/src/main/assets/licenses/oneui-icons.txt).
- The documented Galaxy Ring protocol from [SamsungOpenRing](https://github.com/TheVellichor/SamsungOpenRing/blob/master/docs/RFC-SGR-001-Samsung-Galaxy-Ring-Protocol.md) informed the Bluetooth integration.
- Samsung and Galaxy Ring are trademarks of Samsung Electronics. RingMote is an independent project.
