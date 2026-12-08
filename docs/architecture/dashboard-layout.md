# Auto Telemetry — Dashboard layout contract v3

Status: Web Studio v0.15.4.1 prototype. Android implementation is not yet ported.
This is the contract to carry into the AA Torque fork, not a requirement to embed the web UI in Android.

## Coordinate model

The JSON export uses schema version 3. A page has a stable id, name, shared blocks and independent layouts for each display format. Each block has id, sensor and type (gauge, number, bar, chart); the legacy size property is only used for migration. Rectangles use zero-based integer coordinates (x,y) and positive integer spans (w,h). All positions are logical grid cells, never screen pixels.

```json
{
  "version": 3,
  "format": "standard",
  "active": "engine-page",
  "pages": [{
    "id": "engine-page",
    "name": "Engine Performance",
    "blocks": [{"id":"rpm-block","sensor":"rpm","type":"gauge","size":"normal"}],
    "layouts": {
      "standard": {"cols":6,"rows":6,"rects":{"rpm-block":{"x":0,"y":0,"w":2,"h":2}}},
      "wide": {"cols":8,"rows":4,"rects":{"rpm-block":{"x":0,"y":0,"w":2,"h":2}}},
      "portrait": {"cols":6,"rows":10,"rects":{"rpm-block":{"x":0,"y":0,"w":2,"h":3}}}
    }
  }]
}
```

The example omits unrelated UI, vehicle profile and OBD preferences, which remain part of the full configuration export.

| Format key | Reference canvas | Default columns × rows |
| --- | --- | --- |
| standard | 960 × 540 (16:9) | 6 × 6 |
| wide | 1200 × 480 (5:2) | 8 × 4 |
| portrait | 720 × 960 (3:4) | 6 × 10 |

Limits: 2–12 columns, 2–16 rows, 60 blocks per page, 30 pages. Grid dimensions and rectangles are saved independently per page and format. The same sensors and display types are shared across formats; adding/removing a block affects all three. New blocks in other formats are placed in available cells (grid may expand if necessary). Overlap and out-of-bounds rectangles are invalid; shrinking a grid must not discard blocks. Existing layouts are migrated from ordered v2 blocks; IDs and coordinates persist after subsequent v3 loads.

## Editor behavior

- Enter edit mode via navigation or long press while stationary. Editing displays a grid and a dedicated toolbar.
- Drag a block to any unoccupied position. Show valid/invalid target footprint and commit only valid rectangles. Drag bottom-right handle to resize, or select dimensions from a visual cell matrix.
- The inspector is now a movable, minimizable overlay (v0.10); it must never change canvas geometry.
- Add a block by selecting a sensor and display type, then tapping a free cell. Resize as desired. Remove, undo, or finish without losing persisted layout.
- Navigation remains accessible. Screen format controls are development-preview controls, not necessarily controls to expose in the production car UI.
- Preserve the My Car and Settings routes, theme colors and user preferences.

## Android port requirements

Implement the equivalent model and validation rules in the native AA Torque code, using the existing telemetry pipeline for sensor values. Choose an appropriate format based on the actual available content area, not the physical device resolution alone; adapt font sizes and widget renderer to measured cell bounds. Preserve logical positions on rotation and window changes. Implement persistent storage and versioned JSON import/export. Keep configuration editing stationary-only, subject to Android Auto host restrictions. Verify with a real head unit and the actual Nissan ECU; browser demo values do not demonstrate OBD compatibility.

Web prototype model tests: both templates in all three formats, overlap/bounds rejection, free-cell placement, custom grid resize, stable IDs and JSON roundtrip, v2 migration, and creation of a block in all layouts. Touch gestures, browser rendering and native Android compatibility still require validation.

## v0.9 — Instrument presentation contract

The schema remains v3 with additive block properties. Persist the stable `type` identifier and optional `display` object: `{ "showLabel": true, "showUnit": true, "label": "" }`. Missing options default to visible label/unit and sensor name. A custom label is limited to 40 characters. Legacy gauge, number, bar and chart identifiers are retained.

Supported renderer IDs: number, gauge, needle, ring, bar, vertical, segments, chart, tachometer, pedal, tank, thermometer, gear, status, boost, balance. The gallery filters and recommends styles by sensor; gear and binary brake-switch values use dedicated or numeric styles. Incompatible types fall back to a suitable style. Renderer selection and label options are shared across display formats, while block coordinates remain independent.

Use actual telemetry as the renderer input, with explicit missing-data handling. A live preview uses the same rendering function as the dashboard. The native implementation should reproduce the visual semantics and adaptive sizing rather than copying HTML/CSS. Verify each renderer at small and large block spans, across all three aspect ratios, both themes, and unavailable sensor states. The simulation does not establish real vehicle sensor availability.

## v0.10 — Fixed canvas and composited controls

