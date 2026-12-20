# RingMote Privacy Policy

Last updated: 20 December 2026

RingMote is an independent open-source Android app by DaDevMikey. It connects to a Galaxy Ring over Bluetooth and turns ring gestures into actions on the same phone.

## Information used on the device

RingMote uses Bluetooth permissions to discover, connect to, and read information from the Galaxy Ring selected by the user. The selected ring name, Bluetooth address, gesture settings, and app preferences are stored locally on the device. RingMote does not operate an account system, advertising SDK, analytics service, or developer-operated server.

When listening is enabled, RingMote runs a user-started foreground service so the Bluetooth connection and gesture listener can remain active while the screen is off. Android displays an ongoing notification with a stop action.

## Optional webhooks and broadcasts

The user may configure an HTTP or HTTPS webhook or a targeted Android broadcast. When a configured gesture occurs, RingMote sends only the gesture type to the configured destination. This transfer is user-initiated by the gesture and is controlled by the user’s settings. RingMote does not send gesture events to a destination configured by the developer.

Use HTTPS for webhook URLs. RingMote does not guarantee the privacy or security practices of a destination chosen by the user.

## Sharing and retention

RingMote does not collect or sell personal information. Data stored by the app remains on the device unless the user configures a webhook or broadcast. Removing the app removes its local data according to Android’s normal app-data behavior.

## Contact

For questions or requests, open an issue at [github.com/DaDevMikey/RingMote](https://github.com/DaDevMikey/RingMote).

RingMote is independent and is not affiliated with Samsung Electronics. Galaxy Ring is a trademark of Samsung Electronics.
