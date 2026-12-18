# Pressure tiers: basic, standard, premium

Status: built 2026-12-09. Module split, `stepper`, the schedule detector, `hover`, the standard
COURTESY detector and `PoolLane` on simple and pro are built and tested in-process. Bench smoke on
128 (max, `PARTITIONED`, `reflex`) is pending.

## Goal

Fetch as many documents as possible without disturbing the source's production users. A task
reports each source call's latency through `ctx.pressure(channel)`; the pressure engine keeps that
latency under the source's limit D by changing how many threads run. The tiers sell more of that
capability, never a crippled copy of one algorithm.

## Licensing

| Edition | Default provisioning | Additional licensing |
|---|---|---|
| simple | basic | + standard |
| pro | basic + standard | + premium |
| max | basic + standard | + premium |

What runs is decided by which jars are on the classpath plus the `taskmesh.pressure.*` properties.
A premium component is never reachable from the basic tier: its classes and its auto-configuration
live only in `taskmesh-premium`.

## Components per tier

| Component | basic | standard | premium |
|---|---|---|---|
| pressure engine, reading tracker (`bounded`), latency detector (`latency`), `PoolLane` | yes | yes | yes |
| usage-mode detector | `schedule` (NORMAL / COURTESY by timetable) | `courtesy` (COURTESY by latency) | `cussr` (COURTESY + OVERCLOCK, `l0`) |
| adjuster | `stepper` | `hover` | `reflex` (default), `sentinel` |

The latency detector stays common, behind the `PressureDetector` interface, so it can move out later.
The curved model and its mode reactions (OVERCLOCK target lift, COURTESY growth factor) are shared by
standard and premium; only the detector feeding the mode differs.

### basic: `stepper` + `schedule`

Additive increase, multiplicative decrease against D alone. One decision per closed block:

- block failing, or body above D: cut `max(1, round(threads × 0.25))`, then settle 2 blocks;
- body at or below `0.9 × D` for 2 blocks in a row, and every thread busy: add one thread;
- in COURTESY: grow only after 4 blocks at or below `0.8 × D`; cuts unchanged;
- otherwise hold. `target()` returns D.

`schedule` reads `taskmesh.pressure.courtesy-schedule`, e.g. `MON-FRI 09:30-18:00, SAT 09:30-13:00`
(day ranges may wrap, `FRI-MON`), in `taskmesh.pressure.courtesy-zone` (default the JVM zone).
Node-wide; unset means always NORMAL. A window it cannot read fails startup.

### standard: `hover` + `courtesy`

`hover` is the curved model with the noise-confirmed above-D cut (`CurvedPressureAdjuster.hover()`).
`courtesy` enters COURTESY when the median of the newest 3 block bodies is above `2D − R`, and leaves
after 3 blocks at or below that line. No `l0`, no OVERCLOCK. `cussr` reuses the same test
(`CourtesyDetector.medianBody`, `courtesyLine`).

### premium: `reflex`, `sentinel` + `cussr`

The tuned curved model with `cussr` (COURTESY and OVERCLOCK), `l0` from `edms_source` or learned
alone, `l0 / live nodes`. `reflex` cuts on every block above D; `sentinel` cuts on a block above D
only when it is beyond `D + 1.0 × noise` or the block before was also above D. `reflex` is the
default: proven over 12 h. `l0-target` was dropped.

Both stay in premium (decided 2026-12-09). The 8-hour T9 torture run on 223 showed no clear winner:
`sentinel` 17.4 docs/s, 5,615 s above D; `reflex` 17.6 docs/s, 5,765 s above D; above-D cuts 277
against 279. That load went above D for several blocks in a row, so the confirmation rarely held a
cut back. Guidance: `reflex` by default; `sentinel` for noisy sources with brief one-block spikes,
where the short burst and flicker scenarios favoured it. Revisit after a long run on a noisy-source
load.

## Module structure

```
taskmesh-spi        PressureAdjuster, PressureDetector, UsageModeDetector, ReadingTracker, views
taskmesh-pressure   PressureEngine and helpers, SteeredLane, PoolLane, LatencyPressureDetector,
                    BoundedReadingTracker; basic: StepperAdjuster, ScheduledCourtesyDetector,
                    CourtesySchedule; auto-config: PressureTracker, BasicPressure, PressureRoles;
                    PressureSettings, PressureEngines (builds an engine for any lane)
taskmesh-standard   curved model (CurvedPressureAdjuster, DropCurve, CurveGrowth, ...),
                    CourtesyDetector; StandardPressureAutoConfiguration (hover, courtesy)
taskmesh-premium    CusSrDetector, CUSUM / SR detectors, LoadShareScore, OverclockThroughput,
                    PremiumAdjusters (reflex, sentinel); PremiumPressureAutoConfiguration
taskmesh-max        PartitionedLane and partition wiring only
taskmesh-simple/pro PoolLane wiring
```

