# Implementation plan

Dec 12, 2026 · @Madhav

## Plan at a glance

Public launch on Android and iOS in the week of 26 July 2027: about 30 weeks from a 4 January 2027 start, in 13 two-week sprints after a 3-week spike phase. Smart wake ships with Wear OS and Apple Watch. Other brands follow after launch.

| Item | Plan |
| --- | --- |
| Start | Mon 4 Jan 2027 |
| Cadence | 2-week sprints (Mon–Fri), planning Monday, demo + retro on the second Friday |
| Phases | P0 spikes (3 wk) → P1 reliable alarm (8 wk) → P2 watch + rule-based smart wake (8 wk) → P3 ML integration (4 wk) → P4 beta (6 wk) → launch |
| Parallel track | ML data and training runs from week 4, so the model is ready when P2 ends |
| Gates | G0 22 Jan · G1 19 Mar · G2 14 May · G3 11 Jun · Launch readiness 23 Jul |
| Scope at launch | F1–F7 and F10 from D1; Wear OS (incl. Pixel Watch, Galaxy Watch via Health Services) and Apple Watch; history import |
| After launch | Samsung Sensor SDK, Garmin, optional cloud sync (P5) |

**Team assumed** (about 5.5 full-time people)

| Role | Allocation | Owns |
| --- | --- | --- |
| Android + Wear OS lead (AND-1) | 1.0 | Alarm execution, Wear OS app, Android architecture |
| Android engineer (AND-2) | 1.0 | Features, database, Health Connect, UI |
| iOS + watchOS lead (IOS-1) | 1.0 | AlarmKit, watchOS smart-alarm session, iOS architecture |
| iOS engineer (IOS-2) | 1.0 | Features, persistence, HealthKit history, UI |
| ML engineer (ML) | 1.0 from week 4 | Datasets, features, models, export, parity tests |
| QA and test automation (QA) | 0.5 | Reliability rig, device lab, failure injection |
| Product designer (DES) | 0.5 for P1–P2, then 0.25 | Design system, flows, ringing UI |

Estimates in this plan are ideal engineer-days (d) for one person, before review and meetings. Sprint capacity is planned at 7 d per full-time engineer per 10-day sprint, so there is room for bugs, reviews and support.

**If the team is smaller:** a solo developer or a pair should build Android + Wear OS first and treat iOS as a second release. With 1–2 people, expect roughly 9–12 months to an Android launch. The phase order and gates stay the same.

## Timeline

&#91;embedded content: delivery timeline · Jan–Jul 2027, gates G0–G3\]

Each gate must pass before the next phase starts. ML training runs from late January, so a model is ready when the watch pipeline passes G2.

## Workstreams and owners

There are six workstreams. Each has one owner who is accountable for its gate criteria, even when others contribute.

| Workstream | Owner | Contributors | Delivers |
| --- | --- | --- | --- |
| WS1 Alarm core (both platforms) | AND-1 + IOS-1 | QA | Scheduler, ringing, recovery, permissions; the reliability rig results |
| WS2 App features and UI | AND-2 + IOS-2 | DES | Alarm list and editor, settings, onboarding, night summary, design system |
| WS3 Watch apps and wearable adapters | AND-1 (Wear OS), IOS-1 (watchOS) | AND-2, IOS-2 | Watch apps, `WearableProvider` adapters, WindowPlan arm/ack, sensing |
| WS4 Shared core logic | AND-1 (reviewer: IOS-1) | ML | Domain models, processing, decision engine, `shared-spec` golden cases |
| WS5 Sleep intelligence | ML | AND-1, IOS-1 for on-device runtime | Datasets, features, models, export, parity tests, evaluation report |
| WS6 Quality, release and compliance | QA | All | CI, device lab, failure injection, store listings, privacy declarations |

WS4 matters most for keeping the two platforms aligned. The Android and iOS implementations of the decision engine are written in the same sprint, against the same `decision-cases.json`, and reviewed across platforms.

