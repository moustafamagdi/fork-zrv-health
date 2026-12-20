# Honda ZR-V petrol — verified standard OBD-II PIDs

Source: OBD2 Reader car scan sent by Moustafa on 2026-12-18.
Car profile: 2025 Honda ZR-V 1.5 turbo. Protocol: ISO 15765-4 CAN (29-bit, 500 kbaud).
Adapter: unbranded generic ELM327 Bluetooth adapter named `OBDII`, reporting ELM327 v2.1.

## Supported Mode 01 PIDs

01, 03, 04, 06, 07, 0B, 0C, 0D, 0E, 11, 13, 15, 1C, 1F, 21, 23, 24,
2E, 30, 31, 33, 3C, 41, 42, 43, 44, 47, 49, 4A, 4F, 51, 55, 56, 66,
67, 68, 6C, 70, 72, 9F.

Key groups for the health tracker:

- Cooling: 67 (coolant-temperature sensors).
- Intake/turbo: 0B MAP, 33 barometric pressure, 66 MAF sensor,
  68 intake-air-temperature sensors, 70 boost-pressure control,
  72 wastegate control.
- Fuel/combustion: 03 fuel-system status, 06/07 short/long fuel trim,
  15 downstream O2, 23 fuel-rail pressure, 24 wide-range O2/lambda,
  2E commanded EVAP purge, 44 commanded equivalence ratio,
  55/56 secondary O2 trims.
- Engine/drivability: 04 calculated load, 0C RPM, 0D speed,
  0E timing advance, 11 throttle, 43 absolute load, 47 throttle B,
  49/4A accelerator pedal D/E, 6C commanded throttle.
- Electrical: 42 control-module voltage. Prefer this over adapter `ATRV`:
  this adapter reported an implausible 17.2–17.3 V while running.
- Diagnostics/history: 01/41 monitor status, 1F run time,
  21 distance with MIL on, 30 warm-ups since codes cleared,
  31 distance since codes cleared, 3C catalyst temperature.

## Important standard PIDs not in the scan

- 05 single coolant temperature (use 67 instead).
- 0F single intake-air temperature (use 68 instead).
- 10 single MAF airflow (use 66 instead).
- 2F fuel level.
- 46 ambient-air temperature.
- 5C engine-oil temperature.
- 5E engine fuel rate.
- A6 odometer.

Fuel level, oil temperature, CVT temperature and odometer therefore need
Honda-specific commands, manual entry, or estimation; do not present them
as verified standard readings.

## Observed baseline on 2026-12-18

- Cold/warming idle: 970 rpm, coolant shown as 52 °C.
- Warm idle: about 750 rpm.
- Throttle body: 15% at idle.
- Calculated load: about 21–25% at idle; absolute load about 19%.
- MAP: about 19–21 kPa at idle; barometric pressure 93 kPa.
- Timing advance: about 3–4.5 degrees at warm idle.
- Fuel-rail pressure: 3,650 kPa at idle.
- Lambda: 0.99 at idle.
- Catalyst temperature: 290 °C while warming/idling.
- No stored or pending engine trouble codes in that check.

## Live values shown on 2026-12-18 at 13:37

After 10.9 minutes run time, at idle:

- RPM 739; speed 0; throttle 15%; calculated load 23%; absolute load 20%.
- Timing advance 2.0 degrees; coolant temperature shown as 70 °C.
- Throttle B 15%; accelerator pedal D 20%, E 10%.
- Short-term fuel trim +0.8%; long-term fuel trim −2.3%.
- Wide-range O2 lambda 1.02; commanded lambda 1.01; downstream O2 0.64 V.
- Fuel-rail pressure 3,560 kPa; fuel system closed loop; fuel type petrol.
- MAP 21 kPa; catalyst temperature 287 °C.
- Control-module voltage 14.53 V while running.

Supported PIDs shown grey because the upstream app does not read them yet
include 6C, 13, 55, 56, 68, 66, 33, 70, 72, 2E, 01, 41, 21, 31, 30,
1C, 4F and 9F. Adding decoders for 66/68/70/72 is a clear early win for
the ZR-V fork.
