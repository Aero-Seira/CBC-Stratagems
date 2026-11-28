# Strike destruction on NeoForge 1.21.1

| Milestone | Presets | Server behavior |
| --- | --- | --- |
| Phase 1 | HEAVY (380mm), SUPER_HEAVY (500kg) | Instant excavation and core hit, followed by a scheduled surface wave |
| Phase 2, locked for the next milestone | FISSION, FUSION | Prompt flash and crater, Mach shock, sustained surface blast and scorch |

Distances are Minecraft blocks, times are server ticks, and damage is in health points. Phase 1 uses the existing protocol 10 impact packet. The implementation and test fixtures are original MIT code.

## Ownership and lifetime

Only a pending, marked CBC shell's main `ShellExplosion` qualifies. On the server, `CbcExplosionCompat` consumes the marker and broadcasts the impact packet once. For an enabled, supported preset it clears the two mutable `Detonate` lists, then passes the level, explosion center, preset, direct source and indirect owner to `StrikeDestructionManager.trigger`. CBC proceeds through finalization and sends its native sound/effect packet. Unmarked shells, other explosion classes, disabled destruction and Phase 1 nuclear impacts use ordinary CBC gameplay.

CBC also has a block-transformation callback *during* ray collection. A narrow hook at entry to vanilla `Explosion.explode` turns off CBC's per-explosion terrain permission for the claimed shell before the first ray. CBC assigns this flag after `ExplosionEvent.Start`. This ordering protects surviving crater walls even with CBC's surroundings transformations enabled. The effects of the projectile's preceding flight and collision remain part of CBC's projectile simulation.

The `destruction` package owns terrain, entity hits and scheduling. Its only mod inputs are the common preset and server configuration. `StrikeDestructionEvent` is a synchronous, non-cancellable NeoForge game-bus notification issued once before the custom core hit. Its accessors expose `level()`, `center()`, `preset()`, `craterRadius()`, `outerRadius()` and nullable `owner()`. The radii include per-strike variation and the configured multiplier. External listeners can schedule independent work against these values.

Tasks belong to their `ServerLevel`. One FIFO rotation per server shares work across blasts in every dimension on `ServerTickEvent.Post`. Each eligible task receives at most 64 explicit block edits and 512 scan steps before moving to the back. Both remaining allowances span task boundaries, and the rotation position carries across ticks. The global scan ceiling is eight probes per configured edit. Empty columns, row transitions and air probes consume scan allowance. An unfinished cursor resumes at the same column and height. Unloading a level discards its tasks, stopping a server discards its queue, and disabling destruction drops queued waves at the next scheduler tick. Tasks are transient across world saves.

Terrain and cover queries use immediately available full chunks. Missing columns are skipped permanently, missing cells block sight, and edge edits require loaded neighboring cells. World height bounds also apply. The scheduler acquires no chunk tickets.

## Phase 1 guardrails

| Server setting | Default | Allowed values | Effect |
| --- | --- | --- | --- |
| `destruction.enabled` | true | boolean | Select custom handling for supported shells and enable the destructive debug command |
| `destruction.radiusMultiplier` | 1.0 | 0.25–2.0 | Scale spherical ray reach, initial power and outer wave radius together |
| `destruction.dropChance` | 0.05 | 0–1 | Base chance of a loot roll before preset scaling |
| `destruction.maxBlocksPerTick` | 3000 | 250–20000 | Server-wide scheduled wave edits per tick |

**Tick-zero work is synchronous.** The server traces and excavates the entire core during impact. Each core charges its actual edits against the current server tick. A core may exceed the configured edit budget. Queued waves use the remaining allowance, and resume on the next tick when the allowance is exhausted. Doubling the radius roughly quadruples the ray count and can increase the volume of affected terrain eightfold.

### Craters and loot

| Preset | Spherical core radius (Rc) | Outer radius | Nominal expansion | Loot roll / stack cap |
| --- | --- | --- | --- | --- |
| HEAVY | uniform 11–13 | 2 Rc | 5 ticks | 1.5 × base (7.5% default), 48 stacks |
| SUPER_HEAVY | uniform 21–25 | 2 Rc | 10 ticks | 0.5 × base (2.5% default), 64 stacks |