## Phase 0 · Spikes (4–22 Jan 2027)

The goal is to answer the five open questions with throwaway prototypes before writing production code. Each spike ends in a one-page go/no-go note. Spike code is not merged into the product.

| ID | Task | Owner | Est. | Exit criterion |
| --- | --- | --- | --- | --- |
| S0.1 | Repos, CI skeleton (build + unit tests on PR), branch protection, issue tracker, sprint board | QA | 2 d | Empty apps build green on both platforms |
| S0.2 | **Spike 1:** watchOS smart-alarm session fires early → can the suspended iPhone app ring through AlarmKit within 5 s? | IOS-1 | 5 d | Yes/no with measured latency over 10 tries; decision on iOS early-wake UX |
| S0.3 | **Spike 2:** Galaxy Watch through Health Services only: HR and accelerometer in a 30-min window | AND-1 | 4 d | Data rate and gaps recorded on Galaxy Watch and Pixel Watch; decide whether to file the Samsung partner request now |
| S0.4 | **Spike 3:** exact alarm at window start on Samsung, Xiaomi and Pixel phones, screen off, overnight | AND-2 | 4 d (incl. 3 nights) | Measured fire delay per OEM; list of battery settings needed |
| S0.5 | **Spike 4:** App Store posture: read guidelines; prepare review notes for the nightly smart-alarm session; TestFlight build with the session | IOS-2 | 2 d | Written risk call; TestFlight build accepted for testing |
| S0.6 | **Spike 5:** Garmin: check Connect IQ background limits and the developer-program status | AND-2 | 1 d | Note: in or out for P5 |
| S0.7 | Watch battery cost of a 30-min window (HR + motion) on Pixel Watch, Galaxy Watch, Apple Watch | AND-1, IOS-1 | 3 d (incl. nights) | Drain % per model recorded; window length confirmed or cut |
| S0.8 | Dataset licence check: Walch (PhysioNet), DREAMT, MESA (NSRR) for commercial model training | ML | 3 d | Licence table; at least one dataset cleared, or a plan B |
| S0.9 | Design: core flows wireframes (create alarm, ringing, arm tonight, night summary) | DES | 5 d | Wireframes reviewed by the team |

**Gate G0 (22 Jan):** all spike notes written; scope for launch confirmed or cut; the Samsung partner request is filed now if spike 2 says it is needed.

## Phase 1 · Reliable alarm (25 Jan – 19 Mar, sprints 1–4)

The goal is a plain alarm clock on both platforms that never misses, with no watch and no ML yet. About 90 d of planned work against about 112 d of capacity. The rest is reserved for bugs the reliability rig will find.

