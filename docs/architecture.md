# Sleep-aware smart alarm: production architecture

Dec 11, 2026 · @Madhav

## Critical analysis of the brief

The brief can be built, but only if "smart wake" means something narrower than it suggests. The OS owns the alarm. Smart wake can only ring earlier, inside the window. The watch, not the phone, is where the sensing and the early-wake decision should happen.

**Contradictions and tensions found**

- *Continuous overnight monitoring vs. no permanent foreground services, battery limits and platform policy.* Streaming heart rate and motion from watch to phone all night is the most expensive and fragile design possible. It also conflicts with Apple's runtime limits. **Resolution:** two regimes. Before the window, use only passive, batched data the platform already collects. Inside the window (30 minutes or less), sample actively. Apple's smart-alarm runtime session is capped at 30 minutes, so this regime is also the only one that works on every platform.
- *"Live sensor monitoring" across six ecosystems vs. what is actually open.* Live, in-window data is available to ordinary developers only on Wear OS (Health Services) and Apple Watch (HealthKit inside a runtime session). Galaxy Watch raw sensors and Garmin real-time streams need partner approval or commercial licences. Fitbit trackers have no on-device third-party path. Their data reaches you only after a cloud sync.
- *iOS alarm reliability.* Before iOS 26, a third-party iOS app could not ring a real alarm: notification sounds are capped and silenced by Focus. AlarmKit (iOS 26+) fixes this. **Decision:** iOS 26 is the minimum version for the hard alarm on iPhone.
- *Sleep-stage estimation vs. "no clinical claims".* Wrist data cannot verify stages against polysomnography inside the app. The engine should decide between "good moment to wake" and "not yet", not label stages to the user as fact.
- *Multi-brand v1 vs. "avoid overengineering".* Build the provider interface on day one, but ship one adapter per platform first: Wear OS on Android, Apple Watch on iOS.

**Unknowns to validate before committing (spikes)**

1. Whether a watch-triggered early wake can also make the iPhone ring through AlarmKit when the iPhone app is suspended. Fallback: the watch plays the early alarm as a haptic itself.
2. Galaxy Watch through plain Health Services vs. the Samsung Health Sensor SDK: is Health Services data during the window enough, so partner approval is not needed for v1?
3. Whether Android OEM battery managers (Samsung, Xiaomi, Oppo and others) delay the window-start exact alarm on real devices.
4. App Store review stance on a watchOS smart-alarm session used every night. It is the documented use, but it should be checked early.
5. Garmin Connect IQ background limits, and whether the Connect Developer Program is accepting new applicants.

## D1 · Product and technical requirements

The one requirement that overrides every other: the alarm rings at the deadline, whatever happens to the wearable, the model, the network or the app process.

**Functional requirements**

| ID | Requirement | Priority |
| --- | --- | --- |
| F1 | Create, edit and delete multiple alarms with label, category, sound, vibration pattern and repeat rule (one-off, weekdays, custom days) | Must |
| F2 | The hard alarm rings at its time with the app killed, the phone locked, in Doze, and after a reboot | Must |
| F3 | Snooze (set length, maximum count) and dismiss, from lock screen and from watch | Must |
| F4 | Smart window per alarm (off, 10, 20 or 30 min). It may fire earlier inside the window, never later than the deadline | Must |
| F5 | Wearable linking per provider, with a capability check and a clear state shown (connected, stale, unsupported) | Must |
| F6 | Night summary: when it rang, why (early with reason, or deadline fallback), data quality | Should |
| F7 | Morning feedback ("How did you wake?" 1–5) to personalise thresholds | Should |
| F8 | Sleep history from platform stores (Health Connect, HealthKit) | Could |
| F9 | Optional encrypted cloud backup of settings and history | Could |
| F10 | Export and delete all personal data | Must |

**Non-functional requirements**

- **Reliability:** no missed deadline alarm attributable to the app. Alarm execution has no dependency on network, wearable or ML.
- **Performance:** measurable targets in D9 (startup, frame time, input latency, overnight battery).
- **Battery:** watch and phone drain from the smart-wake feature stays within targets measured over full nights (D9).
- **Privacy:** all processing on device by default. Cloud is opt-in. Health data is encrypted at rest.
- **Maintainability:** provider SDK code lives only in adapter modules. The decision engine is pure and unit-testable.
- **Honesty:** no clinical or accuracy claims in UI or store listing.

**Constraints**

- Android: exact alarms need `USE_EXACT_ALARM` (alarm-clock apps) or `SCHEDULE_EXACT_ALARM`. Full-screen alarm UI needs the `USE_FULL_SCREEN_INTENT` permission, which Play only keeps for calling and alarm apps on Android 14+. Foreground services need a declared type.
- iOS: AlarmKit needs iOS 26+ and user authorisation. watchOS smart-alarm sessions run up to 30 minutes, can be scheduled up to 36 hours ahead, one at a time, and only while the watch app is in the foreground.
- Partner and commercial gates: Samsung Health Sensor SDK (partner approval to distribute), Garmin Health SDKs (licence fee or device order for commercial use), Google Health API (restricted scopes, security review).

**Assumptions**

- Android minSdk 29 (Android 10), targetSdk current. iOS 26+, watchOS 26+ (lower versions are a validation question, not assumed).
- The user wears the watch to bed. The phone may be on a charger or not.
- v1 is consumer wellness, not a medical device: no diagnosis, no regulated claims.

## D2 · Architecture decisions

The chosen design: native apps on each platform, built as a modular monolith with a light Clean Architecture split. Watch apps make the early-wake decision at the edge. The phone always holds an OS-scheduled hard alarm.