Each strike traces a rotated Fibonacci sphere from the actual fuze position. The ray count is `ceil(4π Rc² / 0.9²)`, about 2,235 rays at Rc = 12 and 8,207 at Rc = 23. Each ray starts with `Rc × (0.82 + 0.32 × random)` power. It advances in half-block steps, splitting at every voxel face and charging the exact path length through each material. An open-air ray reaches Rc in any direction. Block centers within Rc are eligible for excavation on the impact tick.

The voxel cache snapshots states from loaded chunks on first access and caches the attenuation per unit distance. Air costs 0.75 power per block. For solids and fluids the calculation uses the greater of block and fluid explosion resistance. With `m = max(0, resistance) + 0.3`, the additional cost per block is `1.10 + 0.088m` in bulk material and `0.21 + 0.075m` for a voxel with an air-exposed face. This lets a grazing ray excavate farther along the surface than a ray tunnelling through solid ground. Thin walls, ceilings and suspended floors can be reached through intervening air. A negative destroy speed, resistance of at least 1200, or unavailable terrain stops a ray at the first crossing. Untouched solids next to ray-sampled air receive a targeted ray to catch thin structures between adjacent rays. When six carved neighbors surround a surviving voxel, a targeted ray rechecks it using the strongest sampled energy and the same terrain cache. This resolves isolated sampling gaps while retaining the resistance and cover checks on the entire path.

At default scale, flat grass and dirt typically yield a surface reach of about 9–12 and a central depth of 6–9 blocks for HEAVY, or about 18–23 and 11–15 for SUPER_HEAVY. In stone the corresponding ranges are about 7–10 and 5–7, or 14–19 and 9–13. These are tuning ranges. The strike radius, individual rays, voxel alignment and terrain determine the actual rim.

A bit set records excavated solids. The server clears them bottom-up with `UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE`, checking that callbacks have preserved the original state before each write. One pass over the exposed faces notifies surviving neighbors and schedules touching fluids. The core writes only air.

On a selected loot roll, `Block.getDrops` receives the original state and live block entity. Items spawn after a successful clear. One per-blast stack allowance covers the core, ring, inventory ejections and synchronous support-loss callbacks. Ordinary loot honors the world's block-drops rule. No fire is placed.

### Conventional wave and entity hits

Shell boundaries are `Rc × (1 + step / duration)`. A voxel belongs to exactly one shell when its center's 3D distance satisfies `inner < distance ≤ outer`. Each column uses the spherical cross-section to bound its eligible heights, including the caps above and below the impact. The cursor uses the world-surface and motion-blocking-without-leaves heightmaps to locate exposed blocks, skips empty chunk sections, and stops two blocks below natural ground. A roof or elevated window can share a column with a lower target. Natural rock and soil survive the wave.

Glass and panes (including stained variants), ice, lanterns, torches (including redstone), leaves, vines, flowers, grasses, ferns, crops and snow layers are wave targets. Inner shells also break fences, gates, wooden doors/trapdoors, carpets, banners, hay, saplings and weak fixtures with decreasing probability through 1.45 Rc. Breakage of the exposed fragile group falls off smoothly to zero at 2 Rc. Heavy load extends the terrain pass beyond its nominal duration.

Core entity hits occur before excavation, so a wall protects its occupant on the impact tick. Outer hits occur when the scheduler opens the corresponding shell. Each blast records hit entity IDs to prevent repeated hits across shells. Distance uses the center of the entity bounding box. Damage starts at 50 or 160 and follows `peak × (1 − distance / Rw)²`. Five collision-shape sight rays to the bounding box scale damage and impulse from 30% under full cover to 100% in the open. When a surface fuze starts inside a floor, sight rays to samples above the exposed face start just above that face. Damage and arrival still use the original 3D impact position. An overhead target and a horizontal target at equal distance and visibility receive equal damage. The server applies outward motion with a larger upward component in the core, and attributes the explosion damage to the shell and its owner.

Operators with permission level 2 can run `/cbcstratagems debug blast 380mm [pos]` or `500kg [pos]`. Omitted coordinates use the command source. A disabled command reports the server setting. `/cbcstratagems debug impactfx` remains an effects preview.

## Phase 2 contract