| ID | Task | Owner | Est. | Sprint | Depends on |
| --- | --- | --- | --- | --- | --- |
| 1.1 | Android modules per D11, Hilt, version catalog, ktlint/detekt, StrictMode in debug | AND-1 | 3 d | 1 | S0.1 |
| 1.2 | Domain: `Alarm`, `Schedule.nextOccurrence(now, tz)`, value objects | AND-1 | 4 d | 1 | 1.1 |
| 1.3 | Shared recurrence golden cases in `shared-spec` (DST jumps in other zones, leap day, time-zone change, midnight edge) | AND-1 + IOS-1 | 2 d | 1 | — |
| 1.4 | Room schema v1 (`alarm`, `alarm_occurrence`, `user_prefs`, `alarm_execution`), SQLCipher, migration test harness, JSON alarm mirror | AND-2 | 5 d | 1–2 | 1.1 |
| 1.5 | `AlarmScheduler`: `setAlarmClock`, `USE_EXACT_ALARM`, receivers for boot, locked boot, time set, time zone, package replaced, permission change | AND-1 | 6 d | 2 | 1.2, 1.4 |
| 1.6 | Ringing: full-screen activity, short ringing service, audio focus, volume ramp, vibration, fallback sound, snooze/dismiss from notification | AND-1 | 6 d | 2–3 | 1.5 |
| 1.7 | Design system in Compose (tokens, components, motion) | AND-2 | 4 d | 2 | 1.24 |
| 1.8 | Alarm list and editor in Compose, optimistic toggle with rollback | AND-2 | 6 d | 2–3 | 1.4, 1.7 |
| 1.9 | Permission onboarding and persistent warnings (exact alarm, full-screen intent, notifications, battery optimisation) | AND-2 | 4 d | 3 | 1.5 |
| 1.10 | Daily self-check worker (compare DB with `getNextAlarmClock()`, repair) | AND-1 | 2 d | 3 | 1.5 |
| 1.11 | Export and delete-all data | AND-2 | 2 d | 4 | 1.4 |
| 1.12 | Baseline Profile, Macrobenchmark startup and frame tests in CI | AND-2 | 2 d | 4 | 1.8 |
| 1.13 | iOS workspace and Swift packages per D11, SwiftLint | IOS-1 | 3 d | 1 | S0.1 |
| 1.14 | Domain port to Swift; passes the shared recurrence cases | IOS-2 | 3 d | 1 | 1.3, 1.13 |
| 1.15 | Persistence: GRDB + SQLCipher, schema v1, migrations, JSON mirror | IOS-2 | 5 d | 1–2 | 1.13 |
| 1.16 | AlarmKit wrapper: authorisation, schedule/cancel, weekly recurrence mapping, `alarmUpdates`, reconciliation at launch | IOS-1 | 6 d | 2 | 1.14, 1.15 |
| 1.17 | Ringing presentation: AlarmKit attributes, stop and snooze App Intents, custom sounds | IOS-1 | 5 d | 3 | 1.16 |
| 1.18 | Design system in SwiftUI | IOS-2 | 4 d | 2 | 1.24 |
| 1.19 | Alarm list and editor in SwiftUI | IOS-2 | 6 d | 2–3 | 1.15, 1.18 |
| 1.20 | Onboarding, AlarmKit authorisation, warnings; export and delete | IOS-2 | 4 d | 3–4 | 1.16 |
| 1.21 | Crash reporting with allowlist scrubbing (no health data) on both platforms | AND-1, IOS-1 | 2 d | 4 | — |
| 1.22 | Reliability rig v1, Android: phones on USB, random schedules, reboot, kill, Doze, detect ring via logcat | QA | 6 d | 2–4 | 1.6 |
| 1.23 | Reliability test protocol for iOS (scripted manual runs + XCUITest where AlarmKit allows) | QA | 4 d | 3–4 | 1.17 |
| 1.24 | Visual design: tokens, components, hi-fi alarm list, editor, ringing screen | DES | 8 d | 1–2 | S0.9 |

**Gate G1 (19 Mar):**

- Rig: 1,000 scheduled fires per platform across reboot, Doze, killed process and time-zone change, with **zero misses** and fire latency recorded.
- Recurrence golden cases pass on both platforms.
- Cold start and frame targets from D9 met on the reference Android device; iOS launch metric recorded.
- Internal build used as the team's daily alarm for the last sprint.

## Phase 2 · Watch link and rule-based smart wake (22 Mar – 14 May, sprints 5–8)

The goal is end-to-end smart wake on Wear OS and Apple Watch using a rule-based estimator, so the whole pipeline, the UX and the failure handling are proven before ML arrives. Dogfood nights start on 19 April, so 30 nights are logged by the gate.