Dependencies:

```
taskmesh-simple  ──▶ taskmesh-pressure
taskmesh-pro     ──▶ taskmesh-pressure, taskmesh-standard
taskmesh-max     ──▶ taskmesh-pressure, taskmesh-standard
taskmesh-premium ──▶ taskmesh-standard ──▶ taskmesh-spi
```

A consumer adds `taskmesh-standard` (simple) or `taskmesh-premium` (pro, max) for the licensed extra.
Each tier's auto-configuration registers its names before `PressureRolesAutoConfiguration`, which
fills any unset role with its no-op. A name whose jar is absent leaves the no-op and the engine logs
a warning at start.

## PoolLane

`PoolLane implements SteeredLane` for an engine without partitions (simple, pro). One thread pool,
nothing to share out, so no `NodeCeiling`: a step resizes the pool on the fly.

| Method | PoolLane |
|---|---|
| `allotment(key)`, `currentPool()` | the engine's current pool size |
| `active(key)`, `activeTotal()` | the engine's active workers |
| `maxPool()` | `taskmesh.worker-pool-size` |
| `stepAllotment(key, step)` | `adjustPoolSize(current + step)`, bounded to 1..max |
| `saturated(key)` | every worker busy |
| `scopeOf(scope)`, `cellKey(key)` | every channel runs as one partition-scoped cell keyed `pool` |

`SteeredLane` gained two defaults, `scopeOf` and `cellKey`, both identity; `PartitionedLane` is
unchanged. On simple and pro there is one cell per channel, so a source channel and a target channel
each step the same pool. Bound after the engine is built:
`lane.bindPool(engine::currentPoolSize, engine::activeTaskCount, engine::adjustPoolSize)`.

| Setting | Role |
|---|---|
| `taskmesh.worker-pool-size` | the most threads; pressure never goes above it |
| `taskmesh.initial-pool-size` (default 2) | the start, passed to the engine only when an adjuster is set |

With no `taskmesh.pressure.adjuster` nothing changes from before: no `PoolLane`, no pressure engine,
the pool fixed at `worker-pool-size`.

| Edition | Lane |
|---|---|
| simple, pro | `PoolLane` |
| max, `queue-mode: PARTITIONED` | `PartitionedLane` |
| max, `queue-mode: FIFO` | none (backlog) |

## Testing (done)

| Test | Where | Proves |
|---|---|---|
| `StepperAdjusterTest` | pressure | quarter cut, min 1, settle, +1 after calm, hold near D, no growth unsaturated, COURTESY rules, failing cut, block read once |
| `ScheduledCourtesyDetectorTest` | pressure | windows, Saturday, wrap-around ranges, empty, bad input, clock and zone |
| `PoolLaneTest` | pressure | resize, bounds, saturation, one cell; engine cuts the pool above D |
| `PressureRolesAutoConfigurationTest` | pressure | each tier's names; basic alone cannot reach `hover`, `courtesy`, `reflex`, `cussr` |
| `KneeSourceStepperTest` | simple, pro (H2) | end to end on a knee source |
| existing curved, cussr, engine, max tests | standard, premium, pressure, max | the move changed no behaviour |

The knee source is a fair semaphore of 4 permits around a 20 ms sleep; each task makes 5 fetches and
reports each latency on channel 1, band 30-60, 1 s blocks. Phase 1 starts the pool at 24 and checks
it is cut to 4-14 within 20 s; phase 2 forces the pool to 2 and checks it grows back into 4-14.
Windows sleeps about 31 ms for 20, so the knee there sits near 7 threads; the bounds allow for it.

## Consumer changes (emgr, done)

- imports `com.palmyralabs.taskmesh.max.pressure.*` became `com.palmyralabs.taskmesh.pressure.*`
  (`PressureSnapshotReport`, `BackpressureDiagnosticsService` and its test; emgr-calibrate `Steer`,
  `Replay` also use `premium.*`);
- `runtimeOnly taskmesh-max-latency` became `runtimeOnly taskmesh-premium`; emgr-calibrate pulls
  `taskmesh-pressure`, `-standard`, `-premium` without transitives;
- yml unchanged (`usage-mode: cussr`, `adjuster: reflex`); `PressureRoleStartupCheck` still allows
  only `reflex` and `sentinel`.

## Backlog

- Schedule detector for standard and premium.
- Latency / metric separation (a later `LatencyMath`), so other metrics can feed the same tiers.
- Runtime licence key.
- `PoolLane` for max in FIFO mode.
- Live-node count on pro: `NodeHeartbeatWriter` there has none, so `cussr` on pro treats the node as
  alone (`l0` not divided).
- Knee test with a background load taking permits mid-run.
- Whether `stepper`'s constants need a bench round before release.