| # | Decision | Alternatives considered | Why this one |
| --- | --- | --- | --- |
| AD1 | **Native** Kotlin/Compose (Android, Wear OS) and Swift/SwiftUI (iOS, watchOS) | Flutter, React Native, Kotlin Multiplatform for shared logic | Alarms, watch runtime sessions, Health Services, HealthKit and AlarmKit are native-only. A cross-platform shell would still need native code for every risky part. KMP is a reasonable later step for the pure decision engine and feature code, but not needed in v1. |
| AD2 | **Hard alarm is an OS primitive, scheduled at save time and never cancelled by smart logic** | App-owned timer or service that decides when to ring | OS alarm APIs survive process death and Doze. Smart logic can only add an earlier ring. It can never move or skip the deadline. |
| AD3 | **Edge decision on the watch, phone as owner of the deadline** | Stream raw sensors to phone all night; cloud inference | No overnight BLE streaming. The decision still works if the phone-watch link drops. It matches Apple's smart-alarm session design. If the watch is absent, the phone simply rings at the deadline. |
| AD4 | **Two sensing regimes:** passive history before the window, active sampling inside it | Continuous active sampling all night | Large battery saving. Active sampling is limited to 30 minutes or less. |
| AD5 | **Modular monolith** with feature and core modules | Microservices backend; single module | One app, one team. Module boundaries enforce SDK isolation without network hops. |
| AD6 | **Light Clean Architecture:** UI → use cases → domain ← data. Use cases only where logic exists. | Full Clean Architecture with a use case for every call; plain MVVM with repositories in view models | The domain (alarm rules, decision engine) must be pure and testable. Thin CRUD screens can call repositories directly through the view model. |
| AD7 | **Presentation:** MVVM with unidirectional state (a `StateFlow` of an immutable UI state on Android, `@Observable` models in SwiftUI) | MVI frameworks, Redux-style stores | Same benefits, less ceremony. |
| AD8 | **Provider adapter pattern** behind one `WearableProvider` interface | Calling SDKs from features | Rule 14: SDK code stays isolated. New brands are added as new modules. |
| AD9 | **Local-first storage:** Room (Android) and SwiftData or GRDB (iOS) | Cloud-first database | Offline requirement. Cloud is an optional sync target. |
| AD10 | **Decision engine is deterministic code; ML only supplies a probability and confidence** | End-to-end model that outputs "ring now" | Testability, explainability, rule "ML never blocks the alarm". |
| AD11 | **v1 model: classical (logistic regression or gradient-boosted trees) plus HMM smoothing**, exported to ONNX or LiteRT; tiny model on watch | LSTM or temporal CNN from day one | Small datasets, low compute on watch, easy to calibrate. Deep models are a later step with more labelled data. |
| AD12 | **No backend in v1** | FastAPI + PostgreSQL from day one | Nothing in v1 needs it. Add it only for opt-in sync or server-only providers (Google Health API, Garmin Health API). |

**Rejected outright:** a permanent foreground service on the phone, all-night BLE streaming, and cloud inference anywhere in the alarm path.

## D3 · Complete system architecture

The system is three cooperating parts: a watch app that senses and decides at the edge, a phone app that owns alarms and data, and optional services that never sit in the alarm path.

&#91;embedded content: system architecture · watch edge, phone core, optional services\]

The phone sends a WindowPlan at bedtime and gets back one small wake event if the watch fires early. Everything else stays on its own device until a single batch upload in the morning.

- **Watch app:** sensors are read only inside the window. Epoch processing turns samples into 30 s features with a quality score. The estimator outputs a probability. The decision engine (the same pure code as on the phone) chooses WAIT or FIRE\_EARLY, and the wrist ringer plays the early alarm.
- **Phone app:** presentation, use cases and domain follow D2. Wearable adapters are the only code that touches watch or provider SDKs. Data + local storage holds everything in encrypted SQLite. Alarm execution arms the deadline with the OS, rings, and re-arms after reboot or time changes.
- **OS alarm service:** `AlarmManager.setAlarmClock()` on Android and AlarmKit on iOS. Once armed, it fires even if every other box has failed.
- **Optional:** history stores (Health Connect, HealthKit) feed personalisation through the adapters. Cloud sync is opt-in, encrypted, and off the alarm path.

## D4 · Module-level architecture

There are eleven modules. Dependencies point inward to the domain. Only the wearable adapters and the alarm executor touch platform SDKs.

| Module | Responsibilities | Inputs → outputs | Depends on | Key interfaces | Errors | Communication | Performance |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 Presentation | Screens, navigation, alarm ringing UI, permission onboarding | UI events → intents; `UiState` → frames | Use cases, domain models | `AlarmListViewModel`, `RingingViewModel` | Error and empty states as values, never thrown to UI | `StateFlow`, `@Observable` | Immutable state, stable keys in lazy lists, no I/O on main thread |
| 2 Application / use cases | Orchestrate: save alarm and reschedule, arm night session, record feedback | Commands → `Result<T>` | Domain, repository interfaces | `SaveAlarm`, `ArmNight`, `HandleDismiss`, `RescheduleAll` | Typed `Result`; rollback on failure | Suspend functions, async/await | Runs on IO or default dispatchers |
| 3 Domain | Entities, recurrence math, the `WakeDecisionPolicy` interface, value objects | Pure data → pure data | Nothing | `Alarm`, `Schedule.nextOccurrence(now, tz)`, `SensorSample` | Invariants enforced in constructors | Function calls | Allocation-light, no platform types |
| 4 Data | Repository implementations, mapping DB ↔ domain | Domain calls → DAO calls | Local storage, domain | `AlarmRepository`, `SessionRepository`, `SettingsRepository` | DB errors mapped to `DataError` | Flow / AsyncSequence from DB | Batched writes, indexed queries |
| 5 Wearable integration | Discovery, capability check, permissions, data collection per provider; normalise to the universal model | Native SDK callbacks → `SensorSample` stream, `DeviceState` | Provider SDKs (adapters only), domain | `WearableProvider`, `ProviderRegistry` | `ProviderError` (unavailable, permission, stale, unsupported) | Callback → bounded Flow | Bounded buffers, batching, no polling |
| 6 Sensor processing | Dedupe, reorder, unit and time normalisation, quality scoring, 30 s epoch features | `SensorSample` → `EpochFeatures` | Domain | `EpochAggregator`, `QualityScorer` | Drops invalid samples with counters, never throws | Pure transforms over windows | Ring buffers, primitive arrays, constant memory |
| 7 Sleep intelligence | Inference: P(wake-friendly), confidence, HMM smoothing, personal baselines | `EpochFeatures` → `SleepEstimate` | Domain, ML runtime | `SleepEstimator` | On model failure returns `Unknown` with confidence 0 | Called once per epoch | Model under \~1 MB on watch; inference once per 30 s, not per sample |
| 8 Smart wake decision | Deterministic policy: keep waiting, fire early, or defer to the deadline | `DecisionSnapshot` → `WakeAction` | Domain only | `decide(snapshot, config, now)` | Total function: every input gives an action | Called on each epoch tick | Microseconds; no I/O |
| 9 Alarm execution | Schedule and cancel OS alarms; ringing service; reboot and time-change recovery | Schedule intents → OS alarms; OS fire → ringing UI | Platform alarm APIs, Data | `AlarmScheduler`, `AlarmRinger` | Scheduling failure → visible warning plus retry; ringing falls back to a default system sound | `BroadcastReceiver`, AlarmKit intents | Cold path optimised: ring within 1 s of fire |
| 10 Local storage | Schema, migrations, encryption, retention jobs | DAO calls → rows | SQLite / Room / GRDB | DAOs | Migration tests; corruption → rebuild from alarm table backup | Transactions | WAL mode, batch inserts |
| 11 Optional cloud | Encrypted backup, server-only providers (Google Health API, Garmin Health API) | Local changes → sync | Data | `SyncEngine` | Fully optional; failure never affects alarms | WorkManager or BGTaskScheduler, network-constrained | Runs on charger + unmetered network |