| ID | Task | Owner | Est. | Sprint | Depends on |
| --- | --- | --- | --- | --- | --- |
| 2.1 | `provider/api`: `WearableProvider`, `CapabilitySet`, `ProviderError`, fakes for tests | AND-1 | 3 d | 5 | G1 |
| 2.2 | Swift `ProviderAPI` mirror | IOS-1 | 2 d | 5 | 2.1 |
| 2.3 | Processing (Kotlin): reorder buffer, dedupe, 30 s epoch aggregator, coverage, quality scorer | AND-1 | 6 d | 5–6 | 2.1 |
| 2.4 | Processing (Swift) port, same fixtures | IOS-2 | 5 d | 6 | 2.3 |
| 2.5 | Decision engine (Kotlin) + 60 or more golden cases in `decision-cases.json` | AND-1 | 4 d | 5 | 1.2 |
| 2.6 | Decision engine (Swift); passes the same cases | IOS-1 | 3 d | 6 | 2.5 |
| 2.7 | Rule-based estimator: Python reference (motion counts + HR vs. night baseline) and spec | ML | 4 d | 5 | S0.8 |
| 2.8 | Rule-based estimator ports (Kotlin, Swift), parity tests against Python outputs | AND-2, IOS-2 | 2 d each | 6 | 2.7 |
| 2.9 | Wear OS app: Health Services capability check, HR via MeasureClient, accelerometer, exact alarm at window start, short health-type foreground service, re-arm on boot | AND-1 | 8 d | 6–7 | 2.3, S0.3 |
| 2.10 | Wear OS wrist ringer; early-wake event makes the phone ring through the alarm path | AND-1 | 3 d | 7 | 2.9, 2.11 |
| 2.11 | Data Layer messaging: WindowPlan arm/ack, wake event, morning batch upload, idempotent event ids | AND-2 | 5 d | 6 | 2.1 |
| 2.12 | watchOS app: smart-alarm `WKExtendedRuntimeSession` scheduling, HealthKit HR, Core Motion, haptic ring | IOS-1 | 8 d | 6–7 | 2.4, S0.2 |
| 2.13 | WatchConnectivity plan, event and morning batch | IOS-2 | 4 d | 7 | 2.2 |
| 2.14 | "Arm tonight" UX: watch complication, bedtime reminder, armed/not-armed status on phone | AND-2, IOS-2 | 3 d each | 7 | 2.11, 2.13 |
| 2.15 | DB schema v2 (devices, capabilities, permissions, sessions, epochs, estimates, decisions, feedback) + migration tests | AND-2, IOS-2 | 3 d each | 5 | 1.4, 1.15 |
| 2.16 | Devices screen: link, capabilities, connection and freshness status | AND-2, IOS-2 | 3 d each | 7 | 2.14 |
| 2.17 | Night summary and morning feedback screens | AND-2, IOS-2 | 4 d each | 8 | 2.15 |
| 2.18 | Night replay harness: recorded nights through the pipeline, deterministic output | QA + AND-1 | 3 d | 7 | 2.3, 2.5 |
| 2.19 | Failure injection suite: disconnect, kill watch app, revoke permissions, low watch battery, clock change in window | QA | 5 d | 7–8 | 2.10, 2.12 |
| 2.20 | Visual design: arm flow, devices, night summary, watch screens | DES | 6 d | 5–6 | — |
| 2.21 | Dogfood: every team member runs smart wake nightly from 19 Apr; bugs triaged each morning | All | — | 7–8 | 2.10, 2.12 |

**Gate G2 (14 May):**

- At least 30 logged nights per platform; no deadline ever late; every early wake has a logged reason code.
- All golden decision cases pass on both platforms; replay harness green.
- Watch drain per window within the per-model targets set in S0.7.
- Every failure in the injection suite ends with the deadline ringing.

## Phase 3 · ML estimator (data track from 25 Jan; integration 17 May – 11 Jun, sprints 9–10)

The ML engineer works in parallel from P1, so a trained, evaluated and exported model is ready when G2 passes. P3 itself only swaps the rule-based estimator for the model behind the same `SleepEstimator` interface. The rule-based estimator stays in the app as the fallback.

**Data and training track (ML, sprints 1–8)**

