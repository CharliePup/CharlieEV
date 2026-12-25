# CharlieEV

Live data from a Hyundai IONIQ 5 on an Android phone and on Android Auto, through a Bluetooth LE OBD2 adapter (made for the Veepeak OBDCheck BLE).

- **Live tiles** on the phone and in the car: power, range estimate, battery temperature, tires, efficiency, 12 V and more. Choose and reorder them in Settings.
- **Cells and temperatures**: every cell and every battery sensor.
- **History**: drives and charging sessions record themselves. Share any of them as CSV.
- **Fault codes**: reads what the car's computers have stored.

The app only ever reads (diagnostic services 22 and 19). It never clears codes or changes anything. When the car is off it stops asking and only checks the adapter's own voltmeter.

## Install

The newest app is `CharlieEV.apk` on the [latest-build](../../tree/latest-build) branch.

For Android Auto, install it with the installer app you use for CharlieAuto (AA Enabler, UnknownAuto or KingInstaller). Then in Android Auto: Customize launcher, and turn on CharlieEV. Installed by just tapping the file, it works on the phone but won't show in the car.

Android Auto only lets navigation apps draw their own screen, so the dashboard takes the place of the map while it is open.

## Not confirmed on a 2026 car yet

The decoding comes from cars with the 74 and 77 kWh packs. If a number looks wrong: Settings, Make a full capture (car on, parked), then Share the car log. Orange and red limits (tire pressure, cell spread, 12 V, temperature) are this app's own choices, in `core/Tiles.kt`.

## Code

`core/` is plain Kotlin with no Android in it: adapter protocol, decoding, schedule, recording, tiles and a simulated car. `Engine.kt` runs the connection, `car/` draws the car screen, `ui/` is the phone app. GitHub builds and opens every screen on each push. `app/debug.keystore` is a throwaway test key, kept here so updates install over each other.

See [NOTICE.md](NOTICE.md) for credits.