A rule enforced in the build: modules 1–4 and 6–8 have no dependency on any provider SDK. On Android this is checked with Gradle module boundaries. On iOS, with Swift Package targets.

## D5 · Wearable integration architecture

Only two ecosystems give ordinary developers live in-window data for free: Wear OS (including Pixel Watch and Galaxy Watch) and Apple Watch. Everything else is partner-gated, commercial or post-sleep only. The adapter interface is built for all of them. The v1 adapters are these two.

**Provider capability map** (as of the date above, from official docs; re-check before each phase)

| Provider | API | Delivery mode | What you get during the window | Access and licensing | Notes |
| --- | --- | --- | --- | --- | --- |
| Wear OS (Pixel, Galaxy and others) | [Health Services](https://developer.android.com/health-and-fitness/health-services): `PassiveMonitoringClient`, `MeasureClient`, `ExerciseClient` | Passive = batched on the sensor hub; Measure = live while registered | Live heart rate during the window (Measure or a short exercise session); motion via the watch's own `SensorManager` accelerometer | Free; standard runtime permissions | Health Services is mandatory on Wear OS 3+. Passive readings are batched to save power. MeasureClient raises sampling rate and is meant for short sessions, not background capture. |
| Galaxy Watch, raw sensors | [Samsung Health Sensor SDK](https://developer.samsung.com/health/sensor/overview.html) | Continuous tracking on watch | Raw and processed BioActive data (heart rate, IBI, skin temperature, and more by model) | Developer mode for testing only; **partner approval required to distribute** | Galaxy Watch4+ only; tracker types vary by model and firmware. Not needed for v1 if Health Services suffices (spike 2). |
| Galaxy, history | [Samsung Health Data SDK](https://developer.samsung.com/health/data/overview.html) (phone) | Historical | Post-sleep sessions, stages, SpO₂, skin temperature | Read-only developer mode needs no partner request; partner approval to distribute | The old Samsung Health SDK for Android was deprecated on 31 July 2025. |
| Apple Watch | HealthKit + `WKExtendedRuntimeSession` (smart alarm) on watchOS; WatchConnectivity to iPhone | Live inside the session | Heart rate via HealthKit queries, motion via Core Motion, haptic alarm on wrist | Free; HealthKit entitlement + smart-alarm background mode | Session runs up to 30 min in background, scheduled with `start(at:)` up to 36 h ahead, one at a time, and **only scheduled while the app is foreground**. Do not use `HKWorkoutSession` for sleep: review rejects it for non-workout apps. |
| iPhone alarm | [AlarmKit](https://developer.apple.com/documentation/alarmkit) | OS-owned | n/a (execution) | Free; user authorisation; iOS 26+ | Alarms ring on lock screen, through Focus, with the app terminated. |
| Android history | [Health Connect](https://developer.android.com/health-and-fitness/health-connect/features/sleep-sessions) | Historical | `SleepSessionRecord` with stages, heart rate | `READ_SLEEP`, `READ_HEART_RATE`; `READ_HEALTH_DATA_IN_BACKGROUND` for background reads; Play declaration | Personalisation and history only. Not live. |
| Garmin | Connect IQ watch app + Connect IQ Mobile SDK; or [Garmin Health Companion SDK](https://developer.garmin.com/health-sdk/overview/); or Garmin Health API (cloud) | CIQ app = messages; Companion = real-time streams; Health API = cloud, delayed | CIQ: whatever the watch app reads and sends. Companion: HR, accelerometer, stress streams | CIQ SDK free under its agreement; **Health SDKs: commercial use needs a licence fee or device order**; Health API commercial use needs a licence fee | Phase 4+. Third-party reports say the Connect Developer Program paused new applications in 2026: confirm before planning. |
| Fitbit trackers | [Google Health API](https://developers.google.com/health/about) (cloud; replaced the Fitbit Web API) | Cloud, after sync | Post-sleep and intraday history only | All scopes restricted; privacy and security review | Legacy Fitbit Web API turned off in autumn 2026. No live path for smart wake. Pixel Watch should use Health Services instead. |

**Universal provider interface** (Kotlin; Swift mirrors it with `AsyncStream`)

```kotlin
interface WearableProvider {
    val id: ProviderId                                   // WEAR_OS, APPLE_WATCH, GARMIN_CIQ, ...
    suspend fun discover(): List<DeviceRef>
    suspend fun capabilities(device: DeviceRef): CapabilitySet   // sensors x delivery modes
    suspend fun permissionState(): PermissionState
    fun connectionState(device: DeviceRef): Flow<ConnectionState>
    fun liveSamples(device: DeviceRef, req: LiveRequest): Flow<SensorSample>   // bounded, may be empty
    suspend fun history(range: TimeRange, types: Set<SensorType>): List<SensorSample>
    suspend fun armWindow(plan: WindowPlan): ArmResult   // watch-side edge session
}
```

`CapabilitySet` is a matrix of sensor type × delivery mode (LIVE, PASSIVE\_BATCHED, HISTORICAL, POST\_SLEEP\_STAGES). The decision engine reads it to choose its policy: motion only, heart rate only, both, or deadline only.

**Lifecycle handled by each adapter**

1. **Discovery and pairing:** the platform pairs the watch (Wear OS app, Apple Watch app). Our app detects its own installed watch app through the Wearable Data Layer `CapabilityClient` on Android, or `WCSession.isWatchAppInstalled` on iOS.
2. **Capability discovery:** the watch reports available data types at link time and on each arm. Example: Health Services `getCapabilities`.
3. **Permissions:** request just in time, per data type. Re-check before every arm, because permissions can be revoked silently.
4. **Arming:** at bedtime the phone sends a `WindowPlan` (window start, deadline, thresholds, model version) to the watch. The watch acknowledges, so the phone knows smart wake is live tonight.
5. **In-window collection:** watch-local only. The watch sends compact decision events to the phone, not raw streams.
6. **Post-night sync:** the watch uploads epoch features and its decision log in one batch, so the phone can show history and learn from feedback.
7. **Errors:** every adapter maps native failures to `ProviderError`. The engine never sees SDK exceptions.

## D6 · Data architecture

Raw samples live only in memory and in a 7-day ring on the watch. Everything stored long-term is 30-second epoch features, estimates and decisions. That keeps the phone database to a few hundred kilobytes per night instead of megabytes.

**Universal sensor sample**

```kotlin
data class SensorSample(
    val deviceId: DeviceId,          // stable per physical device
    val provider: ProviderId,
    val type: SensorType,            // HEART_RATE, IBI, ACCEL_MAGNITUDE, MOTION_COUNT, SKIN_TEMP, SPO2, SLEEP_STAGE
    val value: Double,               // or a packed FloatArray for vectors
    val unit: Unit,                  // canonical: BPM, MS, G, CELSIUS, PERCENT
    val measuredAt: Instant,         // device clock, converted to UTC
    val receivedAt: Instant,         // our clock
    val clockOffsetMs: Long,         // estimated device-to-phone offset
    val source: DataSource,          // ON_WATCH_SENSOR, PLATFORM_AGGREGATE, CLOUD
    val delivery: DeliveryMode,      // LIVE, PASSIVE_BATCHED, HISTORICAL, POST_SLEEP
    val quality: Quality,            // GOOD, FAIR, POOR, UNKNOWN + optional accuracy flag from the SDK
    val seq: Long?                   // provider sequence number when available
)
```

**Handling messy data**

- **Duplicate:** key = (deviceId, type, measuredAt rounded to the provider's resolution). Unique index plus insert-or-ignore. In memory, a small LRU of recent keys.
- **Out of order:** a reorder buffer holds samples for a watermark of 10 s, then emits epochs in time order. Samples older than the epoch already closed are counted as `late` and stored for history, but never re-trigger a decision.
- **Delayed:** freshness = now − newest measuredAt. Above the threshold (default 120 s) the engine treats the modality as missing.
- **Missing:** epochs carry a coverage ratio (samples present ÷ expected). Under 50% the epoch is marked `insufficient`.
- **Invalid:** physiological range checks (heart rate 30–220 BPM, SDK accuracy flag not "no contact"). Drop the sample and increment a counter.
- **Timestamps:** store UTC instants plus the time zone at session start. Alarms are scheduled in wall-clock local time and recomputed when the time zone or clock changes.

**Database schema (phone)** — SQLite through Room or GRDB, WAL mode

| Table | Key columns | Indexes | Retention |
| --- | --- | --- | --- |
| `user_prefs` | key, value\_json, updated\_at | PK key | Forever |
| `alarm` | id, label, category, hour, minute, repeat\_mask, sound\_uri, vibration, smart\_window\_min, enabled, snooze\_min, snooze\_max | enabled | Until deleted |
| `alarm_occurrence` | id, alarm\_id → alarm, deadline\_utc, window\_start\_utc, os\_request\_code, state | (state, deadline\_utc), alarm\_id | 30 days |
| `wearable_device` | id, provider, model, fw\_version, linked\_at, last\_seen\_at | provider | Until unlinked |
| `device_capability` | device\_id → wearable\_device, sensor\_type, delivery\_mode, checked\_at | (device\_id, sensor\_type) | Replaced on each check |
| `permission_state` | scope (provider + type), status, checked\_at | PK scope | Current only |
| `sleep_session` | id, occurrence\_id, device\_id, start\_utc, end\_utc, tz, coverage, model\_version | start\_utc | 365 days |
| `epoch_feature` | session\_id → sleep\_session, epoch\_idx, t\_utc, hr\_mean, hr\_sd, hr\_rel\_baseline, motion\_count, coverage, quality | (session\_id, epoch\_idx) unique | 90 days |
| `sleep_estimate` | session\_id, epoch\_idx, p\_wake\_friendly, confidence, smoothed\_state | (session\_id, epoch\_idx) | 90 days |
| `wake_decision` | id, occurrence\_id, t\_utc, action, reason\_code, snapshot\_json, engine\_version | occurrence\_id | 365 days |
| `alarm_execution` | occurrence\_id, fired\_at, kind (EARLY, DEADLINE, SNOOZE), dismissed\_at, snooze\_count, latency\_ms | fired\_at | 365 days |
| `user_feedback` | occurrence\_id, rating 1–5, note | occurrence\_id | 365 days |
| `raw_sample_buffer` | (optional, debug builds only) | session\_id | 48 hours |

Size check: an 8-hour night is 960 epochs. At roughly 60 bytes a row, that is about 60 KB of features plus estimates. A year is a few tens of megabytes before cleanup.

**Transactions and writes**

- `SaveAlarm` writes the `alarm` row and recomputes its next `alarm_occurrence` in one transaction. Only after commit does the scheduler call the OS. If the OS call fails, the occurrence is marked `SCHEDULE_FAILED` and the user sees a banner.
- Epoch features from the watch are inserted in one batch transaction per night (\~1,000 rows).
- Daily retention job (WorkManager or `BGProcessingTask`, idle + charging): deletes rows past retention and runs `PRAGMA incremental_vacuum`.

**Migrations:** versioned migrations, never destructive. The Room schema JSON is exported to the repo, and each migration has a test. The `alarm` table is also mirrored as small JSON in app-private storage, so alarms can be rebuilt if the database is corrupt.

**Encryption:** the database file is encrypted at rest with SQLCipher. Android keys are kept in the Keystore, iOS keys in the Keychain. On iOS, data protection class *Complete Until First User Authentication* lets alarms reschedule after reboot. The same reasoning applies on Android: use credential-encrypted storage for health data, and keep a minimal device-encrypted alarm table so alarms can be rescheduled at `LOCKED_BOOT_COMPLETED`.

**Night data flow**

1. Bedtime: phone writes the `alarm_occurrence`, arms the OS deadline alarm, sends the `WindowPlan` to the watch.
2. Before the window: the watch keeps passive data only. The phone sleeps.
3. Window opens: the watch samples, builds 30 s epochs, infers, decides. Decision events go to the phone over the Data Layer or WatchConnectivity (each a few bytes).
4. Ring: early (watch decision) or deadline (OS alarm), whichever comes first.
5. Morning: the watch uploads epoch features and its decision log in one batch. The phone writes them in one transaction and asks for feedback.

## D7 · Sleep intelligence architecture

The v1 model answers one binary question every 30 seconds: "is this a wake-friendly moment?" (awake or light sleep vs. deep or REM). It is a small classical model with temporal smoothing, running on the watch. Stage labels are kept internal and never shown to the user as fact.

**Pipeline (per 30 s epoch)**

1. **Preprocess:** reorder and dedupe (D6). Accelerometer → vector magnitude, high-pass filter to remove gravity, then activity counts. Heart rate → range check, median filter over 3 samples.
2. **Fuse:** align modalities on the epoch grid. A missing modality becomes an explicit mask feature, not zeros.
3. **Features:** motion count, time since last movement burst, HR mean and SD, HR relative to the night's running baseline (personal), HR trend over 5 min, rolling windows (1, 5, 10 min), time since sleep onset, clock time relative to the user's usual wake time. If IBI is available (Galaxy partner path): RMSSD over 5 min.
4. **Infer:** model outputs P(wake-friendly) per epoch.
5. **Smooth:** a 2- or 3-state HMM (Viterbi or forward filtering) with transition probabilities learned from training data. This removes single-epoch flicker.
6. **Confidence:** calibrated probability (Platt or isotonic) × a data-quality factor (coverage, contact, modality count).

**Model choices**

| Model | Use | Verdict for this app |
| --- | --- | --- |
| Rule-based actigraphy (Cole–Kripke-style) | Sleep/wake from motion only | **Phase 1 baseline** and motion-only fallback; no training needed |
| Logistic regression | Binary wake-friendly | **v1 candidate**: tiny, calibrated, explainable |
| Random Forest / XGBoost | Binary or 3-class on tabular epoch features | **v1 candidate**: usually stronger on tabular data. Export to ONNX; prune to fit watch limits |
| HMM | Temporal smoothing over model outputs | **v1**, always on |
| Temporal CNN | Learns from raw windowed signals | v2, once there are thousands of labelled nights |
| LSTM / GRU | Long context across the night | v2+; heavier on watch, harder to calibrate |

Deep learning becomes worth it only with much more labelled data, and if raw streams (IBI, PPG) are reliably available on the target devices.

**Ground truth and data**

- Labels must come from polysomnography (PSG) recorded together with a wrist device. Public candidates to evaluate: the Walch et al. Apple Watch + PSG dataset and DREAMT, both on PhysioNet, and MESA (actigraphy + PSG, via NSRR, under a data-use agreement). Check each licence for commercial use before training a shipped model.
- Domain shift is the main risk: public data comes from different devices and sampling rates than your users'. Plan a small in-house validation study (consumer EEG headband or a sleep lab partner) before any public claim, even a qualitative one.
- User feedback (morning rating) is **not** ground truth for stages. Use it only to tune the personal threshold.

**Evaluation without leakage**

- Split by subject, never by epoch: leave-subjects-out or grouped k-fold. Epochs from the same night are highly correlated.
- Compute night-level baselines inside each fold only. Normalisation statistics are fit on training subjects.
- Report per-subject distributions of balanced accuracy, Cohen's kappa and calibration error, not just pooled numbers. Also report the decision-level metric that matters: "if the engine fired early, was the true label wake-friendly?" (precision at the operating threshold).
- Lock a test set once, and use it once per model version.

**Personalisation (on device, no training on device in v1)**

- Personal HR baseline per night and a rolling 14-night profile.
- Threshold θ nudged by feedback within safe bounds (for example 0.55–0.85): low ratings after early wakes → raise θ; ratings at the deadline → lower θ.
- Model updates ship with app updates, versioned, with the version recorded in every `wake_decision` row.

**On-device runtime:** ONNX Runtime Mobile or LiteRT on Wear OS. On watchOS, Core ML (convert from scikit-learn or ONNX) is the native fit. Inference cost is microseconds for trees or logistic regression, so latency is not the constraint. Battery and sensor sampling are.

## D8 · Smart wake-up architecture

The decision engine is a pure function, `decide(snapshot, config, now) → WakeAction`, with three possible outputs: WAIT, FIRE\_EARLY, or DEFER\_TO\_DEADLINE. The deadline alarm is armed in the OS before the engine ever runs, and the engine has no API to cancel it. So no engine bug, crash or model failure can stop the mandatory alarm.

&#91;embedded content: alarm occurrence state machine · 6 states\]

Monitoring can only leave by firing early or by giving up to Deadline-only. Both roads end in Ringing, and the deadline road needs nothing from the watch or the model.

**Decision snapshot (input)**

`now`, `windowStart`, `deadline`, `estimate { pWakeFriendly, confidence, smoothedState }`, `quality`, `freshnessSec` per modality, `availableModalities`, `consecutiveQualifyingEpochs`, `deviceConnected`, `prefs { theta, minConsecutive, earliestAllowedOffset, motionOnlyAllowed }`.

**Policy, evaluated in order (first match wins)**

1. `now ≥ deadline` → DEFER\_TO\_DEADLINE. The OS alarm owns this moment; the engine does nothing.
2. `now < windowStart + earliestAllowedOffset` → WAIT.
3. No fresh modality (every freshness > 120 s) or watch disconnected → DEFER\_TO\_DEADLINE, and the engine stops for the night. Status reason: `NO_DATA`.
4. Only motion available and `motionOnlyAllowed = false` → DEFER\_TO\_DEADLINE (`INSUFFICIENT_MODALITIES`).
5. `quality < POOR_THRESHOLD` for this epoch → WAIT, and reset the consecutive counter.
6. `pWakeFriendly ≥ theta` and `confidence ≥ 0.6` and `consecutiveQualifyingEpochs ≥ minConsecutive` (default 2 epochs = 60 s) → FIRE\_EARLY (`WAKE_FRIENDLY`).
7. Otherwise → WAIT.

Thresholds tighten with less data: with motion only, θ is raised by 0.1 and `minConsecutive` doubles. The engine records each decision with its reason code and full snapshot in `wake_decision`, so every morning is explainable and replayable in tests.

**Fallback rules (deterministic)**

- Model throws or returns `Unknown` → that epoch counts as WAIT. The deadline still holds.
- Watch dies or disconnects mid-window → the phone was never relying on it. The deadline rings.
- The watch fired early but the phone did not get the message → the wrist haptic is already ringing. The phone deadline rings as backup unless the user dismisses on the watch and that dismissal syncs.
- Phone rebooted overnight → `BOOT_COMPLETED` (Android) or AlarmKit persistence (iOS) re-arms the deadline (D10).
- Clock or time-zone change → recompute all occurrences in local wall time, cancel and re-arm.

**Timing behaviour**

| Moment | Phone (Android) | Phone (iOS) | Watch |
| --- | --- | --- | --- |
| Alarm saved | `AlarmManager.setAlarmClock()` at deadline (exact, Doze-proof, shows in the status bar) | `AlarmManager.shared.schedule(...)` (AlarmKit) at deadline | — |
| Bedtime / app last opened | Send `WindowPlan` via Data Layer | Send via WatchConnectivity | Wear OS: exact alarm at window start. watchOS: `WKExtendedRuntimeSession.start(at: windowStart)` (smart alarm) |
| Window start | Nothing (no phone service) | Nothing | Start sampling (Health Services Measure or HealthKit query + Core Motion); epoch tick every 30 s |
| Early decision | Receive event → cancel the deadline alarm for this occurrence **only after** the user dismisses | Same; dismissal from the AlarmKit UI | Ring on wrist (haptic + sound); notify phone. On the phone: Android rings at once through the alarm path; iOS ringing at once is spike 1 |
| Deadline | OS fires → full-screen ringing activity + ringing service | AlarmKit alert | Watch rings too if the session is still alive |
| After dismiss | Schedule next occurrence; WorkManager job to ingest the night | `BGTask` ingest | Upload night batch |

**Snooze:** a snooze schedules a new exact OS alarm at now + snooze length. It is independent of the smart engine, which is idle after the first ring.

**watchOS caveat:** only one smart-alarm session can be scheduled at a time, and only while the watch app is in the foreground. The UX therefore has to bring the user into the watch app at bedtime (a one-tap "Arm tonight" complication or a phone-side reminder). If the session is not armed, the night is deadline-only and the app says so.

## D9 · Performance architecture

The largest performance win is structural: the phone does almost nothing overnight, and the watch samples actively for 30 minutes at most. The UI rules below keep the app smooth. The targets are proposed engineering goals, none measured yet, to be checked in CI and in profiling.

**UI responsiveness**

- No I/O on the main thread: Room DAOs are `suspend` or `Flow` only; enable StrictMode in debug builds. On iOS, database access runs on a background actor.
- Compose: immutable, `@Immutable` or `@Stable` UI state; lazy lists with stable `key`s; derive values with `remember` or `derivedStateOf`; defer state reads into lambdas for animations; ship **Baseline Profiles** and run R8. Check recomposition counts with Layout Inspector.
- SwiftUI: small views, `@Observable` models so only views that read a field update, `LazyVStack` with stable ids, nothing heavy in `body`.
- Optimistic UI: toggling an alarm flips immediately; scheduling runs in a coroutine and rolls back the switch, with a message, on failure.
- The ringing screen is a separate lightweight activity or AlarmKit UI, with no database reads on the critical path (the alarm row is passed in the intent).

**Background processing**

| Work | Android | iOS / watchOS | Never |
| --- | --- | --- | --- |
| Deadline alarm | `setAlarmClock()` | AlarmKit | Timers, foreground service, polling |
| Ringing | Short foreground service while ringing (alarm-app type; confirm the current FGS type rules) + full-screen intent | AlarmKit | Long-lived services |
| In-window sensing | On watch: exact alarm → short FGS (`health` type) for ≤ 30 min | Smart-alarm extended runtime session | All-night sessions |
| Night ingest, retention, sync | WorkManager (constraints: idle, charging) | `BGProcessingTask` | Wake locks |
| History import | WorkManager periodic, ≥ 12 h | HealthKit background delivery | Tight polling |

**Battery:** sensors only in the window; epochs of 30 s (one inference per epoch, not per sample); watch-to-phone messages only on state change; one batch upload per night; no network during the night.

**Memory and CPU:** bounded ring buffers (for example 10 min × 1 Hz HR = 600 floats; accelerometer reduced on watch to counts per epoch); primitive arrays instead of boxed lists in the hot path; one single-threaded processing dispatcher on watch, so there are no concurrency races; model loaded once per window and released after.

**Proposed targets** (to be checked against real devices; no results yet)

| Metric | Target | Measured with |
| --- | --- | --- |
| Cold start to first frame (mid-range Android, e.g. 2023 Pixel 7a class) | < 500 ms | Macrobenchmark `StartupTimingMetric` |
| Warm start | < 200 ms | Macrobenchmark |
| iOS cold launch | < 400 ms | XCTest `XCTApplicationLaunchMetric`, MetricKit |
| Jank: frames over budget while scrolling and animating | < 1% (P95 frame < 16 ms at 60 Hz) | `FrameTimingMetric`, Instruments Hitches |
| Touch to visible feedback | < 100 ms | Perfetto traces |
| DB query, alarm list | < 10 ms P95 | Room benchmark, Instruments |
| Sensor sample → epoch closed → decision | < 2 s after epoch end | Watch trace logs |
| Inference per epoch on watch | < 20 ms | Benchmark on device |
| Phone overnight drain from the app | < 1% of battery | Battery Historian, Xcode Energy log |
| Watch drain from a 30-min window | < 3% of battery (to validate per model) | On-device battery stats over 20+ nights |
| Alarm fire accuracy (deadline) | Rings within 1 s of the scheduled minute in 99.9% of test fires | Automated rig (D10) |
| Re-arm after reboot | All enabled alarms re-armed < 30 s after unlock | Instrumented test |
| Phone app RSS, foreground | < 150 MB | Android Studio Memory Profiler, Instruments |

## D10 · Reliability and security architecture

Every failure below ends in the same safe state: the OS deadline alarm rings. Smart wake is something the app adds when conditions allow, and it is turned off loudly, never silently.

**Alarm guarantees**

- The deadline is armed with the OS at save time, then re-armed on: `BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED`, `MY_PACKAGE_REPLACED`, and `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` on Android. On iOS, AlarmKit persists alarms, and the app reconciles `AlarmManager.shared.alarms` against its database at every launch.
- A daily self-check (WorkManager or `BGAppRefreshTask`) compares the next expected occurrence with what the OS reports (`AlarmManager.getNextAlarmClock()` on Android) and repairs mismatches.
- If the ringtone fails to load, ring with the default system alarm sound plus maximum vibration.
- Onboarding checks the permissions the alarm needs (exact alarm, full-screen intent, notifications, AlarmKit authorisation) and shows a persistent warning while any is missing.

**Failure analysis**

| Failure | Detection | Recovery | User notification | Smart-wake impact | Fallback |
| --- | --- | --- | --- | --- | --- |
| Wearable disconnects | Data Layer or `WCSession` reachability; no heartbeat for 120 s | Watch keeps deciding locally; reconnect next morning | Morning summary: "Watch disconnected at 05:52" | Phone stops relying on watch | Deadline |
| Phone restarts | Boot broadcast / launch reconciliation | Re-arm all alarms from DB (device-encrypted copy before unlock) | None if successful; banner if re-arm fails | None | Deadline re-armed |
| Watch restarts | Session-ended callback; missing ack | Wear OS: re-arm from stored plan on boot. watchOS: cannot re-schedule from background | Summary note | Lost for that night on watchOS | Deadline |
| App process killed | Not needed: OS alarms independent | OS relaunches receiver at fire | None | None | Deadline |
| Low battery (watch < 15%) | Battery level checked at arm and window start | Skip active sensing | "Smart wake off tonight: watch battery low" | Disabled | Deadline |
| Missing sensor on device | Capability check at link and arm | Select a motion-only or HR-only policy | Settings shows reduced mode | Reduced, stricter thresholds | Deadline |
| Permission revoked | Check before each arm; `SecurityException` caught | Policy downgrade | Notification with a re-grant deep link | Disabled or reduced | Deadline |
| Stale data | Freshness > 120 s | Treat modality as missing | Summary | Rule 3 → defer | Deadline |
| No internet | Irrelevant to the alarm path | Sync retried later | None | None | — |
| Database error | Exceptions in the repository layer; integrity check at startup | Rebuild from the JSON alarm mirror; re-arm | "Alarms restored" banner | History may be lost | Deadline |
| ML model failure | Load error or NaN outputs | Mark `Unknown`, rule-based actigraphy if available | Logged, shown in summary | Reduced or off | Deadline |
| Bluetooth interruption | Same as disconnect | Messages queued; idempotent event ids | Summary | Watch still decides alone | Deadline |
| Background restriction (OEM killer, Doze) | Self-check finds a missed window start; `getNextAlarmClock()` mismatch | Guide user to battery exemptions (OEM-specific deep links) | One-time guided fix | Window may start late or be skipped | Deadline (`setAlarmClock` is exempt) |
| Delayed data | Reorder buffer watermark | Late samples stored for history only | None | Decision uses on-time data only | — |
| Conflicting measurements (two devices) | Two active device ids in one session | Primary-device rule: the linked watch wins; others history-only | Settings shows primary | None | — |

**Security and privacy**

- **Least permission:** request each health data type only when the user enables the feature that needs it. No location, contacts or microphone.
- **Consent:** a separate opt-in screen per provider, in plain words: what is read, kept for how long, never sold. Consent records are stored with a timestamp and version.
- **Revocation:** handled as above. Unlinking a provider deletes its device rows and cached history within the same transaction.
- **At rest:** SQLCipher-encrypted database, key in Android Keystore or iOS Keychain; no health data in logs, crash reports or analytics. Crash reporting scrubbed by allowlist.
- **In transit:** watch-to-phone over the platform's encrypted channels (Wearable Data Layer, WatchConnectivity). Optional cloud: TLS 1.3, client-side encryption of backups, so the server holds ciphertext only.
- **Deletion and export:** "Delete all my data" wipes the DB, the key and any cloud backup. "Export" writes JSON + CSV of sessions, decisions and feedback.
- **Store compliance:** Play Health apps declaration and Health Connect permission declarations; Apple HealthKit usage strings and no HealthKit data used for advertising. Treat India's DPDP Act and GDPR as applicable if distributing there; get legal review before launch.

## D11 · Complete project structure

There are two native repositories (or one monorepo with two roots) plus a Python ML repository. The module names mirror D4, so a reviewer can check boundaries by path.

```text
android/                                  # Gradle, Kotlin, version catalog
  app/                                    # phone app shell: DI graph (Hilt), navigation, manifest
  wear/                                   # Wear OS app shell
  core/
    domain/                               # pure Kotlin: Alarm, Schedule, SensorSample, WakeAction
    decision/                             # decide(): pure, no Android deps
    processing/                           # EpochAggregator, QualityScorer, reorder buffer
    intelligence/                         # SleepEstimator interface + ONNX/LiteRT impl
    database/                             # Room, DAOs, migrations, SQLCipher
    data/                                 # repositories
    alarm/                                # AlarmScheduler, receivers, RingingService
    designsystem/                         # theme, components, motion specs
    testing/                              # fakes, fixtures, recorded-night replays
  feature/
    alarms/  ringing/  onboarding/  night-summary/  settings/  devices/
  provider/
    api/                                  # WearableProvider interface, ProviderError
    wearos/                               # Health Services + Data Layer
    healthconnect/                        # history only
    samsung-sensor/                       # later, behind partner approval
    garmin-ciq/                           # later
  sync/                                   # optional cloud, off by default
  benchmark/                              # Macrobenchmark + Baseline Profile generator

ios/                                      # Xcode workspace + Swift packages
  App/                                    # iPhone target: SwiftUI shell
  WatchApp/                               # watchOS target: smart-alarm session, sampling
  Packages/
    Domain/  Decision/  Processing/  Intelligence/  Persistence/  Data/
    AlarmExecution/                       # AlarmKit wrapper
    Providers/ProviderAPI/  Providers/AppleWatch/  Providers/HealthKitHistory/
    Features/{Alarms,Ringing,Onboarding,NightSummary,Settings,Devices}/
    DesignSystem/  TestSupport/

ml/                                       # Python
  data/ (manifests only, no raw data in git)
  features/   train/   eval/   export/    # export → .onnx / .tflite / .mlmodel
  tests/                                  # leakage tests: assert no subject in train and test

shared-spec/
  decision-cases.json                     # golden decision tests run by BOTH platforms
  sensor-schema.json
```

`shared-spec/decision-cases.json` is the key to keeping the two native decision engines identical. Each case is a snapshot plus an expected action. Both test suites must pass the same file. If the team later adopts Kotlin Multiplatform, `core/decision` and `core/processing` are the first modules to share.

## D12 · Implementation roadmap

The build order follows the risk: first a dependable plain alarm, then smart wake with motion-only rules, then the ML model, then more brands. Each phase has a gate that must pass before the next one starts.

The task-level plan, with estimates and dates, is in Implementation plan.

| Phase | Scope | Depends on | Acceptance gate | Key tests |
| --- | --- | --- | --- | --- |
| 0 · Spikes (2–3 wk) | Spikes 1–5 from the critical analysis; watch battery cost of a 30-min window on Pixel Watch, Galaxy Watch and Apple Watch | — | Written go/no-go per spike; watch drain numbers recorded | Prototype nights on 3+ devices |
| 1 · Reliable alarm (Android + iOS) | F1–F3, F10; DB, scheduler, ringing UI, reboot and time-zone recovery, permission onboarding, design system | 0 | Automated rig: 1,000 fires per platform across reboot, Doze, killed process, time-zone change, with **zero misses**; startup and jank targets met | Unit tests for recurrence (DST, leap day); instrumented reboot tests; Macrobenchmark |
| 2 · Watch link + rule-based smart wake | Wear OS and watchOS apps; `WearableProvider` v1; WindowPlan arm/ack; motion + HR rule-based estimator; decision engine; night summary | 1 | 30 nights per platform internal dogfood; deadline never late; every early wake has a logged reason; watch drain within target | Golden decision cases on both platforms; disconnect and kill failure injection |
| 3 · ML estimator | Train LR/GBT + HMM on PSG datasets; export; on-watch inference; feedback-tuned threshold | 2; dataset licences cleared | Subject-independent evaluation report; beats rule-based baseline on decision precision at the operating point; no regression in battery | Leakage tests in `ml/`; on-device parity test (same input → same output as Python, within tolerance) |
| 4 · Beta | Health Connect / HealthKit history import; export; store compliance; crash and energy monitoring | 3 | Closed beta, 100+ users, 2 weeks: no missed alarms reported; crash-free sessions ≥ 99.5% | Long-duration soak (7 nights continuous); OEM matrix (Samsung, Xiaomi, OnePlus, Pixel) |
| 5 · More providers | Samsung Sensor SDK (if approved), Garmin CIQ, optional cloud sync | 4 + commercial agreements | Each adapter passes the provider contract test suite | Contract tests against recorded fixtures per provider |

**Test strategy across phases**

- **Unit:** domain, recurrence, decision engine (table-driven from `decision-cases.json`), processing (reorder, dedupe, coverage).
- **Integration:** Room/GRDB with real SQLite; scheduler against `AlarmManager` (Robolectric plus device tests); provider adapters with fake SDKs.
- **UI:** Compose UI tests and XCUITest for create, edit, ring, snooze and dismiss; screenshot tests for the design system.
- **Wearable hardware:** a device lab of named watch models; replay recorded nights through the pipeline (deterministic).
- **Background execution:** `adb shell dumpsys deviceidle force-idle`, app standby buckets, OEM battery modes; iOS background task simulation in Xcode.
- **Profiling:** Perfetto, Android Studio profilers, Battery Historian; Instruments (Time Profiler, Allocations, Energy), MetricKit in production.
- **Failure injection:** kill the process during ringing, revoke permissions mid-night, cut Bluetooth, corrupt the DB file, set the clock back, change time zone during the window.
- **Alarm reliability rig:** a few phones on USB scripted to schedule alarms at random times, reboot or kill the app, and detect ringing via logcat or audio level. Report the miss rate and fire latency on every release candidate.

## D13 · Technical risks

The risks most likely to change the plan are platform and partner policy, not engineering. Each one has an owner action and a fallback that keeps the core alarm intact.

| Risk | Type | Likelihood | Impact | Mitigation / fallback |
| --- | --- | --- | --- | --- |
| iPhone cannot ring early from a watch decision while suspended | API limitation | Medium | Early wake is wrist-only on iOS | Spike 1; wrist haptic is the designed watchOS path; deadline unaffected |
| watchOS smart-alarm session must be scheduled from the foreground each night | API limitation | Certain | Users forget, so nights go deadline-only | Bedtime prompt, complication, clear "armed" status; measure arm rate |
| App Review treats the nightly session as misuse | Policy | Low–medium | iOS smart wake blocked | Use only the documented smart-alarm session, never `HKWorkoutSession`; describe the feature in review notes |
| iOS < 26 users have no real alarm | Platform | Certain | Smaller iOS audience | Require iOS 26 for alarms; do not ship a notification-based "alarm" |
| OEM battery killers delay watch or phone background work | Platform | High on some OEMs | Late window start | `setAlarmClock` for deadline (exempt); self-check; OEM guidance screens; OEM test matrix |
| Play policy changes for exact alarms, full-screen intent or FGS types | Policy | Medium | Rework or rejection | Track the Play policy pages each quarter; keep alarm-clock use case clear in the listing |
| Samsung Sensor SDK partner request rejected or slow | Licensing | Medium | No raw Galaxy sensors | Health Services on Galaxy Watch (spike 2) |
| Garmin needs commercial licence; program may not be accepting applicants | Licensing | High | No Garmin in v1 | Free Connect IQ app path, limited by CIQ background limits; defer |
| Fitbit trackers have only cloud, post-sleep data | API limitation | Certain | No smart wake on Fitbit trackers | History-only provider via Google Health API (restricted scopes, security review) |
| Public PSG datasets not licensed for commercial models, or don't transfer to consumer watches | Data | Medium | Model quality or legal block | Licence review first; rule-based fallback; own validation study |
| Model fires early at a bad moment | ML | Medium | Grogginess, user distrust | Conservative θ, minimum consecutive epochs, morning feedback, easy off switch |
| Watch battery cost higher than target on older models | Engineering | Medium | Feature disabled on some models | Per-model capability table; shorter window; motion-only mode |
| Two native decision engines drift apart | Engineering | Medium | Different behaviour by platform | Shared golden cases; later KMP |
| Regulatory reading of "sleep" features as medical | Legal | Low (wellness claims only) | Store or regulatory issues | No diagnostic language; legal review per market |

**Unsupported assumptions in the original brief:** that every listed SDK is open to third parties (Samsung Sensor and Garmin Health are gated), that live sleep stages exist anywhere (no platform exposes live stages; they arrive after the night), and that iOS supports third-party alarms in general (only from iOS 26, through AlarmKit).

## Sources

- [Android: Schedule exact alarms are denied by default (Android 14)](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms)
- [Android: Schedule alarms](https://developer.android.com/training/scheduling/alarms)
- [AOSP: Full-screen intent limits](https://source.android.com/docs/core/permissions/fsi-limits)
- [Google Play: Foreground service and full-screen intent requirements](https://support.google.com/googleplay/android-developer/answer/13392821)
- [Wear OS Health Services overview](https://developer.android.com/health-and-fitness/health-services)
- [Wear OS Health Services compatibility](https://developer.android.com/health-and-fitness/health-services/compatibility)
- [Health Connect: Track sleep sessions](https://developer.android.com/health-and-fitness/health-connect/features/sleep-sessions)
- [Health Connect permissions reference](https://developer.android.com/reference/android/health/connect/HealthPermissions)
- [Samsung Health Sensor SDK overview](https://developer.samsung.com/health/sensor/overview.html) and [app process](https://developer.samsung.com/health/sensor/process.html)
- [Samsung Health Data SDK overview](https://developer.samsung.com/health/data/overview.html) and [migration guide](https://developer.samsung.com/health/data/migration-guide/overview.html)
- [Apple AlarmKit](https://developer.apple.com/documentation/alarmkit) and [Scheduling an alarm with AlarmKit](https://developer.apple.com/documentation/alarmkit/scheduling-an-alarm-with-alarmkit)
- [Apple: Using extended runtime sessions (watchOS)](https://developer.apple.com/documentation/watchkit/using-extended-runtime-sessions)
- [Apple Developer Forums: smart alarm scheduling constraints](https://developer.apple.com/forums/thread/794730) and [workout session misuse risk](https://developer.apple.com/forums/thread/816544)
- [Garmin Health SDKs overview](https://developer.garmin.com/health-sdk/overview/) and [FAQ (licensing)](https://developer.garmin.com/health-sdk/questions-answers/)
- [Garmin Connect Developer Program FAQ](https://developer.garmin.com/gc-developer-program/program-faq)
- [Terra: Garmin Connect Developer Program pause (third-party report)](https://tryterra.co/blog/garmin-connect-developer-program-pause)
- [Google Health API: About (Fitbit Web API migration)](https://developers.google.com/health/about)