| ID | Task | Est. | Sprint | Output |
| --- | --- | --- | --- | --- |
| 3.1 | Set up `ml/` repo: environment, data manifests (no raw data in git), subject-level split registry, leakage test | 3 d | 1 | Split file; failing test if any subject is in two splits |
| 3.2 | Ingest cleared datasets; resample to 30 s epochs; map labels to wake-friendly (wake + light) vs. not (deep + REM) | 6 d | 1–2 | Epoch tables per dataset |
| 3.3 | Feature pipeline matching D7 exactly (motion counts, HR stats, HR vs. night baseline, rolling windows, masks) | 6 d | 2–3 | Python features + spec shared with app teams |
| 3.4 | Baselines: actigraphy rule, logistic regression | 3 d | 3 | First evaluation report |
| 3.5 | Gradient-boosted trees (XGBoost/LightGBM), pruned for watch size; HMM smoothing; calibration | 8 d | 4–5 | Candidate models |
| 3.6 | Evaluation: grouped k-fold by subject; per-subject kappa, balanced accuracy, calibration error; precision at the operating threshold | 5 d | 5–6 | Evaluation report v1 |
| 3.7 | Robustness: motion-only and HR-only variants; drop-out simulation for missing data | 4 d | 6 | Per-modality models and thresholds |
| 3.8 | Domain-shift check on team dogfood nights from P2 (no labels: compare score distributions and early-wake rates) | 3 d | 8 | Shift note; threshold adjustment |
| 3.9 | Export: ONNX/LiteRT for Wear OS, Core ML for watchOS; golden input/output fixtures | 4 d | 7–8 | Model files + parity fixtures |

**Integration (sprints 9–10)**

| ID | Task | Owner | Est. | Depends on |
| --- | --- | --- | --- | --- |
| 3.10 | Wear OS: on-device runtime, model loading per window, parity test against fixtures | AND-1 | 5 d | 3.9, G2 |
| 3.11 | watchOS: Core ML integration and parity test | IOS-1 | 5 d | 3.9, G2 |
| 3.12 | Feature extraction on watch made identical to Python (shared fixtures) | AND-2, IOS-2 | 3 d each | 3.3 |
| 3.13 | Personal threshold from morning feedback (bounded 0.55–0.85), stored per user | AND-2, IOS-2 | 3 d each | 2.17 |
| 3.14 | Model version recorded in each decision; fallback to rule-based on load error or NaN | AND-1, IOS-1 | 2 d each | 3.10, 3.11 |
| 3.15 | A/B on dogfood: rule-based vs. model on alternate nights | QA + ML | 2 weeks of nights | 3.14 |
| 3.16 | Battery re-check with the model running | QA | 2 d | 3.14 |

**Gate G3 (11 Jun):** evaluation report signed off (subject-independent, no leakage); on-device parity within tolerance on both watches; the model beats the rule-based estimator on precision at the operating threshold in offline evaluation; no battery regression. If the model does not beat the rules, the app ships with rules and the model moves to a post-launch update. The launch date does not move.

## Phase 4 · Beta and launch (14 Jun – 23 Jul, sprints 11–13; launch week of 26 Jul)

The goal is to prove reliability on strangers' phones, finish history import and compliance, and submit to both stores with two weeks of slack before launch week.

