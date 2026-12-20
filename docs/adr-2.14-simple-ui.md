# ADR: Simple dashboard with an Advanced boundary (2.14.0)

Method adopted from DrHazemAli/well-architected (read-only review): every boundary
answers object, contract, authority, scope, evidence, recovery; deterministic checks
where a decision can be tested.

- Object: Dashboard/Diagnostics presentation + drive recording.
- Contract: simple mode shows only speed (OBD/GPS/corrected), RPM, coolant, fuel
  estimate, CVT temperature, consumption, oil life, sharing toggle, language.
  One remembered Advanced toggle reveals everything else; no feature or data removed.
- Authority: presentation state is a single preference (`advanced_ui`) owned by
  MainSimple.kt; renderers must consult it instead of setting visibility ad hoc.
- Scope: UI visibility + auto-recording only. No OBD protocol, telemetry schema,
  or stored-data changes. Route coordinates stay on-device; telemetry = speeds only.
- Evidence: release build succeeds; `releases/latest` verified after publishing;
  in-car check pending (toggle, auto-record start/stop, CVT strip).
- Recovery: toggle back to Advanced restores the full UI instantly; recordings are
  ordinary drive files, deletable from Saved drives.
- Failure modes considered: renderers re-showing hidden views (guarded), manual stop
  retained through short reconnects (2.16.10), route opt-in independent from GPS permission,
  CVT read failing (strip clears failed values, never blocks live polling).