This supersedes the earlier docked inspector geometry. The dashboard content area depends only on the chosen format and permanent header, not edit state, navigation visibility, inspector position, or toolbar visibility. Navigation and edit HUD are translucent overlays. The inspector floats on either side in landscape or at top/bottom in portrait, can be minimized without losing block selection, and can be reopened. Preview temporarily hides editing outlines, inspector, HUD and navigation without changing cell positions or dimensions. The dashed navigation guide is visual only, not a reserved layout region. Overlays can obscure underlying blocks; switch inspector position or use Preview to inspect the untouched canvas. Keep warning status visible in the header.

For native Android, preserve this separation between content measurement and overlay state, subject to host safe insets and stationary editing constraints. Regression acceptance: for each screen format, identical block bounds before/after entering edit mode, opening or moving the inspector, and toggling clean preview. Actual browser/device geometry tests remain pending.

## v0.11 — Three distinct editing modes (supersedes v0.10 overlays)

- Normal: dashboard and permanent navigation, with a 48 logical pixel header and a 64 logical pixel footer.
- Layout editor: exactly the same grid content area and cell geometry; the footer replaces normal navigation with Add, Grid, Configure, Duplicate and Delete. Tap to select, drag to move, use selected handles to resize. Undo and Done are in the header. Preview returns to the normal presentation without changing layout or committing a different geometry.
- Block editor: a dedicated screen replaces the dashboard content rather than overlapping it; includes a live block preview, sensor categories, visual instrument gallery, label/unit options and dimensions. Done returns to the same selected block in the layout editor; valid changes autosave. Grid and Add also use dedicated screens. Add returns to placement mode.

This supersedes earlier guidance about floating inspector and translucent overlays. No changes to the saved schema or stable renderer IDs. Actual native port and browser gesture/geometry verification still pending. Test same block bounds across normal/layout modes for standard, wide and portrait, including detail return, preview, duplication, deletion and undo. Editing in production remains stationary-only.

## v0.12 — Adaptive instruments and theme-specific options

The HTML preview now uses a shared measured SVG renderer for dashboard blocks, editor previews and instrument gallery. Its logical viewport is the actual inner block width and height (not screen resolution or grid cell count). Draw labels, readings and graphics inside bounded content regions; use aspect-aware side-by-side layouts for very wide widgets and stacked/centered layouts otherwise. Size tiers: compact when width <88 or height <64 logical px; expanded at width >=200 and height >=145; standard otherwise. Extremely small content areas (<27 px wide or <15 px high) prioritize the reading over decorative graphics. Real-device legibility at those sizes is not guaranteed. Missing data is an em dash; do not interpret a missing value as zero. Preserve existing layout coordinates.

Renderer groups and IDs:
- Numeric: number, big, split, minimalNumber, gear.
- Gauges: gauge, needle, ring, boost, half, radialTicks.
- Bars: bar, vertical, segments, tachometer, pedal, fill, dual.
- Graphs: chart, area, step, trend, strip, batteryGraph.
- Utility: batteryFill, batteryCells, tank, thermometer, status, balance.

The battery-shaped graph shows telemetry history, not an inferred charge level. Voltage and percentage-valued sensors may use it; battery fill/cells are restricted to percentage sensors. Binary/gear sensors retain specialized choices. All 16 former renderer IDs remain valid with their former supported sensors. Schema v3 is additive: ui.themeOptions.minimal stores roundness (square/soft/round), border (none/subtle/strong), labels (muted/bright), glow (boolean); ui.themeOptions.racing stores ticks (off/light/dense), frame (cut/square/rail), graph (technical/clean), stripes, italic and glow (booleans). Missing or invalid fields are normalized; global colors, layout coordinates and per-block configuration survive migration. Reset this theme changes only the selected theme's options.

Native port: use a measured vector/canvas renderer with the same stable IDs and adaptive visual semantics; choose internal geometry by actual available content dimensions. Keep separate theme profiles. Test each format and size tier, missing data, text fitting and actual touch interactions. JS computation smoke tests covered 34,440 combinations of compatible sensor/style, dimensions, theme and sample values, checking for finite markup; these are not screenshot/visual regression or real-device tests. Browser/device validation is still required.

## v0.13 — Futurista theme

Third theme ID: `futurista`. Independent settings in `ui.themeOptions.futurista`: glass (clear/frosted/solid), aura (off/subtle/strong), hud (clean/technical/orbital), shape (capsule/angular/soft), spectrum (single/dual), motion (boolean, default false). Default profile: frosted, subtle, orbital, capsule, dual, false. Uses shared background and RGB colors, without changing block geometry, sensors or renderer IDs. Older theme profiles and schema v3 remain compatible.

Visual semantics: translucent layered glass surfaces, ambient background light, monospace readings, thin luminous arcs, optional orbital fragments, endpoint markers, HUD detail and dual-color accents. Same measured vector renderer for all 30 styles and live theme preview. Ambient motion is optional demo decoration, suppressed with reduced-motion preference and during layout/detail editing; native production should keep effects restrained and avoid distracting motion while driving. Android should approximate glass with composited layers if blur is not performant or supported.

Validation: 51,660 generated SVG cases over compatible sensors/styles, seven sizes, three Futurista HUD detail levels and four values (including missing data); finite markup, syntax, theme persistence and migration verified. Real-device rendering, readability, contrast, frame rate and host compliance remain pending.