| ID | Task | Owner | Est. | Sprint | Depends on |
| --- | --- | --- | --- | --- | --- |
| 4.1 | Health Connect history import (sleep sessions, HR) with `READ_HEALTH_DATA_IN_BACKGROUND`; Play health declarations | AND-2 | 5 d | 11 | G3 |
| 4.2 | HealthKit history import (sleep analysis, HR) with background delivery | IOS-2 | 5 d | 11 | G3 |
| 4.3 | Retention job and `incremental_vacuum`; DB size test over 365 simulated nights | AND-2, IOS-2 | 2 d each | 11 | 2.15 |
| 4.4 | OEM guidance screens (battery exemptions per brand) driven by S0.4 findings | AND-1 | 3 d | 11 | S0.4 |
| 4.5 | Accessibility pass (TalkBack/VoiceOver, dynamic type, contrast, ringing screen operable without vision) | AND-2, IOS-2 | 3 d each | 11–12 | — |
| 4.6 | Closed beta: Play closed testing + TestFlight, 100 or more testers across the OEM matrix; in-app bug report with opt-in diagnostics | QA | 4 d setup | 11 | — |
| 4.7 | Long-duration soak: 7 continuous nights on every lab device, rig running | QA | 3 d + nights | 12 | 4.6 |
| 4.8 | Production monitoring: MetricKit, Android vitals, crash-free sessions dashboard, alarm-fire telemetry (counts and latency only, no health data) | AND-1, IOS-1 | 3 d each | 11 | 1.21 |
| 4.9 | Bug-fix capacity during beta | All engineers | 40% of capacity | 12–13 | 4.6 |
| 4.10 | Store listings: screenshots, wording reviewed for no clinical claims, data-safety form, App Privacy labels, HealthKit usage strings, review notes for the smart-alarm session | QA + DES | 4 d | 12 | — |
| 4.11 | Privacy policy and terms; legal review for India (DPDP) and EU (GDPR) if distributing there | Product owner + counsel | external | 11–12 | — |
| 4.12 | Store submission on 9 Jul (two weeks before readiness), staged rollout plan (Android 10% → 50% → 100%; iOS phased release) | AND-1, IOS-1 | 1 d each | 12 | 4.10 |

**Launch readiness (23 Jul):**

- Beta of 2 weeks or more with **no confirmed missed alarm**; crash-free sessions at least 99.5%.
- 7-night soak passed on every lab device.
- Both store reviews approved; staged rollout configured; rollback plan written (halt rollout, hotfix branch, server-free so no backend to roll back).
- Support page and in-app help explain smart wake honestly: when it fires, why it may not, and that the deadline always rings.

## Phase 5 · More providers (after launch, from August 2027)

Each item starts only when its external approval or agreement is in hand. None of them can delay the launch.

| ID | Item | Precondition | Rough size | Done when |
| --- | --- | --- | --- | --- |
| 5.1 | Samsung Health Sensor SDK adapter (IBI, skin temperature on Galaxy Watch) | Partner approval with release-key signature registered | 3–4 weeks, AND-1 | Adapter passes the provider contract tests; IBI features evaluated by ML |
| 5.2 | Samsung Health Data SDK history (sleep stages, SpO₂) | Partner approval for distribution | 2 weeks, AND-2 | History import parity with Health Connect |
| 5.3 | Garmin Connect IQ watch app + Connect IQ Mobile SDK | S0.6 says in; CIQ limits fit a 30-min window | 6–8 weeks, 1 engineer | Contract tests pass; battery measured |
| 5.4 | Google Health API history (Fitbit trackers) | Restricted-scope security review passed; needs the optional backend | 4–6 weeks incl. backend | History only; never in the alarm path |
| 5.5 | Optional encrypted cloud backup (FastAPI + PostgreSQL, client-side encryption) | Product decision that users want it | 6 weeks | Restore on a new phone re-arms all alarms |
| 5.6 | ML v2: retrain with consented beta data (if collected with explicit research consent) | Consent flow + data pipeline approved | ongoing | Evaluation report v2 |

## Engineering practices

These rules apply from sprint 1. The alarm-critical code paths get stricter review than the rest.

**Definition of done (every task)**

- [ ] Code reviewed by one engineer; alarm-path changes (`core/alarm`, `AlarmExecution`, decision engine) reviewed by the other platform's lead too.
- [ ] Unit tests for new logic; golden cases updated when behaviour changes.
- [ ] No main-thread I/O (StrictMode clean); no new warnings from lint.
- [ ] Strings localisable; accessibility labels set.
- [ ] No health data in logs, analytics or crash reports.
- [ ] Merged behind a feature flag if it is not ready for users.

**Branching and CI/CD**

- Trunk-based: short-lived branches, squash merge into `main`, `main` always releasable.
- PR checks: build, unit tests, lint, `shared-spec` golden cases on both platforms, migration tests.
- Nightly: instrumented tests on a device farm, Macrobenchmarks, the reliability rig on lab phones.
- Release: tagged release branches; Play internal → closed → production tracks; TestFlight → App Store phased release. Builds signed in CI; keys never on laptops.

