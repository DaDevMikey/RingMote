# Google Play release notes

## Foreground service declaration

RingMote uses the \`connectedDevice\` foreground service type for its core Bluetooth wearable feature. The user starts listening from Home or the Quick Settings tile after selecting a ring. The service keeps the Bluetooth connection and gesture listener active while the screen is off, shows an ongoing notification, and can be stopped from Home, the notification, or the tile.

The review video should show the user selecting a paired ring, starting listening, triggering a gesture action, and stopping listening.

## Data Safety form

RingMote has no account system, advertising SDK, analytics service, or developer-operated server. Bluetooth device information, the selected ring address, and settings are used on-device for the app's core functionality. The optional webhook feature sends only the gesture type to the HTTP or HTTPS destination entered by the user. Declare that optional transfer accurately in Play Console and link [PRIVACY.md](../PRIVACY.md) as the privacy policy.

## Store listing

Use the original RingMote artwork and identify the app as an independent companion for compatible Galaxy Ring hardware. Do not imply that RingMote is made, sponsored, or distributed by Samsung.