## v0.14 — Dashboard-local pagination

Dashboard page navigation belongs inside the dashboard content region, not global app navigation. A permanent 48 logical pixel footer contains the current page name, page count, previous/next actions and scrollable page dots, plus compact vehicle/demo status. The footer is identical in normal and layout modes and hidden on dedicated detail screens. Page changes via swipe, dots or arrows update the active page and name. The footer consumes a small fixed portion of the former instrument area; saved grid coordinates and format-specific layouts are unchanged. Native implementation should adapt the control widths to the host content area and keep normal/edit geometry identical. Visual and touch verification on actual devices remains pending.

## Primary vehicle reference — confirmed 2026-12-08

User-confirmed target: Nissan Qashqai J12, 2024 post-facelift, 1.3 DIG-T petrol, 140 CV, manual transmission. The supplied vehicle photo shows a panoramic infotainment display with Android Auto in split-screen mode. Actual host app viewport size, resolution, available OBD-II PIDs, adapter compatibility, ECU-specific signals and Android Auto integration must be measured or tested on this vehicle; do not infer them from the photograph. Prioritize this vehicle for first hardware validation, while keeping the app generic and preserving user-entered vehicle profiles. First validation should cover standard engine/vehicle telemetry, then manufacturer-specific and derived readings, with unavailable data explicitly marked rather than invented. Editing remains stationary-only.


## v0.15 — My Car 2.0 and Retro

- Preserve existing dashboard/layout configuration via migration. Garage supports up to 8 vehicles with separate layouts, format, active page and history. Theme preferences are shared across vehicles.
- My Car stays in primary navigation. Overview, Statistics, Trip History and Garage views; today/week/month/year/all-time filters use local calendar boundaries and group whole trips by start date. Fuel economy is total fuel / total distance.
- This preview records only simulated data after starting a demo trip or connecting the simulated adapter. Pausing, disconnecting or switching vehicles finishes capture. Checkpoints every 15 seconds and on page hide reduce loss. Retention: 120 trips per vehicle and latest 120 five-second chart samples per trip. JSON backup includes history; trips can be exported separately. No GPS or backend.
- Retro: Classic (cream/chrome), Analog (dark/amber), Retro Digital (green segmented numerals). Presets initialize independent settings for bezel, dial face, backlight, needle color, typography, glass depth and texture.
- Android: replace localStorage with durable database, real telemetry and session lifecycle; implement sensor availability, cross-midnight aggregation and configurable retention. Verify Android Auto and OBD-II compatibility separately. Additional powertrain simulations and sensor discovery remain pending.
- Verification: JavaScript syntax, migration and 27,675 Retro instrument generation combinations checked computationally. Browser rendering, touch interaction, recording/storage end-to-end and real OBD remain unverified.


## v0.15.1 — Ignition-triggered recording, theme collections, mobile customization

- The demo engine signal is independent of the animated dashboard preview. A rising ignition/engine-session signal opens one trip; a falling signal closes it with endReason engine-off. Repeated on signals do not create duplicates. The demo can switch the engine on/off in My Car or Simulator, and simulator off/idle/driving presets signal the corresponding state. Pausing the animation does not terminate an active trip. Wall-clock elapsed time measures engine-on session duration, including stationary time; distance/fuel/RPM are integrated only from available simulated samples, without extrapolating through a hidden or paused browser. Coverage is shown as observed speed sample time / elapsed session duration. Checkpoints retain the same trip ID and are saved every 15 seconds and on page hide; a reloaded checkpoint is interrupted, not a confirmed engine-off. Disconnect, adapter changes, vehicle change and config replacement interrupt capture. The web preview cannot observe an actual engine or continue a closed browser session.
- Native requirement: use a reliable ignition/vehicle-ready/session signal when available, not only RPM zero (automatic start-stop and hybrid vehicles can temporarily stop the combustion engine). If hardware only supplies RPM, establish a validated fallback with debounce, data-loss state and explicit uncertainty. Do not equate OBD disconnect or missing values with engine-off. Use monotonic time for durations, durable database sessions and source/coverage metadata; keep the recording lifecycle independent of UI navigation. Actual Nissan validation is pending.
- Four collections / twelve stable theme IDs: Retro (retro-70 Heritage 70, retro-80 Nightdrive 80, retro-digital Digital 84); Atual (current-oem Precision, current-tour Grand Touring, current-sport Track Sport); Futurist (future-glass Prism, future-vector Vector, future-orbit Orbital); Minimal (minimal-pure Pure, minimal-mono Monochrome, minimal-paper Paper). Each theme has an independent palette and options; ui.themeId selects it and ui.themeProfiles stores individual settings. ui.theme and ui.themeOptions remain compatible effective renderer-family fields. Existing Retro presets, Racing, Futurista and Minimalist migrate to corresponding theme IDs without changing layout coordinates. The visual card library uses the same SVG instrument renderer with fixed sample data; active theme has live preview.
- Mobile phone shell: larger navigation and touch controls, theme category cards, chip-style settings, separate collapsible color settings. At <=700 CSS px outside full car display, dedicated block/grid/add inspector is reparented to an unscaled phone screen, retaining one editor state and shared block renderer. Layout controls have larger phone-sized proxies. Car header/footer/pagination are now 56/76/56 logical px; normal and edit mode reserve identical geometry, existing cell positions remain unchanged but actual instrument pixel area decreases slightly. Production car interaction still requires host restrictions and device testing.
- Validation: JavaScript syntax, migration/JSON roundtrip, 147,600 compatible theme/sensor/style/size/value SVG generation cases and simulated ignition lifecycle/integrals (duplicate start, deduplicated checkpoints, pause coverage, shutdown/interruption) computationally tested. Actual mobile rendering/touch, deployment, OBD-II and Android Auto remain unverified.


