# OBD2 Reader: every feature

Everything the app does, in one place, with a short description of each. For how to install and use it, see the [README](../README.md); for what changed in each version, see the [changelog](../CHANGELOG.md).

OBD2 Reader is free, has no account and no ads, and is strictly **read-only**: it never clears codes or changes anything in your car.

**Contents:** [Connecting](#connecting) · [Your car](#your-car) · [Dashboard](#dashboard) · [Styles](#styles) · [Graphs](#graphs) · [Driving score and trips](#driving-score-and-trips) · [Recording and sharing drives](#recording-and-sharing-drives) · [Trouble codes](#trouble-codes) · [Deeper checks](#deeper-checks) · [Maker readings and EV battery](#maker-readings-and-ev-battery) · [Battery](#battery) · [Alerts](#alerts) · [VIN](#vin) · [Android Auto, widget and picture-in-picture](#android-auto-widget-and-picture-in-picture) · [Settings, backup and updates](#settings-backup-and-updates) · [Help and feedback](#help-and-feedback) · [Privacy and safety](#privacy-and-safety)

## Connecting

- **Bluetooth adapters:** one list for classic Bluetooth and Bluetooth LE adapters, paired ones first, then nearby ones as they're found. Unpaired adapters are paired from inside the app.
- **Wi-Fi adapters:** connects to Wi-Fi ELM327 adapters on the adapter's own network.
- **Works with ELM327 and STN adapters:** genuine ELM327, clones (v1.4 or newer) and STN-based adapters such as OBDLink.
- **Plain help for maker-locked adapters:** adapters made only for their maker's app (such as ThinkDiag, BlueDriver or Launch) are recognised and explained, instead of a vague error.
- **Automatic protocol search:** tries all nine OBD2 protocols for you, starting with the one your car most likely uses. You can also pick one by hand.
- **Reconnect automatically:** reconnects to your adapter when you open the app, start Android Auto or turn the ignition back on.
- **Waits for the ignition:** when the car is switched off, the connection waits for it to start again, and asks the car less often so its computers can sleep.
- **Keeps running in the background:** the connection and any recording carry on when the app is minimised.
- **Faster live data (optional):** on newer CAN cars, readings can update more often. Falls back by itself if the car or adapter doesn't handle it.
- **Demo car:** try everything without a car or adapter, including a simulated engine start.
- **Safe with faulty adapters:** late, garbled or endless replies are set aside, so they can't show wrong values or fill the phone's memory.

## Your car

- **Choose your car first:** make, year, model and engine, from a list of 87 makes back to 1994. Your car sets the rev dial's redline, the protocol tried first and which maker codes apply.
- **Models found by other names:** some models can be found by the names they're sold under in other countries.
- **Other make:** a car that isn't listed still works with everything.
- **What may not work with this car:** after you choose, a list of readings cars like yours often don't report, and why.
- **Too-early cars:** says when a car uses an older system that an OBD2 adapter can't read.
- **Where your car was sold:** OBD2 rules follow the market the car was sold in, worked out from your phone's region and changeable for imported cars.
- **Your cars:** add every car you own and switch between them from the home screen. Each keeps its own adapter, protocol, Dashboard tiles, graphs and readings.
- **Choose your car from the VIN:** the app can fill in your car choice from its VIN, and points out when the VIN and your choice don't match.

## Dashboard

- **Live data:** speed, engine speed, coolant, fuel, throttle body, boost, battery and more, with every number gliding smoothly to each new reading.
- **Choose your readouts:** pick which readings fill the Dashboard's main readouts.
- **Live data list:** every Dashboard reading in a list below the main gauges.
- **Units:** km/h or mph, °C or °F, and kPa, psi or bar, each chosen separately. Starts with your country's usual units.
- **Boost:** how far the intake pressure is above the outside air on turbo and supercharged cars, with vacuum below zero.
- **Rev dial fitted to your engine:** the dial ends just above your engine's redline.
- **Top speed this drive:** shown beside the speed, ignoring single glitched readings.
- **Throttle body:** how far the throttle body is open, in %, exactly as the car reports it.
- **Battery charging status:** whether the battery looks like it's charging, charging weakly, not charging or overcharging (an estimate from the voltage).
- **Readings past their limit turn red.**
- **N/A, never a guess:** a reading your car doesn't report says N/A everywhere.
- **Close substitutes:** when a car leaves out a reading, a close standard one is used where there is one, and labelled for what it is.
- **Compass strip:** a thin heading tape under the title, following GPS while you're moving and the phone's compass when you're stopped. It can be turned off.
- **G-force:** with the phone in a mount, forward and sideways g from the phone's motion sensor. It learns how the phone sits from one gentle pull-away.
- **Clock:** on the Dashboard, following your phone's 12 or 24-hour setting.
- **Landscape:** every style has a sideways layout.
- **Screen stays on:** the phone doesn't lock while the app is open.
- **Swipe between tabs:** swipe sideways to move between Dashboard, Graphs and Diagnostics.

## Styles

- **22 styles across 10 layouts,** chosen from the palette button on the Dashboard. The style carries through the whole app, Android Auto, the widget, drive cards and video overlays.
- **Classic liveries:** seven colourways of one racing layout: Asphalt, Endurance, Kerb, Pit lane, Drift, Apex and British racing.
- **Race telemetry:** shift lights, big numbers, a g-meter and a 30-second trace of revs, speed and throttle body.
- **Digital cockpit:** one big speed in a glowing ring with glass panels.
- **Cyberpunk:** a neon heads-up display.
- **Retro digital:** an 80s digital dash with real seven-segment numbers.
- **Rally stage:** paper white, black and orange, like a co-driver's board.
- **Hairline:** fine lines like a watch face.
- **Atomic gauges:** a 1950s dashboard with a speedometer, number tubes and a glass rev tube.
- **Field unit and Field unit Mk II:** a rugged wrist computer with an amber or green screen, showing a fourth reading such as throttle body.
- **Day and night looks:** Race telemetry, Digital cockpit, Cyberpunk, Retro digital, Rally stage and Hairline each have a day and a night look.
- **Day and night switching:** switches between a layout's two looks at sunrise and sunset, with the phone's dark mode or by the light sensor. Only the colours change, never the layout.
- **Style list:** one row per layout with a picture of it, and its colours underneath.
- **App icon colours:** the Spark icon in eight colourways, and themed icons on Android 13 and newer.

## Graphs

- **Live graphs:** up to six at once, scrolling smoothly.
- **Graphs by part of the car:** All, Engine, Fuel, Air, Exhaust and Electrical tabs.
- **Add a graph:** from everything your car reports, grouped by part of the car with each value now.
- **Your order:** drag graphs into the order you like.
- **More readings:** fuel trims, oxygen sensors, fuel and rail pressure, EGR, catalyst and exhaust temperatures, fuel rate, ethanol, torque, pedal and throttle positions, gear ratio, odometer, AdBlue dosing and more, whichever your car reports.
- **Readings that explain themselves:** fuel trims and oxygen sensors say in plain words what they tell you.
- **Gearbox temp:** the transmission fluid temperature as a graph or a Dashboard readout, on Ford, Lincoln, Mazda, Toyota, Lexus, Subaru, Holden, Chevrolet, GMC, Cadillac, Buick, Nissan, Infiniti, Hyundai, Kia, Genesis, Honda, Acura, Jeep, Ram, Chrysler, Dodge, Alfa Romeo Giulia, Maserati Ghibli, Mercedes-Benz, Peugeot and the 2022 and later Mitsubishi Outlander, and (unconfirmed) Citroën, DS, newer Opel and Vauxhall and the Range Rover, where the car reports it.
- **Record drive from Graphs:** start or stop a recording while watching the graphs.

## Driving score and trips

- **Driving score:** the current drive out of 100 for Efficiency, Everyday or Racing, with a bar for each part and a tip on what would help most.
- **Trip summary:** when a drive ends: distance, time driving and idling, average and top speed, best 0–100 km/h, scores, and peak g-force with harsh-moment counts.
- **Drive history:** every drive with its date, distance, time and score, totals, and your score's trend over the last 20 drives.
- **Drive history by car:** see one car's drives or all of them together.
- **Same route as last time:** when you drive a recorded route again, the summary compares time, average speed, idling, top speed and score with last time.
- **Performance timers:** 0–100 km/h, 80–120 km/h and the quarter mile (or 0–60 mph and 50–70 mph), with a start-light countdown, trap speed and best times.

## Recording and sharing drives

- **Record drive:** saves every reading of a drive as a CSV file for Excel or Google Sheets, from the Dashboard or the Graphs tab.
- **Route (optional):** each recording can include the route, for mapping software. A switch turns route saving off altogether.
- **Saved drives:** share, delete or make a video from any recorded drive, even when not connected.
- **Video overlay:** turns a recorded drive into a gauge video (1080p or 720p, green or black background) to lay over dash-cam footage, with a route mini-map and g-meter where recorded.
- **Drive cards:** a picture of your drive in your style, in Story (9:16) or Square (1:1), with your score, distance, time, speeds, peak g and the route's outline. Previewed before you share it.

## Trouble codes

- **Read codes:** stored, pending and permanent codes from the engine computer, and on many cars the automatic transmission.
- **Codes explained:** about 2,860 generic codes, each with what it means, how urgent it is, common causes and what to check.
- **Maker codes for your car:** over 300 manufacturer-specific codes across 33 makes, explained only for the models and years the maker's own documents name. [Which cars get which codes](CODE-SUPPORT.md).
- **Freeze frame:** the engine's readings at the moment a code was stored.
- **New codes while you drive:** checks every 30 seconds while connected and tells you quietly when a new code appears.
- **Code history:** every code your car has shown, with when it first and last appeared and when it went away, kept per car.
- **Code report:** save or share all your codes, freeze frames and checks for your mechanic.

## Deeper checks

- **Readiness monitors:** the engine computer's own emission checks and whether each has finished, with the check-engine light and calibration ID.
- **Codes recently cleared?** A used-car check: distance, warm-ups and engine time since the codes were last cleared. Small numbers can mean a fault was hidden before a sale.
- **Self-test results:** the engine computer's last test measurements against their limits, marked pass or fail, on CAN cars.
- **Codes from other modules:** ABS, power steering, instrument cluster, climate, body and more, at the addresses each maker uses. Airbag modules are never asked.
- **Search every address:** finds modules the app doesn't know your make has.
- **Older Fords and Mazdas:** module codes on 1996–2007 models, and the second network on pins 3 and 11 with adapters that support it.
- **1996–2000 Volvos:** reads Volvo's own modules on the 850, S70, V70, C70 and XC70, and the true mileage stored in the instrument cluster.
- **Module information:** each module's part number, supplier, versions and serial number, and whether it holds a different VIN from the car's.
- **What your car reports:** every standard reading your car offers, grouped by part of the car with its value now.
- **Custom readings:** add a reading the app doesn't list, by its request, address, formula and unit.
- **Adapter log:** what the app sent and what the car answered, to save or share.
- **Record and replay:** save what your car answers in a text file, then replay it later without the car, like the demo car.

## Maker readings and EV battery

- **Enhanced diagnostics:** readings makers added beyond standard OBD2, such as transmission temperature, oil temperature, oil life, gear and odometer, on Ford, Mazda, Toyota, Lexus, Subaru, Nissan, Infiniti, Honda, Acura, Hyundai, Kia, Genesis, GM, Holden, Jeep, Ram, Chrysler, Dodge, Alfa Romeo, Maserati, Mercedes-Benz, Peugeot, Citroën, DS, Mitsubishi, Range Rover, Opel, Vauxhall, Renault and older Volvos. Readings found by owners rather than the makers are marked as such.
- **EV battery:** the high-voltage battery's charge on hybrids and electric cars, and while charging, how fast it's going, about how many kW and when it'll reach 80 % or full, with a graph.
- **Owner-found EV readings:** extra battery readings on some models, such as the early Nissan Leaf and Renault Zoe, marked Unofficial.

## Battery

- **Battery with the ignition off:** voltage and roughly how charged it is, from the adapter, without waking the car.
- **Battery check at start-up:** how far the battery dips while starting, rated and kept so a weakening battery shows up early.
- **Overnight drain check (optional):** notes the voltage every 5 minutes overnight and says in the morning whether something is draining the battery.

## Alerts

- **Driving alerts:** a sound, vibration and notification for a hot engine, hot oil, a battery that isn't charging or is overcharging, or a low battery with the engine off.
- **New trouble code alerts:** quiet notifications, also on the Android Auto screen.
- **Can be turned off** under Diagnostics.

## VIN

- **Reads your VIN:** from the car, with the check digit verified, or typed in from your plate.
- **VIN details:** model, trim, body, engine, drive, transmission and where it was built, from NHTSA's vPIC data inside the app.
- **Hide VIN:** on by default. Keeps the VIN off the screen, reports, shared files and logs, or hides just the last six characters. Tap to see it on screen.

## Android Auto, widget and picture-in-picture

- **Android Auto:** your readings and trouble codes on the car's screen, drawn in your style, with the four readings you choose. Follows the car's day and night. Android Auto only lists apps installed from Google Play, and OBD2 Reader isn't on Google Play, so for now it doesn't appear there ([why](../README.md#android-auto)).
- **Home-screen widget:** live readings while connected; the last drive, battery reading and code check when not. Seven sizes, your choice of up to three readings, a Connect button, and it lights up near your redline or top speed.
- **Picture-in-picture (optional):** your readings in a small floating window over other apps.

## Settings, backup and updates

- **Diagnostics sections:** Car and connection, Deeper checks, Display and readings, and Help and feedback, each opening and closing.
- **Back up and restore:** settings, cars, history and recorded drives in one file you keep, to move to a new phone. Routes and VIN only if you choose.
- **Updates from inside the app:** checks GitHub about once a day, shows what's new, and downloads and installs with one tap.
- **New version notification:** a quiet notification when an update is out, even when the app isn't open. Never while connected to your car.
- **What's new since your version:** the changelog for just the versions after the one you have.

## Help and feedback

- **Built-in help:** getting connected, adapter types, if it won't connect, what codes it reads, battery status, Android Auto, your location and read-only.
- **Report a problem or suggest an improvement:** opens a short form with your app version and phone filled in, never your VIN or location.
- **Crash report:** if the app ever closes unexpectedly, it offers a report you can choose to save or share, without your VIN.
- **TalkBack:** switches and dials are read out with their names and values.

## Privacy and safety

- **Read-only:** anything that isn't a read is blocked. The app never clears codes and never talks to airbag modules.
- **Never commands the high-voltage system** on hybrids and electric cars.
- **No account, no tracking:** nothing is sent to the developer. The only internet use is the update check from GitHub.
- **Your location stays on your phone:** only saved in a drive you record with its route. The compass strip keeps none of it.
- **Your VIN stays on your phone:** VIN details are looked up inside the app, not online.
- **Drives are saved only when you choose** to record one, and left out of phone and Google backups.
- **Shared files are temporary copies,** deleted the next time the app opens.
- **Signed releases:** every release from 2.5.0 on is signed with the same certificate, listed in the README so you can check your download.
