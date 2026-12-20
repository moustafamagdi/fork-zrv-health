# Honda enhanced PIDs — research for ZR-V Health

## Engine oil follow-up for 2.16.16

The dedicated parked test in Vehicle details sends standard 015C and then
222666 to 18DA10F1, 18DA0EF1 and 18DA11F1. The original full probe still
uses DA10 only. The [OBDb signal set](https://github.com/OBDb/Honda-ZR-V/blob/bfb4faa7eb60958b5edc7abf603d74d8f2ce6f7f/signalsets/v3/default.json)
defines 8-bit fields at bit 88 and bit 112 after 62 26 66. Subtract 40 from
data[11] and data[14]. The [2025 support file](https://github.com/OBDb/Honda-ZR-V/blob/bfb4faa7eb60958b5edc7abf603d74d8f2ce6f7f/tests/test_cases/2025/command_support.yaml)
lists all three targets as unsupported for this request. NO DATA alone cannot distinguish
a missing signal from an adapter issue. A negative reply 7F 22 31 indicates that the
module rejected that request as out of range.

The regression tests use the first reply prefixes from the
[2015 Civic](https://github.com/OBDb/Honda-Civic/blob/590ddbf3c8fe0f58f1ad75ad77d03067072c8447/tests/test_cases/2015/commands/DA10.10.222666.yaml)
and [2012 Accord](https://github.com/OBDb/Honda-Accord/blob/49797004d4be0f5361e573b5f276e456d766d5a8/tests/test_cases/2012/commands/DA11.11.222666.yaml).
The two layouts differ. Keep both candidates out of telemetry used for alerts,
live temperature and trip logs until an independent engine oil reading confirms
a specific ZR-V layout across multiple temperatures.

## Original research

Written 2026-12-18. Target: **2025 Honda ZR-V 1.5 turbo petrol (Saudi)**,
ISO 15765-4 CAN 29-bit 500 kbaud, generic ELM327 "v2.1" clone (`OBDII`,
ATRV uncalibrated). Standard Mode 01 baseline: see `SUPPORTED_PIDS.md`
(fuel level `2F`, oil temp `5C`, fuel rate `5E`, odometer `A6` absent).
Research only — nothing here is implemented or verified on Moustafa's car
yet. Read-only line: no writes, no security access, no session control,
no resets/calibrations.

## Headline findings

1. **OBDb has a dedicated `Honda-ZR-V` signal set** with recorded
   test responses for model years 2023 and 2025. The 2025 car's
   recorded standard-PID support matches Moustafa's own scan PID-for-PID,
   and its hybrid commands (`DBEF` HV battery) are recorded
   **unsupported** — consistent with a petrol car. The 2023 recordings
   include hybrid data (`DBEF`, motor SOC) and must not be assumed to
   apply to the petrol car.
2. **Recorded working on a 2025 ZR-V (petrol-consistent):** odometer
   (two routes), fuel level in litres, estimated range, outside air
   temperature, misfire counters cyl 1–4, A/C clutch, knock control,
   VTEC switch/solenoid, brake switch/pressure. All plain service-`22`
   reads, no session/security evidence.
3. **Recorded NOT working on that 2025 ZR-V:** engine oil temperature
   (`22 2666`), maintenance-minder block (`22 7060`), old-addressing
   ATF temperature (`DA1D 22 2201`), A/C pressure (`22 2613` on old
   addressing), battery-sensor block was not in the 2025 supported list.
   CVT temperature on the newer TCM addressing (`DA1E`) is **untested**
   on ZR-V in OBDb (no `22xx` commands recorded for `DA1E`), but is
   recorded on petrol Civics 2016–2026 — the single most valuable probe.
4. **Tire pressures do not exist on this car** (indirect TPMS, GCC spec
   confirms). Do not display them.
5. The make-or-break unknown is the **clone adapter**: 29-bit header
   setting (`ATCP`+`ATSH`), receive filter (`ATCRA`), flow control
   (`ATFCSH/ATFCSD/ATFCSM`) and ISO-TP multi-frame reassembly. Clones
   often answer `OK` without delivering. Only a real addressed response
   proves it.

## Addressing convention

Honda enhanced data uses 29-bit UDS addressing:
request `18DA<target>F1`, response `18DAF1<target>` (F1 = tester).
OBDb shorthand `DA10` = ECM/PCM (`18DA10F1` → `18DAF110`),
`DA1E` = TCM, `DA60` = instrument cluster, `DA28` = VSA/ABS,
`DA26` = direct-TPMS module (older cars), `DA0E`/`DA11`/`DA1D` = older
PCM/TCM addressing, `DBEF`/`DA01` = HV battery (**hybrid only**).
Standard Mode 01 works via the functional address `18DB33F1`, which is
how the existing app already talks to the car.

Byte offsets below are OBDb bit indices (`bix`) / 8, i.e. offsets into
the **reassembled UDS response including the `62 <DID hi> <DID lo>`
header** (verified against OBDb test vectors). Subtract 3 for the
offset into the data after the header. Still verify on-car against a
known value (odometer/fuel) before trusting any single field.

Confidence ratings: **ZR-V25** = recorded on 2025 ZR-V (petrol-consistent);
**ZR-V23H** = recorded on 2023 ZR-V (hybrid present — caution);
**Petrol-relative** = recorded on same-platform petrol Honda
(Civic/CR-V/HR-V 1.5T era); **Unverified** = forum/legacy claim.

## Summary table, ranked by value × confidence

| # | Parameter | Module / request | Service+DID | Layout / formula | Confidence |
|---|---|---|---|---|---|
| 1 | Odometer | ECM `18DA10F1` | `22 2660` | bytes 43–45 u24, km; + engine run time bytes 46–47 s | ZR-V25 |
| 2 | Fuel level | Cluster `18DA60F1` | `22 7029` | bytes 12–13 u16, /100 → litres | ZR-V25 |
| 3 | CVT fluid temperature | TCM `18DA1EF1` | `22 2301` (also `2201`, `3083`) | byte 26, −40 → °C | Petrol-relative (Civic 2016–2026 recorded); untested on ZR-V |
| 4 | Misfire counters cyl 1–4 | ECM `18DA10F1` | `22 2663` | bytes 34–41, 4×u16 counts | ZR-V25 (semantics TBD) |
| 5 | Estimated range / outside temp | Cluster `18DA60F1` | `22 702A` / `22 7028` | range km; outside temp °F-encoded | ZR-V25 (7028), 702A in signal set |
| 6 | Odometer (cluster) | Cluster `18DA60F1` | `22 7022` | bytes 6–8 u24, labelled miles (US) — check km on Saudi car | ZR-V25 |
| 7 | A/C clutch (+ knock, VTEC) | ECM `18DA10F1` | `22 2610` / `2662` / `2612` | bits | ZR-V25 |
| 8 | Brake switch/pressure | VSA `18DA28F1` | `22 4004` / `4005` | pressure bars (add −25) | ZR-V25 |
| 9 | Battery-sensor voltage | ECM `18DA10F1` | `22 2681` | bytes 6–7 u16, /1000 → V (placement unconfirmed) | Petrol-relative; current/SoC in block, layout unpublished |
| 10 | Engine oil temperature | ECM `18DA10F1` | `22 2666` | byte 11 or 14, −40 → °C (variants) | **Recorded unsupported on 2025 ZR-V**; older Hondas only |
| 11 | Maintenance minder | Cluster `18DA60F1` | `22 7060` | 9×u16 fields, unit unknown | **Recorded unsupported on 2025 ZR-V** (supported 2023 ZR-V, HR-V 2025–26, Civic 2016/17/21/23) |
| 12 | A/C high-side pressure | ECM `18DA10F1`? | `22 2613` | bytes 15–16 u16, kPa | Unverified for 2019+ (old addressing only, unsupported ZR-V25) — hypothesis test |
| 13 | Tire pressures | — | — | **Do not exist (indirect TPMS)** | Confirmed absent |
| 14 | CVT degradation counter | TCM | unknown | — | No public DID found; do not invent |
| 15 | Oil life % | — | via `7060` only | — | Block unsupported on ZR-V25; keep v2 estimate |

## Per-parameter detail

### CVT fluid temperature (top probe)
- A real sensor exists: Honda service data (CR-V 1.5T L15BE, Civic)
  shows a CVTF temperature thermistor read by the TCM, DTCs
  P0711/P0712/P0713/P0714, and HDS parameter "CVTF Temperature".
- OBDb petrol Civic: TCM `DA1E`, service `22`:
  - DID `2301`: transmission fluid temp byte 26 (bix 208), `val−40` °C;
    same block carries vehicle speed, engine speed, input shaft speed,
    MAP, barometric pressure — good cross-checks in one read.
  - DID `2201`: "variant 4", same byte/formula.
  - DID `3083`: byte 14 (bix 112), `val−40` °C.
  - DID `3086`: transmission gear (P/D1–D9/N/R map) — stepped-gear
    display value, not a ratio.
  - Recorded test responses for `DA1E` DIDs on Civic model years
    2016, 2017, 2019, 2020, 2022–2026 (petrol 1.5T generations
    included; OBDb year ranges mix hybrid years, so treat as
    petrol-relative, not petrol-proven for every year).
- On ZR-V: `DA1E` answers standard PIDs in the 2025 recording, but no
  enhanced `22xx` TCM command was recorded — untested, not disproven.
  Old-addressing `DA1D 22 2201` ATF temp is recorded unsupported.
- No public Torque Pro Honda 1.5T custom-PID pack with these DIDs was
  found; Torque's equation variables also fit long Honda blocks poorly.
  Car Scanner has internal Honda profiles (definitions unpublished) —
  useful only to validate adapter+car enhanced access.
- Sanity range: cold soak ≈ ambient/coolant; warm driving roughly
  70–110 °C, rising slowly vs coolant. If the byte tracks coolant
  exactly, it's the wrong field.

### Engine oil temperature / oil life
- DID `2666` on ECM `DA10`, variants at byte 11 (bix 88) and byte 14
  (bix 112), `val−40` °C. Recorded on older Hondas (Civic 2015 test
  case; HR-V/CR-V signal sets carry it without recent test cases) and
  **recorded unsupported on the 2025 ZR-V** — the petrol ZR-V likely
  has no oil-temp sensor exposed, or uses a different DID. One cheap
  probe to confirm on Moustafa's car; expect `7F 22 31`.
- Oil life / maintenance minder: cluster DID `7060` carries nine u16
  fields (oil & filter bix 112, spark plugs/valves 128, general
  inspection 208, tire rotation 224, cabin filter 240, transmission
  fluid 256, coolant 288, brake fluid 320, air cleaner 336), unit
  unknown (likely distance/time-to-due encoding, undecoded).
  Recorded supported: ZR-V 2023, HR-V 2025–2026, Civic 2016/2017/
  2021/2023. **Recorded unsupported: ZR-V 2025.** Saudi-market cars may
  simply not populate it (dealer-interval market). Keep the v2
  estimated oil life; one probe to confirm.
- Never send maintenance reset/write functions.

### Odometer
- ECM `DA10 22 2660`: bytes 43–45 u24 km + run time. Recorded ZR-V
  2023 + 2025, Civic 2015–2026, CR-V/HR-V. Multi-frame (≥48 bytes).
  This replaces manual odometer entry if the clone handles ISO-TP.
- Cluster `DA60 22 7022`: bytes 6–8 u24, OBDb unit miles (US cluster);
  recorded ZR-V 2025. On a Saudi km car verify scale against dash —
  may already be km.
- Standard `01 A6` is absent on Moustafa's car (Civic supports it;
  market difference — do not assume transfer).

### Fuel level
- Cluster `DA60 22 7029`: bytes 12–13 u16, /100 litres. Recorded ZR-V
  2023 + 2025 with real values (4.0–52.2 L in test cases — 57 L tank
  plausible), Civic 2016–2026, CR-V 2017–2027, HR-V 2020–2026.
  Multi-frame (~57-byte block). Sanity: ≤ ~57 L, tracks gauge,
  jumps up after fill-up. This upgrades v2 fuel calibration from
  estimate-only to measured level + estimated flow.
- Engine DID `2678` contains raw fuel-level data (Civic), layout
  undecoded — fallback capture-and-diff only.
- Standard `01 2F` absent on this car.

### Misfire counters
- ECM `DA10 22 2663`: cyl 1–4 u16 at bytes 34–35/36–37/38–39/40–41.
  Recorded ZR-V 2023 + 2025, Civic 2015–2026.
- **Semantics undocumented** (live window vs since-start vs cumulative
  history). Log across restarts/drives before labelling in-app.
- Free alternative: standard Mode `06`, MID `A2`–`A5` (cyl 1–4),
  TID `0B` EWMA ~10 cycles / `0C` last-current cycle (SAE table;
  Honda population on Saudi ZR-V unverified, some sources swap
  0B/0C). Testable with existing functional addressing, no header
  change: send `06A2`…`06A5`.

### Tire pressures — confirmed absent
GCC ZR-V spec lists **indirect TPMS**; Honda's indirect system lives
in the VSA unit, infers under-inflation from wheel speeds/resonance,
no tire sensors, no pressure value in any module. OBDb direct-TPMS
entries (`DA26 22 6001` pressures/temps in the ZR-V signal set) belong
to other-market/direct systems — recorded support does not include
the Saudi petrol car; expect no answer. VSA `DA28` DIDs `4036`–`4039`
(Civic) hold indirect-TPMS warning history (wheel speeds at warning,
cause, mileage), undecoded, low value. Never trigger TPMS
calibration writes.

### Battery current / SoC sensor
- Hardware exists (negative-terminal sensor, LIN to ECM; 2022–2025
  Civic/CR-V/HR-V part family). ECM DID `2681` block contents list
  battery current, estimated resistance, estimated temperature,
  voltage — but only voltage is decoded (bytes 6–7, /1000 V,
  placement "not confirmed" per OBDb; reads ~0.1 V below module
  voltage, 14.4–14.6 V charging). Current/SoC offsets unpublished.
- Path: capture raw `22 2681` under load changes (lights/blower/
  defogger, crank, charge taper) and correlate; validate vs clamp
  meter if possible. Until then PID `42` remains the battery source.
- Hybrid trap: `DBEF`/`DA01` DID `202A` SoC etc. are traction-battery
  values — meaningless on petrol. Never send battery-sensor reset.

### A/C pressure
- One high-side sensor only; no suction-pressure sensor exists.
- DID `2613` bytes 15–16 kPa is old-addressing (`DA0E` 2012–2018,
  explicitly not supported 2019–2026 Civic; unsupported ZR-V25).
  Trying `22 2613` on `DA10` is a hypothesis, evidence weak.
  A/C clutch bit (DID `2610`, ZR-V25 supported) is confirmed and can
  correlate any pressure candidate. Plausibility only: ~500–700 kPa
  static hot, ~800–1,500 kPa running.

### Gear / ratio / CVT degradation
- Gear display value: `DA1E 22 3086` (Civic) and input/secondary
  shaft speeds in `2301`/`2322` blocks — ratio can be derived from
  shaft speeds if both answer. No CVT degradation/fluid-deterioration
  counter DID found in any public source; Honda HDS may expose one,
  but do not invent a DID. Fluid condition stays time/km-based.

### Other recorded ZR-V25 enhanced data
Knock control + VTC duty (`2662`), air/gas ratio (`2611`), active
cylinders (`2615`), VTEC switch/solenoid (`2612`), generator/A/C
clutch (`2610`), brake switch/pressure (`DA28 4004/4005`), outside
air temperature (`DA60 7028`, °F-encoded — fills the missing ambient
temp), estimated range (`702A`). Knock control trend is a nice
fuel-quality/health signal for v3.

## ELM327 clone feasibility

Genuine ELM327 model: `ATSP7` = ISO 15765-4 29-bit 500 kbaud.
29-bit header is split: `ATCP18` (priority bits) + `ATSHDA10F1`
(24-bit remainder); receive filter full ID `ATCRA18DAF110`;
flow control `ATFCSHDA10F1` + `ATFCSD300000` + `ATFCSM1`.
With `ATCAF1`/`ATCFC1` (defaults) a genuine chip auto-sends flow
control and reassembles ISO-TP multi-frame replies (length line +
numbered lines). All the valuable blocks (`2660`, `2663`, `7029`,
`7060`, `2681`) are multi-frame — reassembly is make-or-break.

Clone reality: "v2.1" strings on generic adapters are routinely fake
(copied v1.4-era firmware); `OK` to `ATSH/ATCRA/ATFC*` does not prove
delivery; `BUFFER FULL` on long replies and app-side truncation are
documented. Mitigations: `ATS0`, `ATL0`, `ATH0` after debugging,
`ATAL` (often `?` on clones), one DID at a time, slow polling.
Restore functional-address state afterwards (`ATWS` or reset
header/filter) so Mode 01 polling keeps working.

Verdict: plausible, unproven for this adapter. If addressed requests
never land or multi-frame always truncates, the fix is a known-good
adapter (STN-based OBDLink class or genuine ELM327) — no app-side
workaround. Car Scanner's Honda profile answering enhanced data with
this clone would be strong evidence the clone's header/FC works.

## Licensing / attribution

OBDb data is **CC BY-SA 4.0**; every repo README asks product builders
to contact **obdb@clutch.engineering before launch** and join the
Pelican Discord. Using a handful of DID definitions verified on-car
is different from shipping their database, but if ZR-V Health is ever
published: credit OBDb/Pelican, share-alike obligations apply to
adapted data, and email them first. Personal use: still credit in
repo README.

## Safe on-car probe plan

Rules: parked, handbrake, engine idling warm (or ignition-on for
cluster reads), one parameter at a time, log raw request/response
with headers on (`ATH1`), abort on any warning light, unexpected
behaviour, or `7F … 33` security response (log it, do not retry with
session/security commands — out of scope). Read-only `22`/`06` only.

Setup sequence (per module): `ATZ, ATE0, ATL0, ATS0, ATH1, ATSP7,
ATCP18, ATSHDAxxF1, ATCRA18DAF1xx, ATFCSHDAxxF1, ATFCSD300000,
ATFCSM1`, then the request. If `ATSHDAxxF1` returns `?`/silence, try
`ATSH18DAxxF1` once. Restore with `ATWS` after.

Probe order:
1. **Odometer** `DA10 222660` — proves header+FC+multi-frame in one
   shot; bytes 43–45 must equal dash km. Also try cluster
   `DA60 227022` (check km vs miles scale).
2. **Fuel level** `DA60 227029` — bytes 12–13 /100 must be ≤57 L and
   match gauge fraction; repeat after a fill-up.
3. **CVT temperature** `DA1E 222301` (then `222201`, `223083`) —
   byte 26 −40; cold ≈ ambient, warm idle rising slowly, clearly
   below coolant at first. Cross-check block's speed/RPM/MAP fields
   against known idle values to confirm layout.
4. Misfires `DA10 222663` + Mode `06A2`–`06A5` — expect zeros/small;
   log across restarts for semantics.
5. Outside temp/range `DA60 227028/22702A`; A/C clutch `DA10 222610`
   toggling with A/C button.
6. Battery block capture `DA10 222681` under load changes (raw log
   only, no display yet).
7. Confirm-absent probes (expect `7F 22 31`): oil temp `DA10 222666`,
   maintenance `DA60 227060`, A/C pressure `DA10 222613`.
8. TPMS `DA26 226001` — expect silence/NRC on indirect car; one try
   only, no calibration anything.

Expected ranges: odometer = dash exactly; fuel 0–57 L; CVT temp
ambient→~70–110 °C warm; misfires 0 at healthy idle; battery-sensor
voltage ≈ PID 42 −0.1 V; outside temp ≈ dash ambient.

## Addendum from parallel research threads (2026-12-18)

- **CVT temp corroboration + offset conflict:** UltraGauge's Honda CAN
  supplement publishes a CVT code containing `222301` with math
  equivalent to `value − 40` °C (TXD `00EF222301`, MTH `00010001FFD8`),
  independently corroborating DID + scaling — but its byte position
  (`RPOS: 0x1808`) does not obviously match OBDb bits 208–215. Resolve
  from raw reply; OBDb's own note: "placed by position and range, not
  confirmed against a standard reading; rises through each drive while
  byte 25, its sensor voltage, falls." Civic recorded values 35–71 °C.
  Source: https://ultra-gauge.com/ultragauge/support/UG-MX1.4-Supplement.pdf
- **The famous `222201` is the wrong PID here:** real on older
  Honda/Acura automatics (OBDLink example: 2011 Odyssey), recorded
  not-supported on modern Civics and on ZR-V 2023/2025. Do not use.
- **Derived pulley ratio:** input-shaft rpm (`2301` bix 72) ÷
  secondary-shaft rpm (`2322` bix 72 or 120); OBDb notes ratios
  0.42–2.0 and secondary ≈41 rpm per km/h on Civic. Derived estimate
  only, suppress at standstill. No confirmed current-gear DID for
  2025 ZR-V (gear DIDs `2221`/`2612`/`3086` all negative/legacy).
- **7060 recorded values** (2023 ZR-V hybrid, 1 case): oil 597,
  transmission fluid 604, coolant 2794, inspection/tyre 9999
  (sentinel). HR-V 2025/26 all 9999. Unit unknown — not percent,
  not proven days/km. UltraGauge lists an "Oil Life remaining %"
  Honda gauge but publishes no code for it.
- **Cluster odometer unit:** OBDb labels `7022` miles, but recorded
  2025 ZR-V values (17,755–17,796) track PCM km (17,725) — treat as
  km on the Saudi car after dash cross-check.
- **More recorded 2025 ZR-V values:** knock control 0.494
  (`2662` bix 80, raw×2/255), misfires all zero (8 cases), brake
  pressure 0–11 bar, outside temp 16–23 (labelled °F, magnitude °C).
- **DI fuel pressure** `DA10 22 268E` (bix 48/64, raw×10 kPa):
  recorded Civic 2018–2026 (2.5–18.2 MPa), untested ZR-V — good
  extra probe alongside `2681` raw capture.
- **Licensing specifics:** OBDb using-it page: free for free/paid
  products; credit line "Vehicle data from the OBDb
  (obdb.clutch.engineering), licensed CC BY-SA 4.0"; share-alike
  covers the data and changes to it, not app code; bundled data must
  not be encrypted; register the app and send fixes back.
  https://obdb.clutch.engineering/using
- No Honda CVT degradation counter, oil-life %, or decoded 12V
  battery current/SoC exists in any OBDb Honda set or community
  source found. Nissan degradation PIDs must not be transferred.

## Sources

- OBDb Honda-ZR-V signal set + recorded test cases (2023/2025):
  https://github.com/OBDb/Honda-ZR-V
- OBDb Honda-Civic / CR-V / HR-V / Accord signal sets:
  https://github.com/OBDb/Honda-Civic ,
  https://github.com/OBDb/Honda-CR-V ,
  https://github.com/OBDb/Honda-HR-V ,
  https://github.com/OBDb/Honda-Accord
- Pelican parameter pages: https://pelican.clutch.engineering/cars/honda/civic ,
  https://pelican.clutch.engineering/cars/honda/cr-v
- Honda CVTF sensor service data (CR-V 1.5T L15BE, P0711):
  https://lemon-manuals.la/Honda/2019/CR-V%20Touring%2C%20Eng%20CD%20L15BE%2C%20AWD/Repair%20and%20Diagnosis%20%28Single%20Page%29/Transmission/Automatic%20Trans/Continuously%20Variable%20Transmission%20%28CVT%29%20-%20Advanced%20Diagnostics%20%28Except%20Hybrid%29/Advanced%20Diagnostics/DTC%20P0711%28CVT%20%28TCM%29%29/
- Indirect TPMS (Honda job aid; GCC ZR-V spec):
  https://oemdtc.com/tsb/10099041/ ,
  https://www.autopediame.com/uae/en/cars/details/8431/honda-zr-v-lx-3-2024/lx-3
- Mode 06 misfire MID/TID table:
  https://www.purefjcruiser.com/docs/2007 Toyota FJ Cruiser Repair Manual/1GR-FE Engine Control System/SFI System/005004.pdf
- Battery sensor hardware/LIN: https://www.yourspec.com/bosch-battery-sensor-basic-reverse-engineering/
- ELM327 clones/headers/flow control:
  https://en.wikipedia.org/wiki/ELM327 , https://carscan.app/en/adapters/ ,
  https://ftp.pingwho.org/pub/gentoo/ftp/documentation/Electronics/Datasheet/OBD-II/Elm%20Electronics%20ELM327%20v2.1.pdf
- Honda 29-bit addressing example (hybrid/EV, addressing only):
  https://www.techinfo.honda-eu.com/sites/default/files/2024-08/eny1bms_en_001.pdf

## Open gaps

CVT temp on ZR-V TCM (untested), `2681` current/SoC layout, `2663`
counter semantics, `7060` field encoding, A/C pressure on `DA10`,
Mode 06 population on Saudi ZR-V, and whether this specific clone
implements CP/SH/CRA/FC + multi-frame. All resolvable only by the
probe plan above.