## v0.15.11 — Advanced Sensor Demo

The optional Advanced Sensor Demo button adds three editable dashboards to existing profiles without modifying existing pages: Driving Controls (accelerator, brake, clutch, brakeSwitch, gear, acceleration), Powertrain (torque, power, map, maf, fuelPressure, transTemp), and Environment & DPF (ambient, dpfSoot, dpfPressure, exhaustTemp). Fresh configurations include these pages; stable demoKind markers avoid duplicates on repeated activation. Dedicated layouts cover all three formats. The 48-second synthetic cycle exercises acceleration, gear changes, braking, thermal load, DPF signals and missing values. It cannot run during an active recorded demo trip, does not record trips, and restores normal demo data on exit. This is an accelerated display test, not a physical or vehicle-specific model, and does not imply DPF availability on petrol vehicles. Model tests checked all 16 advanced sensors for variation, valid ranges and missing data over two cycles (7,680 checks), all nine new layouts, duplicate prevention, existing layout preservation and JavaScript syntax. Real-device UI and actual OBD data are not validated.


## v0.15.2 — Statistics and powertrain profiles
- Live Demo now exercises the advanced sensors directly, without a separate launcher or automatic test dashboards. Untouched generated v0.15.11 pages are removed on migration; modified pages are retained. Recorded demo sessions use the normal simulated driving loop instead of the accelerated missing-data/charging exercise.
- My Car is a profile/configuration route; Statistics is a separate primary route with vehicle selector, period filters, list/compact history, and individual trip Dashboard, Graphs and Details. Garage management is secondary under My Car. Existing stored trips and page geometry are retained. No route/GPS data is collected.
- Per-vehicle powertrain: ice, mhev, hev, phev, bev. The 17 new EV sensor IDs cover traction battery SOC/SOH, voltage/current/power/temperature/charging, motor RPM/torque/power/temperature, inverter temperature, regeneration, net energy, instant/average energy consumption and range. Optional Electric Performance template is manually added. Electric consumption is stored canonically in kWh/100 km and can display Wh/km, km/kWh or mi/kWh; reciprocal units are unavailable for zero/negative net consumption. BEV normal simulation hides combustion-specific values. Mild hybrid and hybrid are generic synthetic profiles, not ECU-specific calibration.
- Trip powertrain is captured at session start. Energy is integrated as signed battery power over observed time; recovered energy is stored separately. Fuel and energy distance coverage tracked independently. Old trips retain legacy combustion interpretation; missing electric metrics remain unknown. Trip charts retain latest 240 five-second observations; prior legacy speed/RPM samples still render. The 120-trip per-vehicle preview limit remains. Native implementation needs durable telemetry, verified manufacturer-specific EV signal decoding, session-ready detection and host validation.
- Computational validation: 20,400 EV sensor checks across five powertrain profiles, 63,936 EV SVG renderer combinations, energy unit conversions, trip normalization and demo-page migration. JavaScript syntax checked. Actual phone UX, end-to-end recording, GitHub Pages deployment, native Android and OBD compatibility remain unverified.


### v0.15.2 — Consumption preference correction
Fuel unit preference is per vehicle (L/100 km default, km/L, US mpg, UK mpg). ICE and MHEV expose fuel preferences only, HEV exposes fuel as primary and electric consumption as complementary, PHEV exposes both, BEV exposes electric only. Electrical monitoring remains available for MHEV. Fuel/energy stored values remain canonical; conversions apply to instantaneous/average instruments, simulator outputs, trip summary and history. Reciprocal units return unavailable for zero consumption. Existing profiles migrate to L/100 km. Five powertrain visibility cases, conversions, profile roundtrip and 7,296 fuel instrument generation cases checked computationally; mobile visual validation remains pending.


## v0.15.3 — Independent save files and historical demo

