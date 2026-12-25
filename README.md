# CharlieEV

Live data from a Hyundai IONIQ 5 on an Android phone and on Android Auto, through a Bluetooth LE OBD2 adapter (made for the Veepeak OBDCheck BLE).

- **Dashboard**: your car in 3D (doors, hood, tailgate, cable and headlights follow the real car), charge level, cards you choose, motors, every cell and every battery sensor with live charts.
- **Car display**: Driving, Battery and Charging pages. Tap a page's name or the button to change; charging opens its page by itself.
- **Sessions**: drives and charges record themselves, grouped by day, with charts, home and work tags and CSV sharing. The menu has the history of every signal for 60 days.
- **Inspect**: fault scan, quick OBD2 check, charging unit details, and a capture for fixing wrong readings.

The app only ever reads (diagnostic services 22 and 19, and 03, 07 and 09 for the quick check). It never clears codes or changes anything. When the car is off it stops asking and only checks the adapter's own voltmeter.

## Install

The newest app is `CharlieEV.apk` on the [latest-build](../../tree/latest-build) branch.

For Android Auto, install it with the installer app you use for CharlieAuto (AA Enabler, UnknownAuto or KingInstaller). Then in Android Auto: Customize launcher, and turn on CharlieEV. Installed by just tapping the file, it works on the phone but won't show in the car.

Android Auto only lets navigation apps draw their own screen, so the dashboard takes the place of the map while it is open.

## Not confirmed on a 2026 car yet

The decoding comes from cars with the 74 and 77 kWh packs. If a number looks wrong: Settings, Make a full capture (car on, parked), then Share the car log. Orange and red limits (tire pressure, cell spread, 12 V, temperature) are this app's own choices, in `core/Tiles.kt`.

## Code

`core/` is plain Kotlin with no Android in it: adapter protocol, decoding, schedule, recording, tiles and a simulated car. `Engine.kt` runs the connection, `car/` draws the car screen, `ui/` is the phone app. GitHub builds and opens every screen on each push. `app/debug.keystore` is a throwaway test key, kept here so updates install over each other.

See [NOTICE.md](NOTICE.md) for credits.