All three stages use one authoritative emission tick, center and variation sample. Phase 2 must extract the common wave curves from the client and version the impact payload to carry the emission time and the authoritative range, ground-ring and duration variation (or a seed and identical decoding). Today's client selects its own instance seed. Late packet delivery must advance the local animation to the strike age. Radius scaling must feed both sides of the timing calculation.

1. **Prompt effects at t = 0.** Sample line of sight to entities and exposed surfaces before excavation. Opaque voxels create thermal shadows. Apply one flash hit per exposed target, excavate the massive central crater, and emit the Mach wave on the same tick. FUSION additionally emits a short EMP pulse spanning ticks 0–9. Use per-target bookkeeping for the pulse so repeated samples cannot repeatedly trigger a device. FISSION has no EMP.
2. **Mach wave from t = 1 through sonic transition.** The launch speeds in the existing animation are Mach 2.00 and 2.35. Use the exact common `ImpactPlume.shockRadius(t)` curve for outer stripping and entity arrival. With the animation's `c = 17.15` blocks/tick, `e = Mach − 1`, range `S` and `T = S / (c × (1 + e/3))`, the radius before T is `c × t × (1 + e × (1 − t/T + (t/T)²/3))`. The initial reference ranges are 155 and 220 blocks before shared scaling. At and beyond T the visual continuation is `S + c × (t − T)`. Destructive shells end at S, including the final fractional shell on tick ceil(T). Each eligible entity receives one shock hit at the first integer tick its sampled distance is inside the visual radius. Use the same eye/observer reference for the local player's hit and visual arrival. The authoritative entity clock runs independently of the terrain backlog.
3. **Sustained blast and surface finish.** A separate outward wave follows the Mach front and leads the ground dust measured by `ImpactPlume.front(t)`. All three use emission time even when active intervals overlap. Use `min(S, 1.5 × front(t))` for the sustained radius. Before reaching its rim it advances faster than dust and substantially slower than the Mach front. For fractional reach `u = clamp(r / sustainedRange, 0, 1)`, vertical reach is `1 + (innerHeight − 1) × (1 − u)³`. The rim acts on approximately one exposed surface block. Power fades as `(1 − u)²`; use it to thin stripping and the probability of surface scorch or vitrification. Heightmap-guided scans and the shared block budget bound terrain work. Scorch and vitrification are nuclear surface effects. Phase 1's excavation rules remain the conventional profile.

Fallout and radiation are deferred. A future built-in handler or another mod can subscribe to the one ignition event, filter by nuclear preset, and own its persistence, exposure and cleanup separately. Phase 2 acceptance includes pre-carve thermal shadows, a FUSION-only EMP ending after tick 9, exact integer shock arrival on a dedicated server and two clients, sustained-front ordering and one-layer rim reach, surface-only finish, loaded-chunk safety, and fair completion under concurrent strikes.

## Reproducing verification

Run `./gradlew clean build --no-daemon` with Java 21. The build starts the dedicated NeoForge GameTest server. The tests cover the CBC raycast and marked-shell bridge, command/event routing, stone and soil penetration, a connected buried cavity, an airburst beside a tower and immune panels, upper and lower wave caps, surface-fuze visibility, and equal-distance horizontal and overhead targets. Other fixtures verify boundary notifications, stack caps, loaded-chunk safety, and the shared 250-edit budget across two simultaneous waves.

The `barrageLatency` GameTest times a single 500kg impact and four simultaneous 380mm impacts three ticks later, while the first wave is active. Each of the 40 measured server ticks includes the Post scheduler and must finish within 50 ms. The log line `Strike benchmark (ms)` reports the synchronous trigger times and the whole-tick measurements separately.

Two clean builds on the local arm64 Mac with Java 21 passed all 24 required GameTests. Times are in milliseconds.

| Measurement | Clean build | Fresh JVM repeat |
| --- | ---: | ---: |
| 500kg synchronous core and entity hit | 7.169 | 6.755 |
| Whole 500kg impact tick | 7.240 | 6.823 |
| Four simultaneous 380mm cores and entity hits | 7.021 | 7.532 |
| Whole four-impact tick | 7.967 | 8.414 |
| 40-tick median | 2.361 | 2.426 |
| 40-tick p95 | 5.855 | 6.823 |
| Worst sampled tick | 7.967 | 8.414 |

The benchmark uses a headless server, solid stone and the default radius multiplier. Larger radii, connected clients and callbacks from other mods can change tick times.