- Save files use a versioned localStorage envelope (autoTelemetryStudio.saves.v1) with activeId and up to 20 named slots. Each slot contains an independent complete v3 configuration, including its garage, vehicle profiles, dashboards, theme preferences, OBD settings and trip records. The existing v2 storage is migrated into the personal slot and left untouched as a legacy backup. The personal slot stays active on first migration. A separate, clearly identified synthetic history slot is created initially; no demo trips are inserted into personal history. Deleting the demo slot does not recreate it on subsequent loads; the user can explicitly create a new demo slot. New personal slots start with default dashboards and no history. Deleting the last slot creates a blank replacement.
- Save files settings support opening, renaming, deleting, creating blank/demo saves and exporting/importing JSON. Import accepts the previous raw configuration format and the new named save envelope; import creates a separate slot. Reset affects only the active slot. Switching an active recording requires confirmation and finalizes it as interrupted before changing slots. A failed storage write does not activate or delete a slot. Storage is browser-local, subject to quota; JSON export is recommended for durable backup.
- Historical fixture: 25 synthetic completed trips (24 in Jan–Dec 2026 up to Dec 7, one Nov 16 2025), 1,417 km total, 41 samples per trip, a sample Qashqai mild-hybrid profile and explicit fixture markers. Annual statistics includes a year selector. All demo values are fictional, not actual vehicle measurements.
- Computational tests verified counts, date bounds, speed/distance sample integration, trip normalization, save roundtrip and isolation, empty save and JavaScript syntax. Browser persistence/switching UX, actual rendering and deployment remain unverified.


## v0.15.4 — Statistics analytics

- Statistics period selection supports day, week, month, year, all history and custom inclusive local calendar dates. Calendar arrows navigate historical periods; year selector supports years present in the save. Filters operate on whole trips by local start time, using an exclusive next-day end boundary. All totals, history and trend charts use the same filter. Save switching resets the period selection; saved data and dashboard layouts remain unchanged.
- Overview combines a distance hero, key metrics, selectable trend chart, companion efficiency and average-speed charts, longest/average trip insights and collapsible full metrics. Chart bins adapt to period length (daily, weekly, monthly, annual); consumption is weighted by observed distance and calculated from canonical energy/fuel totals before unit conversion. Missing averages are gaps, not zeros. Trend selection supports chart taps and a range control for reading individual dated bins. Trip Dashboard combines key metrics with speed, RPM, applicable fuel/battery telemetry and all metrics; Graphs provides additional channels where available. Trip graph x coordinates reflect elapsed sample time. No synthetic interpolated measurements are added to stored trips. Live trip analytics update at a reduced cadence.
- Tested computationally: 2026 and 2025 selection, December custom date interval, invalid dates and year rollover, bin counts and distance sums, weighted consumption, JS syntax and twelve chart generation cases including negative, zero and missing values. Actual browser rendering, touch interaction and GitHub Pages deployment not verified. Native Android remains unchanged.


### v0.15.4.1 — Calendar selectors
Statistics month selection uses Portuguese month abbreviations Jan–Dez and a separate year selector. Week selection uses ISO week-year and week number, Monday–Sunday, including week 53 where applicable; actual dates remain visible. Chart monthly labels use month abbreviations and weekly bins align with calendar Mondays, retaining partial boundary weeks. Tests checked 2,661 ISO weeks in 2000–2050, year transitions, partial weeks, month labels and JS syntax. Mobile/browser UI and deployment remain unverified.


## v0.16 — Android integration milestone 1 (phone preview)

The Android launcher opens TelemetryStudioActivity, an offline WebView containing the existing docs/preview assets at build time. The activity serves only allowlisted APK assets under a local HTTPS origin, blocks external navigation and network resources, and uses an explicit narrow bridge for JSON export and legacy settings. Android document picker integration is provided for importing JSON/photos and exporting saves/trips. WebView storage is separate from the website and legacy protobuf preferences; existing web saves must be exported/imported manually. The header labels this as an Android v0.16 preview; simulated values and recording limitations are unchanged.

The original SettingsActivity remains accessible from Settings > Android integration > Abrir AA Torque original. CarService/MainCarActivity and native telemetry code remain unchanged. The application ID, SDK/Gradle versions, Java 17 configuration and upstream versionCode are retained to support an in-place debug reinstall. This is a staged phone UI integration, NOT a completed native instrument renderer or a new Android Auto dashboard. Next gate: user verifies the original AA Torque launches in DHU, pulls staging and builds/installs the new phone activity, tests storage/document pickers and rotation; then implement a shared persisted dashboard model and native car renderer with read-only driving interactions. The existing AA Torque projection integration is unofficial and availability on modern Android Auto hosts is not guaranteed. No real OBD support has been added in this milestone.

Validation: inspected existing Android entry points and build configuration; shared HTML JavaScript syntax checked. New Kotlin/manifest/asset packaging has not yet been compiled or run on a device by the assistant.


## v0.16.1 — Android Auto experimental projection

