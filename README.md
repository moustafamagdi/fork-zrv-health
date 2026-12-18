# ZR-V Health

A fork of [OBD2 Reader](https://github.com/zakwakian/obd2-reader) (MIT) by zakwakian,
tailored as a health tracker for the petrol Honda ZR-V 1.5 turbo: Arabic health summary on
the Diagnostics tab, metric units and the ZR-V profile by default, and decoders for the
newer standard readings the car reports (MAF sensor 66, intake-air sensors 68, boost
pressure control 70, wastegate control 72). Everything below is the upstream README.

---

A free Android app for cheap ELM327 OBD2 adapters. It shows live engine data, explains your trouble codes in plain English and scores your driving. It also has an Android Auto screen, but Android Auto only shows apps installed from Google Play, and OBD2 Reader isn't on Google Play ([why](#android-auto)). No account, no ads, and it never changes anything in your car.

**[Download the latest APK](https://github.com/zakwakian/obd2-reader/releases/latest/download/OBD2Reader.apk)** · [Try the demo in your browser](https://raw.githack.com/zakwakian/obd2-reader/main/preview/index.html) · [All features](docs/FEATURES.md) · [Changelog](CHANGELOG.md)

<p align="center">
  <img src="docs/demo.gif" width="300" alt="Animated demo: choosing the car, the demo car connecting, live readings on the Dashboard, switching between the Retro digital, Rally stage, Hairline, Race telemetry, Digital cockpit, Cyberpunk and British racing styles, the Graphs tab and trouble codes on the Diagnostics tab">
</p>

<p align="center">
  <img src="docs/screen-dashboard.png" width="160" alt="Dashboard in the Asphalt style">
  <img src="docs/screen-graphs.png" width="160" alt="Graphs: live charts">
  <img src="docs/screen-diagnostics.png" width="160" alt="Diagnostics: trouble codes explained">
  <img src="docs/screen-retro.png" width="160" alt="The Retro digital style">
</p>

<p align="center">
  <img src="docs/screen-android-auto.png" width="520" alt="The Android Auto screen">
</p>

## Install

<img src="docs/download-qr.png" width="130" align="right" alt="QR code linking to the APK download">

You only need the APK. Nothing else to install, and it works offline. It runs on Android 8 or newer.

1. On your phone, tap **[Download the latest APK](https://github.com/zakwakian/obd2-reader/releases/latest/download/OBD2Reader.apk)**, or scan the QR code.
2. Open the file. If asked, allow **install unknown apps**, then tap **Install**.
3. If Play Protect warns you, tap **More details → Install anyway**. Every app from outside the Play Store gets this warning.

**Updates:** the app checks for a new version once a day, even when it isn't open, and shows a notification when one is out. It installs it when you tap **Update**. Your settings and drives are kept. To stop the notification, turn off **New versions** in your phone's notification settings for the app.

**Coming from 2.4.4 or older?** 2.5.0 is signed with a new key, so it can't install over an older version: the update says "Android couldn't replace the installed app". Uninstall OBD2 Reader once, then install 2.5.0 from the [latest release](https://github.com/zakwakian/obd2-reader/releases/latest). Settings and trip history start fresh; videos, pictures and files you saved to Downloads stay. Updates after that install normally again.

**Samsung phones:** Auto Blocker (**Settings → Security and privacy**) stops installs from outside the Galaxy Store and Play Store. Turn it off to install or update, then turn it back on if you like.

## Use it

1. Plug the adapter into the OBD2 port (under the dashboard, driver's side) and turn the ignition on.
2. Open the app and choose your car.
3. Tap **Connect** and pick your adapter.
   - **Bluetooth:** listed by name. If asked for a PIN, try `1234` or `0000`.
   - **Wi-Fi:** join the adapter's network first (usually `192.168.0.10`, port `35000`).
4. No adapter? Tap **Demo car**.

After the first time, it reconnects by itself. Help is also inside the app, under **Diagnostics → Help**.

## Features

The highlights are below. **[See the full feature list](docs/FEATURES.md)** for everything the app does.

**On the road**
- **Live data:** speed, revs, coolant, fuel, throttle body, boost, battery and more, gliding smoothly. Readings past their limit turn red. Units in km/h or mph, °C or °F, and kPa, psi or bar.
- **More readings to graph:** fuel trims, oxygen sensors, fuel and fuel rail pressure, EGR, catalyst and exhaust temperatures, fuel rate, ethanol, torque, accelerator pedal and throttle positions, gear ratio, odometer and more, whichever your car reports. Fuel trims and oxygen sensors say what they tell you. Graphs sorts every reading into tabs by part of the car, up to six at once.
- **22 styles:** from racing liveries to an 80s digital dash and 1950s atomic-age gauges, most layouts with a day and a night look. Every style works in landscape too.
- **Day and night:** a day style and a night style in the same layout, switched at sunrise and sunset, with the phone's dark mode or by the light sensor. Only the colours change, never the layout.
- **Android Auto:** your readings and trouble codes on the car's screen, drawn in your style. You choose which readings it shows. Android Auto only shows apps installed from Google Play, and OBD2 Reader isn't on Google Play, so it doesn't appear there: [see why](#android-auto).
- **Picture-in-picture (optional):** keep your readings in a small window over other apps.
- **Faster live data (optional):** on newer cars that use CAN, readings can update more often. Off to start with; turn it on under **Diagnostics → Car and connection**.
- **Home-screen widget:** live readings while connected, the last drive and battery reading when not.
- **Alerts:** a hot engine, a battery not charging, or a new trouble code mid-drive. New codes notify quietly.

**After the drive**
- **Driving score:** out of 100 for Efficiency, Everyday or Racing, with a tip on what would help most.
- **Trip summary and history:** distance, times, top speed, peak g-force and your score's trend.
- **G-force:** with the phone in a mount, forward and sideways g on the Dashboard and a g-meter on Race telemetry, from the phone's own motion sensor.
- **Compass strip:** a thin heading tape under the Dashboard's title: GPS's direction of travel while you're moving, the phone's compass when you're stopped. Tap it for its settings, or turn it off in Display and readings.
- **Same route as last time:** drive a recorded route again and see how you compare.
- **Record drives:** from the Dashboard or the Graphs tab, saved as CSV files for Excel or Google Sheets.
- **Video overlay:** turn a recorded drive into a gauge video for your dash-cam footage ([how](#video-overlay)).
- **Drive cards:** a picture of your drive for Shorts, TikTok, Reels or Instagram.
- **Performance timers:** 0–100 km/h, 80–120 km/h and the quarter mile (or 0–60 mph and 50–70 mph).

**Diagnostics**
- **Trouble codes explained:** about 2,860 codes, with what they mean, how urgent they are and what to check.
- **Freeze frame:** the engine's readings at the moment a code was stored.
- **Codes recently cleared?** A used-car check: how far the car has gone, and how many warm-ups, since its codes were last cleared, with the readiness monitors. Small numbers can mean a fault was hidden before a sale.
- **Code history:** every code your car has shown, with when it first and last appeared and when it went away, including permanent codes on cars that report them. Kept on your phone only.
- **Code report:** save or share all your codes with your mechanic.
- **Battery checks:** how far the battery dips when starting, and an optional overnight drain check.
- **EV battery:** for hybrids and electric cars, the high-voltage battery's charge (any make that reports it), and while charging, how fast it's going, about how many kW and when it'll reach 80 % or full, with a graph. On some models it also shows readings owners have found on their own cars, marked Unofficial. Read-only: it never wakes or commands the high-voltage system.
- **Deeper checks:** readiness monitors, self-test results, and codes from ABS, power steering and other modules (on CAN cars, and on 1996–2007 Fords and Mazdas). Airbag modules are never asked. On Fords and Mazdas it can also read the second network on pins 3 and 11, with adapters that support it such as OBDLink MX+. On 1996–2000 Volvo 850, S70, V70, C70 and XC70 it reads Volvo's own modules and the true mileage stored in the instrument cluster.
- **VIN:** reads your car's VIN. You can enter the one on your plate if they differ. **VIN details** shows the model, trim, body, engine, drive, transmission and where it was built, from NHTSA's vPIC data inside the app, and can fill in your car choice from it. **Hide VIN** (hidden by default) keeps it off the screen, reports, shared files and logs, or hides just the last six characters. Tap the hidden VIN to see it on screen; tap again to hide it.
- **What your car reports:** every reading your car offers, grouped by part of the car with its value now.
- **Your cars:** add each car you own and switch between them with the car button at the top of the home screen. Each car keeps its own adapter, protocol, Dashboard tiles, graphs and readings; units and styles are the same for all. Drive history shows each car's drives on their own, or all together.
- **Back up and restore:** settings, history and recorded drives in one file you keep, to move to a new phone. Routes and VIN only if you choose.
- **Record and replay:** save what your car answers to the app's requests in a plain text file on your phone (VIN left out unless you choose to show it), then replay it later without the car, like the demo car. Handy for bug reports.

## Styles

Tap the palette button on the Dashboard. The Style list shows each layout with a picture of it; tap one to switch, then pick its colours under it. Classic has seven colourways; six of the other layouts have a look of their own for day and for night, and Atomic gauges and the two Field units keep one look day and night.

| Style | Look | Screenshot |
|---|---|---|
| Asphalt (default) | Orange and white stripes on dark grey | <img src="docs/styles/style-asphalt.png" width="120" alt="The Asphalt style"> |
| Endurance | Night-race navy and yellow | <img src="docs/styles/style-endurance.png" width="120" alt="The Endurance style"> |
| Kerb | Red and white kerb stripes | <img src="docs/styles/style-kerb.png" width="120" alt="The Kerb style"> |
| Pit lane | Light, in black and red. Best in sunlight | <img src="docs/styles/style-pit-lane.png" width="120" alt="The Pit lane style"> |
| Drift | Hot pink and teal | <img src="docs/styles/style-drift.png" width="120" alt="The Drift style"> |
| Apex | Volt yellow on carbon black | <img src="docs/styles/style-apex.png" width="120" alt="The Apex style"> |
| British racing | Cream and gold on racing green | <img src="docs/styles/style-british-racing.png" width="120" alt="The British racing style"> |
| Race telemetry | Shift lights, big numbers and live traces | <img src="docs/styles/style-race-telemetry.png" width="120" alt="The Race telemetry style"> |
| Race telemetry day | The same, on a white screen for bright sun | <img src="docs/styles/style-race-telemetry-day.png" width="120" alt="The Race telemetry day style"> |
| Digital cockpit | One big speed in a glowing ring | <img src="docs/styles/style-digital-cockpit.png" width="120" alt="The Digital cockpit style"> |
| Digital cockpit day | Frosted glass over a pale sky blue | <img src="docs/styles/style-digital-cockpit-day.png" width="120" alt="The Digital cockpit day style"> |
| Cyberpunk | A neon heads-up display | <img src="docs/styles/style-cyberpunk.png" width="120" alt="The Cyberpunk style"> |
| Cyberpunk day | The neon in deep ink on a pale city | <img src="docs/styles/style-cyberpunk-day.png" width="120" alt="The Cyberpunk day style"> |
| Retro digital | An 80s digital dash in glowing teal | <img src="docs/styles/style-retro-digital.png" width="120" alt="The Retro digital style"> |
| Retro digital day | An unlit LCD: dark digits on grey-green glass | <img src="docs/styles/style-retro-digital-day.png" width="120" alt="The Retro digital day style"> |
| Rally stage | Paper white, black and orange. Easy to read in sun | <img src="docs/styles/style-rally-stage.png" width="120" alt="The Rally stage style"> |
| Rally stage night | Paper-white numbers on a black board | <img src="docs/styles/style-rally-stage-night.png" width="120" alt="The Rally stage night style"> |
| Hairline | Fine lines on black, like a watch face | <img src="docs/styles/style-hairline.png" width="120" alt="The Hairline style"> |
| Hairline day | Fine black lines on a white watch face | <img src="docs/styles/style-hairline-day.png" width="120" alt="The Hairline day style"> |
| Atomic gauges | 1950s dials, number tubes and a glass rev tube | <img src="docs/styles/style-atomic-gauges.png" width="120" alt="The Atomic gauges style"> |
| Field unit | A rugged wrist computer with an amber screen | <img src="docs/styles/style-field-unit.png" width="120" alt="The Field unit style"> |
| Field unit Mk II | A green screen with a needle dial and a readings list | <img src="docs/styles/style-field-unit-mk-ii.png" width="120" alt="The Field unit Mk II style"> |

## Compatibility

**Adapters**
| Type | Works? |
|---|---|
| Bluetooth ELM327 (v1.4 or newer, clones, STN-based) | Yes |
| Bluetooth LE ("iPhone-compatible", e.g. Veepeak OBDCheck BLE+) | Yes |
| Wi-Fi ELM327 | Yes |
| Maker-locked (ThinkDiag, BlueDriver and similar) | Only if they answer like an ELM327 |
| USB | No |

**Cars**
| Where the car was sold new | Required from | Earlier cars |
|---|---|---|
| United States | 1996 (Canada 1998) | A few 1994–1995 models |
| Europe and the UK | Petrol 2001, diesel 2004 | Many from the mid-1990s, such as the Volvo 850 |
| Australia | Petrol about 2006, diesel about 2007 | Many, especially imports |
| Japan and China | About 2008 | Many partly support it |
| India | Basic OBD about 2010, full OBD2 2020 | Many partly support it |
| New Zealand | No rule of its own: follows where the car was built for | |

Elsewhere it varies by country, mostly from about 2008. The app works out your market from your phone's region and notes when a car may be too early; change it under **Diagnostics → Where your car was sold**, for example for an imported car.

The car list covers makes from around the world, including Hyundai, Kia, Genesis, SsangYong, Proton, Perodua, Tata, Mahindra, Maruti Suzuki, BYD, GWM, Haval, Chery, Geely, LDV and Lada, back to 1994. If your car uses an older system that an OBD2 adapter can't read (such as pre-VX Commodores or EF and EL Falcons), the app says so when you choose it. Not listed? Choose **Other make**: everything still works.

The app tries all nine OBD2 protocols for you. Many cheap clones can't talk to 1990s and 2000s Fords or pre-2008 GM, Chrysler, Dodge or Jeep cars; use a genuine ELM327 or STN adapter for those. Electric cars give few or no standard readings. iPhones aren't supported.

Cars only report some readings. Anything yours doesn't report shows **N/A**, never a guess. [Which cars get which codes](docs/CODE-SUPPORT.md) lists every model.

## Android Auto

Android Auto only lists car apps like this one when they were installed from Google Play. OBD2 Reader isn't on Google Play, so it doesn't appear in Android Auto's app list. Google leaves apps like this out of Android Auto's **Unknown sources** developer setting ([Google's guide](https://developer.android.com/training/cars/testing)), so turning that on doesn't help, on any phone or Android version.

Everything else works as usual: the Dashboard, Graphs, Diagnostics, the home-screen widget and picture-in-picture.

Any app on Google Play with this name isn't ours. Only install OBD2 Reader from this page's [releases](https://github.com/zakwakian/obd2-reader/releases/latest).

## Video overlay

1. Start your camera, then tap **Record drive** in the app. The overlay's 0:00 is the moment you tap.
2. After the drive, go to **Graphs → Saved drives**, choose it and tap **Make a video overlay**.
3. Choose a green or black background, and 1080p or 720p.
4. In your editor, put the overlay above your footage. Key out the green (or use **Screen** blend for black) and line up 0:00.

Videos are saved to **Movies → OBD2 Reader**.

## Privacy and safety

- **Read-only:** the app never clears codes or changes anything in your car. Anything that isn't a read is blocked.
- **No account, no tracking:** nothing is sent to the developer. The only internet use is the update check, from GitHub (about once a day, in the background too while notifications are on).
- **Your VIN stays on your phone:** VIN details are looked up in the copy of NHTSA's data inside the app, not online.
- **Your location stays on your phone:** it's only saved inside a drive you choose to record with its route. The compass strip uses it, if you allow it, only to turn the strip while the Dashboard is on screen, and keeps none of it.
- **G-force stays on your phone too:** each drive's peak g and harsh-moment counts are kept in your trip history and in backups, and nowhere else.
- **Backups go only where you put them:** the app never sends a backup anywhere, and restores only what it made itself.
- **Check your download is genuine:** every release from 2.5.0 on is signed with the same certificate. Its SHA-256 fingerprint is `67eb2dd363dd994f7fe4b3a747564d2c2ccb52e5ad4953c3391bd24e412d04c2`. Releases up to 2.4.4 used an earlier certificate (`77ad52081183e8001d6235e096dbaae6a8728c283341402bdb60852b49602714`), whose key was lost, which is why 2.5.0 needs a one-time reinstall. To check an APK on a computer with the Android SDK, run `apksigner verify --print-certs OBD2Reader.apk` and compare the "certificate SHA-256 digest" line. Android also refuses any update signed with a different certificate.

## Feedback

Found a problem or have an idea? Use **Diagnostics → Report a problem** or **Suggest an improvement** in the app, or go straight to the forms: [report a problem](https://github.com/zakwakian/obd2-reader/issues/new?template=bug_report.yml) · [suggest an improvement](https://github.com/zakwakian/obd2-reader/issues/new?template=feature_request.yml). You need a free GitHub account. Please leave out your VIN and number plate.

## For developers

- **Build:** every push and pull request runs the unit tests and a test build, without the signing key. On `main`, a second job signs and publishes the release as a pre-release, but only for a new version and only after the maintainer approves it on the run's page (the `release` environment). A push that doesn't raise the version isn't released and asks for no approval. To build locally, use Android Studio (JDK 17) or `gradle assembleRelease` with Gradle 9.8.2.
- **Release:** bump `obdVersion` in `gradle.properties` and add a [`CHANGELOG.md`](CHANGELOG.md) entry for that version at the top, which becomes the release notes. The build stops before signing if the version or build number isn't higher than the newest release (live or pre-release), or the newest CHANGELOG entry is for another version. Step by step, and what to do when a release goes wrong: [docs/RELEASING.md](docs/RELEASING.md).
- **Install test:** each new pre-release is installed on Android 10, 13, 15 and 16 emulators, run with the demo car and checked for crashes (Android 17 is experimental and runs only when started by hand). Only when every phone's smoke checks pass (installs, opens, connects to the demo car, tabs, codes, report, updates, keeps running, VIN privacy) is it made the latest release, which phones are offered; other tour checks that fail show as warnings.
- **Preview:** [`preview/index.html`](preview/index.html) is a web mock-up of the app. Check changes in the real app too.
- **Signing:** the key lives only in the `release` environment's secrets (`OBD_KEYSTORE_BASE64`, `OBD_KEYSTORE_PASSWORD`, `OBD_KEY_ALIAS`, `OBD_KEY_PASSWORD`), never in repository secrets. Never commit a keystore. Third-party GitHub Actions are pinned to full commits, and Dependabot offers updates.

Code lives under `app/src/main/java/com/obdreader/app/`: `obd/` (adapters, parsing, codes, car data), `session/` (the shared connection, recording, alerts), `ui/` (styles and dashboard views), `car/` (Android Auto) and `MainActivity.kt` (the three tabs).

## Licence

OBD2 Reader is open source under the [MIT licence](LICENSE).

- The [Archivo](https://fonts.google.com/specimen/Archivo) typeface is under the SIL Open Font License ([`licenses/Archivo-OFL.txt`](licenses/Archivo-OFL.txt)).
- Retro digital's numbers use the [DSEG7](https://github.com/keshikan/DSEG) font by keshikan, under the SIL Open Font License ([`licenses/DSEG-OFL.txt`](licenses/DSEG-OFL.txt)).
- Atomic gauges use the [Righteous](https://fonts.google.com/specimen/Righteous) font by Astigmatic, and the Field units and the Atomic gauges' readouts use [Share Tech Mono](https://fonts.google.com/specimen/Share+Tech+Mono) by Carrois Type Design, both under the SIL Open Font License ([`licenses/Righteous-OFL.txt`](licenses/Righteous-OFL.txt), [`licenses/ShareTechMono-OFL.txt`](licenses/ShareTechMono-OFL.txt)).
- Approximate top speeds come from [autoevolution.com](https://www.autoevolution.com) via the [automobile-models-and-specs](https://github.com/ilyasozkurt/automobile-models-and-specs) dataset.
- VIN details come from the US National Highway Traffic Safety Administration's [vPIC](https://vpic.nhtsa.dot.gov/) database, US government work in the public domain. [`tools/vpic/build_subset.py`](tools/vpic/build_subset.py) builds the app's slimmed copy from NHTSA's download.
- Volvo 850, S70, V70, C70 and XC70 module addresses, requests and code meanings come from Richard H. Jones's [Volvo 850 OBDII work](https://jonesrh.info/volvo850/), released into the public domain (CC0).
- Trouble code names follow SAE J2012, cross-checked against [python-OBD](https://github.com/brendan-w/python-OBD), [AndrOBD](https://github.com/fr3ts0n/AndrOBD) and the [Wal33D DTC database](https://github.com/Wal33D/dtc-database). Ford definitions come from Ford's published *OBD System Operation Summary* documents. Other makers' definitions come from their own service bulletins, which the makers file with the US road safety regulator (NHTSA), and from GM's published engine diagnostic files; each is used only for the cars its document names, and [the support table](docs/CODE-SUPPORT.md) lists the source of every one.