**Rituals**

- Daily 15-minute stand-up; a weekly cross-platform sync (Android + iOS leads + ML) on WS4 parity.
- Morning dogfood triage during P2–P4: each team member reports last night's alarm in one line.
- Architecture decisions recorded as short ADRs in the repo, numbered after D2's AD1–AD12.

## External dependencies

Order the devices and open the accounts in week 1. A missing watch model blocks a spike, and store accounts can take days to verify.

| Item | Needed by | Owner | Notes |
| --- | --- | --- | --- |
| Google Play developer account (organisation, verified) | S0.1 | Product owner | Organisation verification can take time; start day 1 |
| Apple Developer Program membership | S0.1 | Product owner | Needed for HealthKit entitlement, watchOS builds, TestFlight |
| Phones: Pixel (reference), Samsung Galaxy, Xiaomi or Redmi, OnePlus; one older Android 10–11 device | S0.4 | QA | OEM matrix for exact-alarm behaviour |
| iPhones on iOS 26+ (2 models, one older) | S0.2 | QA | AlarmKit needs iOS 26 |
| Watches: Pixel Watch, Galaxy Watch (Watch4 or later), Apple Watch (2 generations) | S0.3, S0.7 | QA | Battery and sensor behaviour vary by model |
| Dataset access: PhysioNet credentialing, NSRR data-use agreement for MESA | S0.8 | ML | Credentialing and DUAs can take weeks; apply in week 1 |
| Samsung partner request (only if spike 2 says it is needed) | G0 | AND-1 | Approval time is not published |
| Device farm for CI (Firebase Test Lab or similar) | Sprint 2 | QA | Plus the in-house USB rig |
| Legal review: privacy policy, health-data wording, DPDP/GDPR | Sprint 11 | Product owner | External counsel |

## Schedule risks, contingency and open decisions

The plan protects the launch date by cutting smart features, never by skipping reliability gates. Each risk below has a pre-agreed cut.

| Risk to schedule | Early signal | Pre-agreed response |
| --- | --- | --- |
| Spike 1 fails (iPhone cannot ring from a watch decision) | S0.2 result | Ship iOS early wake as wrist-only; no schedule change |
| OEM exact-alarm delays worse than expected | S0.4 measurements | Add OEM guidance (4.4) earlier; window start moved 2 min earlier on affected brands |
| Reliability rig finds misses late in P1 | Rig miss rate > 0 in sprint 3 | Stop feature work on that platform until fixed; G1 slips, P2 scope shrinks (devices screen moves to P4) |
| Dataset licences not cleared | S0.8 | Ship with rule-based estimator; ML becomes a post-launch update |
| Model does not beat rules at G3 | 3.6 report | Same: ship rules, keep collecting evaluation evidence |
| Watch battery above target | S0.7, 3.16 | Shorten window to 20 min or use motion-only on that model |
| Store review rejection | 4.12 | Two weeks of slack before launch week; review notes prepared in S0.5 |
| Team smaller than assumed | Sprint 1 capacity | Android-first; iOS becomes a second release (see Plan at a glance) |

Contingency: sprint 13 is deliberately light, and 40% of beta capacity is reserved for fixes. Together that gives about 3 weeks of buffer before launch week.

**Open decisions (owner, needed by)**

- [ ] Final team size and whether iOS ships at launch (product owner, before 4 Jan)
- [ ] iOS minimum version stays iOS 26 (IOS-1, G0)
- [ ] File the Samsung partner request now or later (AND-1, G0)
- [ ] GRDB vs. SwiftData for iOS persistence; the plan assumes GRDB for SQLCipher support (IOS-1, sprint 1)
- [ ] Default smart window length: 20 or 30 min (DES + ML, after S0.7)
- [ ] Whether to collect consented, de-identified beta data for model v2 (product owner + counsel, before beta)