- MainCarActivity selects StudioCarFragment by default; Settings > Android Auto > AA Torque original selects the original DashboardFragment on the next projection session. CarService and upstream application ID, SDK, Gradle and versionCode are unchanged.
- Both phone and projection use the bundled shared SVG renderer and themes, through the same local-only HTTPS asset host. The projection has its own read-only bridge, no DOM storage, no file chooser and no export or editing actions. It displays the selected dashboard with previous/next buttons and swipe, and no phone-level navigation. This is a stationary DHU experiment using the existing unofficial projection SDK, not a Play Store-approved Android Auto integration or a native Canvas renderer.
- The phone publishes a version-1 JSON snapshot after successful save-store writes (including save and garage switches), with the active save/vehicle identity, dashboard pages, layouts, active page, display settings, theme profiles and non-identifying display vehicle fields. No trip history, garage contents, VIN, photos or OBD connection credentials are copied. The Android store uses AtomicFile, a 3 MB UTF-8 limit and deduplicated writes. Projection polls the last committed snapshot once per second while visible; no config snapshot is written from the car. A phone active-page change selects that page; otherwise the local car page is preserved across theme/layout updates when still present. The phone's selected preview aspect is not changed by the car.
- The car chooses portrait when available width/height is below 1.15, ultra-wide at 2.05 or higher, standard otherwise. The selected independent grid is rendered in a stage fitted to the entire available viewport with scaled controls. The car's simulator is independent of the phone's and does not record trips; simulated data/no OBD is always labelled. No snapshot yet means a default unsynchronized demo. The phone has a visible projection sync status and theme-matched system bar colors.
- Failure to initialize or a renderer crash shows a recovery screen instructing the user to select AA Torque original in the phone settings and reconnect.
- Validation: JavaScript syntax checked against the shared HTML; isolated JS tests covered 5 viewport sizes, active identity, snapshot exclusion of private/irrelevant fields, first config sync, local page preservation, phone page changes, unchanged snapshot deduplication and vehicle powertrain change. No Android compile, actual DHU rendering, WebView lifecycle, input or real vehicle behavior verified by the assistant. Next test: pull staging, sync, Run on the phone, confirm sync status, fully reconnect DHU, open AA Torque, switch pages, change theme/layout on phone, resize DHU and verify legacy fallback. Continue only after device validation.


## v0.16.2 — responsive polish and complete stationary Studio UI

- The original car SDK title is hidden using its existing `hideTitle()` API, including when the car menu updates. The shared renderer increases projection sensor label space and footer arrow/page label legibility.
- All nine default Engine Performance / Fuel Stats / Electric Performance grid variants now fully occupy their cells. Standard, wide and portrait have independently designed layouts. The old preset migrates only when the page name, ordered sensor/type/size signature and all previous grid dimensions/rectangles exactly match the old generated preset. All other layouts remain as configured (normal validation still applies); the user may deliberately have retained a grid identical to the old default, which is indistinguishable from an untouched preset.
- Phone Settings > Android Auto > Interface do carro > Studio completo · teste estacionário / DHU enables the full car interface for the next projection session. Explicit confirmation is required. The default mode remains dashboard-only. There is NO reliable parked/moving detection yet; the full mode is exclusively for stationary experiments, not driving.
- Full mode uses the original five-route navigation, dashboards, My Car/garage/profile, Statistics/history and trip details, the existing grid/block editor with undo/preview, Settings/theme gallery/12 themes, save management and local demonstration controls. It renders all three formats and offers an automatic-format reset. In-display dialogs replace platform JS prompts for car tests. Import/export of files and photo selection remain phone-only. Simulated trip records and local edits in car mode are temporary, isolated from the phone's persisted save store.
- Enabling full mode publishes a sanitized local snapshot of save slots/vehicles, history and profile photos. VIN, ECU identification/calibration and adapter name/host/port are not transmitted. Normal mode still publishes only its minimal dashboard snapshot. The atomic UTF-8 snapshot limit is 8 MB; oversized full snapshots fall back to a dashboard-only copy with explicit warning. Snapshot polling first compares a lightweight native revision token and transfers JSON only when changed. Local editing, open confirmation dialogs and demo trips prevent automatic replacement; Settings > Recarregar save do smartphone explicitly discards temporary changes and reloads the phone copy. Phone edits still synchronize automatically when the car copy is clean. No write-back bridge is exposed from the car.
- The projection retains the existing shared SVG/WebView implementation and unofficial AA Torque host. No OBD transport or real vehicle safety detection is added, and native Android application versionCode and dependencies are unchanged.
- Validation: 135 isolated JavaScript assertions passed (nine presets: exact coverage, non-overlap, old preset migration, preservation of modified grids; sanitized normal/full snapshots, both saves, 25 demo trips, garage, isolation, refresh/revision, five viewport sizes, manual format, oversized snapshot fallback). Test script: `node tools/test-studio-projection.mjs`. HTML JavaScript syntax checked. Actual Android build, DHU rendering, dialog input, scrolling, editing and title visibility must be verified by the user; no browser/device test completed by the assistant.


## v0.16.3 — projection input stability

Reported crashes when opening screen size and sensor selectors share the use of native WebView select popups. This is a plausible cause, not confirmed by an Android crash stack trace. All full-mode select fields (including dynamically constructed inspectors, grid sizes, garage, units, theme options and statistics periods) now use an in-page button and option panel. The original form controls stay hidden and preserve their existing change handlers and values. Native text, date and color controls also receive in-display proxies with a touch keyboard, date validation and hexadecimal color entry/swatches. File operations remain phone-only. Native WebView dialogs and file chooser requests are blocked in the car fragment; JS warnings and errors are recorded in Timber/Logcat. The phone retains its existing input behavior. No driving permissions, real telemetry or persisted car write-back have changed.

Validation: 135 previous isolated assertions plus 16 projection-control assertions passed (selection, cancellation, disabled/detached controls, programmatic synchronization, event dispatch, date/color/text commit and unchanged phone behavior). Run node tools/test-studio-projection.mjs and node tools/test-projection-controls.mjs. JS syntax checked. Actual Android compile and popup stability still require DHU retest; if crash persists, collect AndroidRuntime/FATAL EXCEPTION from Logcat.


## v0.17 — independent real OBD telemetry (first hardware milestone)

- New native foreground connected-device service, independent of Torque Pro: paired Bluetooth Classic RFCOMM/SPP and TCP on an already-connected Wi-Fi network with an explicitly entered local IPv4 address and port. Android 12+ paired-device permission and optional Android 13+ notification permission are requested from the phone. BLE GATT and USB serial are deliberately disabled for real mode; they require separate transport implementations. Wi-Fi adapters can conflict with wireless Android Auto. One user-started session at a time; six-hour upper session limit, explicit disconnect/reconnect, no automatic background restart.
- ELM adapter setup and SAE J1979 Mode 01 only. Discovery queries 0100/0120/0140/0160 only when the previous bitmap advertises the next range. The 18 supported decoder PIDs cover speed, RPM, load, coolant, manifold pressure, intake temperature, MAF, throttle, fuel rail pressure, fuel level, barometric pressure, ECU supply voltage, ambient temperature, accelerator pedal D, oil temperature, fuel rate, actual torque percent and reference torque. Internal auxiliary PIDs are used only for derived metrics. Boost, torque, power, acceleration and instantaneous fuel economy are calculated only when prerequisite readings exist and timestamps are sufficiently close. Ambiguous multi-ECU replies are not guessed. No DTC clearing, ECU coding, manufacturer-specific requests or fabricated EV SOC/energy values.
- Native service publishes timestamped values shared by both phone and car WebViews. Explicit real/demo selection persists; missing, expired, wrong-vehicle and unsupported data display a dash. The UI never silently falls back to simulated readings when a real connection fails. Real mode disables simulator actions and switches the car to read-only dashboard navigation; full Studio remains for stationary simulation, and returning to it requires reconnecting Android Auto in demo mode. No reliable parked/moving detection is implemented.
- Trip capture begins on observed movement (>1 km/h), stays active through temporary zero RPM / zero speed (start-stop and hybrids), and ends on explicit disconnect, loss of ECU/transport, process interruption or session timeout. It does NOT claim to know ignition/READY state. Native foreground service samples with bounded time intervals, integrates observed speed and paired fuel-rate/speed only, checkpoints every 15 seconds to AtomicFile, and retains finalized trips in a persistent outbox (200 pending maximum, new sessions blocked if full). Pending records are imported into the original save/vehicle when the phone UI is visible; ack only after successful storage, with idempotent import. Orphaned records remain exportable rather than being silently reattributed. Real history is not arbitrarily capped; device WebView storage quota still applies, with failed imports retained in native outbox. Statistics filter real and simulated trips separately; generic EV/hybrid-specific values remain unavailable unless implemented and supported. No ECU ignition inference or guarantee of automatic reconnection.
- Validation: compiled the exact Git blob of ObdProtocol.java with javac and ran 40 standalone decoder/discovery assertions. Ran existing 135 layout/projection assertions, 16 input-proxy assertions, and 19 new OBD Studio assertions (freshness, no simulated substitution, valid zero readings, source preservation, original vehicle attribution, deduplication and separate statistics). Total 210 logic assertions; JavaScript syntax checked. Actual Android APK compilation, service lifecycle, permissions, Bluetooth/Wi-Fi hardware, ECU support, real trip persistence and DHU runtime remain unverified in this environment. First test must be stationary with a known compatible adapter. Application ID and Gradle/SDK settings unchanged.

Tests from repo root:
- node tools/test-studio-projection.mjs
- node tools/test-projection-controls.mjs
- node tools/test-obd-studio.mjs
- javac -d /tmp/obd-test app/src/main/java/com/aatorque/stats/obd/ObdProtocol.java tools/ObdProtocolTest.java && java -cp /tmp/obd-test ObdProtocolTest

Android permissions and foreground service requirements: https://developer.android.com/develop/connectivity/bluetooth/bt-permissions and https://developer.android.com/develop/background-work/services/fgs/service-types . PID formula cross-reference: https://github.com/gmaniak/python-OBD/blob/master/docs/Command%20Tables.md .


## v0.17.1 — bidirectional dashboard synchronization

The phone remains the canonical save owner. The projection can enqueue changes to the active dashboard selection in normal/real mode, and to themes, dashboard structure, instruments and layouts in full stationary simulation mode. Car format selection is a local preview override, not a change to the phone's selected preview format. Grid-only changes are scoped to a page and format; changes to shared sensor/page structure are atomic across formats. Independent changes can merge; concurrent changes to the same field are rejected rather than silently overwriting the phone's current value. Page-structure and theme-profile conflicts are intentionally conservative.

A private AtomicFile queue holds at most 64 edits / 8 MB across projection disconnects and app restarts. The phone polls while visible and on visibility restoration, applies compare-and-set patches to the originating save and vehicle, validates the normalized configuration, persists the canonical store and republishes before acknowledging. Persistence/publication failures leave entries pending for retry; idempotent application avoids duplicate edits. Missing targets and conflicting changes are rejected with a status message. Active phone/car editors defer incoming refreshes. The car replays matching pending patches after reconnect; while entries await phone acknowledgment the car preserves its local view. Queue storage failure is not reported as a successful save. Phone-only fields (including OBD settings, VIN, garage/save management, vehicle profile and trip history) never enter the edit patch. Demo trips from the car remain local. Real trip recording remains native and separate. The full stationary editor is still disabled in real OBD mode; no new driving permissions or parked-state inference.

Validation in this environment: JS syntax and 195 isolated assertions passed (135 projection/layout, 16 input proxy, 19 OBD Studio, 25 new sync assertions). New test: node tools/test-studio-sync.mjs. Tests include independent-format merge, same-field conflict, sensor structure, geometry validation, offline replay, ordered acknowledgments, rollback on persistence failure, publication retry, original vehicle attribution and protection of phone-only fields. Native queue I/O, Android compilation, actual DHU interaction, process lifecycle and vehicle compatibility remain unverified. Test with phone open, then closed/reopened, and confirm the same save/vehicle. No changes to master or OBD transports.


## v0.18 — Revline

- Revline is the chosen app name, with matching dark/mint tachometer vector icon across launcher, Android Auto manifest labels, web manifest and Studio header. Android adaptive and fallback resources use the same artwork; application ID, save storage keys, Android SDK/Gradle and existing dashboard IDs remain unchanged. Android Auto may cache the former launcher label/icon until reconnection. Legacy Torque integration remains available as before. No trademark clearance is claimed.
- Settings now opens a five-category icon grid: Connection, Appearance, Dashboards, Saves & backup, Simulator. One category is shown at a time; original controls/IDs and handlers remain in place. Studio synchronization stays as its own panel on the settings home, outside the categories. Category Back and Android hardware Back return to the hub. Simulator tile is disabled in real mode, and an open simulator section returns to the hub if real mode becomes active.
- 55 catalog sensors, six added: engineHp (mechanical hp), engineCv (metric CV), baro (absolute barometric pressure, PID 33), shortFuelTrim (bank 1 PID 06), longFuelTrim (bank 1 PID 07), sparkAdvance (cylinder 1 ignition advance, PID 0E). HP/CV derive exclusively from engine kW using 745.699871582 W/hp and 735.49875 W/CV, respectively. The native decoder uses supported actual torque percentage, reference torque and RPM; all three must remain coherent. Supported torque PIDs are prioritized alongside RPM. When kW is unavailable, HP/CV are absent rather than substituted with nominal power or simulation. Simulated conversion follows the same constants; manual HP/CV sliders are disabled to prevent independent values. The new instruments are available through the existing sensor picker and layout system without altering existing layouts.
- Verification: all 252 isolated JS assertions passed (135 projection/layout, 16 input proxy, 19 OBD Studio, 25 bidirectional sync, 57 new Revline catalog/units/settings tests). The exact checked-in ObdProtocol.java and ObdProtocolTest.java Git blob hashes were reproduced locally; compiled with javac and executed 53 decoder assertions successfully. Total 305 assertions. No full Android APK build, Android Auto/DHU visual render, or real ECU test was performed here. The selected name is a creative choice, not a registered/trademark-checked brand.
- New regression script: node tools/test-revline.mjs. PID definitions: https://obd-data.com/pids/ ; https://obd2pid.com/pids .


## v0.18.1 — phone-to-car refresh fix

Reported on v0.18: car-to-phone edits applied, but phone-to-DHU changes did not appear. Code audit found receive-side refresh blocked indefinitely by an open edit mode, ongoing local demo trip, or pending car edit queue; polling was also gated on document.visibility. No device log established which guard triggered the observed failure. The projected WebView now polls configuration revisions even when document.hidden reports true and requests a refresh on native resume. Incoming revisions are deferred only for active drag/hold, open inspector/modal, active page scrolling, or failed unsaved local edits. Pending patches are reconciled individually against newer phone snapshots; compatible edits are replayed and conflicts leave the canonical phone field intact. An idle editor remains open, while its selection/undo state is reset when an incoming configuration is applied. A same-vehicle local demo recording survives a configuration refresh; switching identity/powertrain ends the local demo. Projected format remains independent. No changes to OBD transport, app ID, saved data schema or master.

Verification: 261 isolated JavaScript assertions passed (144 projection/layout including 9 new regression cases, 16 input proxy, 19 OBD Studio, 25 bidirectional sync, 57 Revline). Tests cover phone theme updates with an idle editor, dashboard changes during local demo recording, deferred active drag and later refresh, merging pending layout and incoming theme changes, format independence, receipt convergence and conflicting edits. Native compile and actual DHU retest remain pending.
