# Strike destruction on NeoForge 1.21.1

| Milestone | Presets | Server behavior |
| --- | --- | --- |
| Phase 1 | HEAVY (380mm), SUPER_HEAVY (500kg) | Both cores excavate on impact. Only 500kg schedules a surface wave. |
| Phase 2 | FISSION, FUSION | Prompt flash, Mach shock, single-pass radial excavation and optional exposed-surface scorch |

Distances are Minecraft blocks, times are server ticks, and damage is in health points. The original four impact plumes retain their Protocol 16 ground-clearance fields. The current network protocol is 24. The implementation and test fixtures are original MIT code.

## Cluster, airburst and railcannon

| Shell | Server defaults | Visible result |
| --- | --- | --- |
| `cluster_bomb` | Each of 22 bomblets has an independent delay of 1–5 ticks and a scattered position within 14 blocks. Its 5.25-block splash deals 48 damage. Terrain searches run from four blocks above ignition to 48 below. | The carrier emits short ribbons. Each bomblet simultaneously emits a white core, broad flash afterimages, straight sparks and pale dust. |
| `airburst_shell` | A surface hit lifts up to eight unobstructed blocks. Rays and entity checks extend down 160 blocks. The default radius is 18 through depth 12, then grows by 0.42 per block to a maximum of 54. Solid cover stops exposed-target damage of 80 HP. | Clustered ribbons mark ignition. Up to 52 sampled endpoints include up to 12 confirmed living hits. Masked contacts flash and emit ricochets after 1–34 ticks of distance-based travel. |
| `railcannon_apfsds` | A block or entity hit applies 1,600 armor-bypassing damage close to the axis. A four-block forward shock deals 80 off-axis damage. The entry scar has a 1.5-block radius. | An 18-tick crimson-white streak connects the saved firing position to contact. A drifting wake, localized flash, blocky spark shower and 20-tick camera jolt mark the impact. |

Each shell has a server configuration group under `destruction` with `radius`, `damage`, `breakBlocks` and `resistanceCap`. Cluster adds `bombletCount` and `bombletRadius`, airburst adds `burstLift`, and railcannon adds `scarRadius` and `shockDamage`. Cluster and airburst use the reloadable block tag `cbc_stratagems:fragile_cover` and a default resistance cap of six. The rail scar admits breakable solids up to resistance eight. Each destructive strike fires Explosion Start before its effects. Detonate listeners receive actual block positions and entity candidates before edits and damage, including each delayed bomblet.

Tactical smoke, fire and bouncing embers enter the shared `ImpactParticle` pool. They use its per-tick density field, depth sort, animation and quality-scaled birth and live limits. `ImpactGeometry` draws textured warm glare and velocity-oriented fragment prisms. Iris draws the pass after world compositing. `ImpactFeedback` mixes the tactical sounds into the shared blast headroom and applies distance-based camera and FOV impulses. Damage tilt, FOV effects and flash accessibility settings scale their respective effects.

Operators can use `/cbcstratagems debug impactfx <cluster|airburst|railcannon> [pos]` to preview the visual sequence or `/cbcstratagems debug blast <cluster|airburst|railcannon> [pos]` to apply gameplay effects. The preview also works when custom destruction is disabled.

## Ownership and lifetime

Each dedicated strike shell binds a preset to its entity type. CBC transfers the fuze and tracer from the mounted cannon load or the stratagem item stack. CBC owns projectile removal. Dedicated shells with zero effective penetration or durability mass stop at the first block face. The standard impact fuze fires immediately there. Other fitted fuzes retain their own callbacks. Among the four original shells, the three larger rounds default to zero penetration and all four retain a durability mass of 2. Positive penetration and mass select native CBC collision behavior. The stratagem launcher supplies an impact fuze if the slot is empty.

On detonation, the shell passes the server level, fuze position, preset, projectile and owner to `StrikeDestructionManager.trigger`. The manager broadcasts the impact with the pre-excavation ground clearance. With destruction disabled, the shell samples the terrain and sends a visual-only impact. Native CBC ammunition follows its own explosion, terrain and sound handling for both launch paths.

The `destruction` package owns terrain, entity hits and scheduling. It consumes the common preset, shared wave math and server configuration. `StrikeDestructionEvent` is a synchronous, non-cancellable NeoForge game-bus notification issued once before the custom core hit. Its accessors expose `level()`, `center()`, `preset()`, `craterRadius()`, `outerRadius()` and nullable `owner()`. The event reports terrain radii, including per-strike variation and the configured radius multiplier. For 380mm both radii equal the core radius. External listeners can schedule independent work against these values.

Tasks belong to their server level. A server-wide queue rotates across dimensions and shares edit and probe allowances. The deadline for scheduled terrain work is timed from `ServerTickEvent.Pre`. Nuclear terrain work has a server-wide ceiling of 64,000 writes and 600,000 probes, further limited by the configured write budget. The deadline is measured from Pre, at 30 ms during nuclear core formation or conventional work, and 26 ms for subsequent nuclear work, less a measured 2–12 ms Post reserve. With less than one fifth of the committed heap free, the nuclear target falls to 12 ms to leave headroom for JVM pauses. Each cursor checks the deadline within its quantum. Wet terrain and pending lighting share the same excavation budget as dry terrain. The Mach clock and EMP keep advancing during a terrain backlog. Level unload, server stop and disabling destruction release the terrain views.

Terrain and cover queries use immediately available full chunks. Missing columns are skipped permanently, missing cells block sight, and edge edits require loaded neighboring cells. World height bounds also apply. The scheduler acquires no chunk tickets.

## Server configuration

| Server setting | Default | Allowed values | Effect |
| --- | --- | --- | --- |
| `destruction.enabled` | true | boolean | Select custom handling for supported shells and enable the destructive debug command |
| `destruction.radiusMultiplier` | 1.0 | 0.25–2.0 | Scale dimensions and wave radii for all four presets |
| `destruction.powerMultiplier` | 1.0 | 0.25–4.0 | Scale conventional ray energy, nuclear cut depth and penetration, and strike damage and impulse |
| `destruction.alterBlockMaterials` | false | boolean | Enable geological scorching and vitrification on surviving nuclear blast surfaces |
| `destruction.shieldResistanceThreshold` | 3,600,000 | 100–1,000,000,000 | Minimum contextual resistance for a hard shield. Negative destroy speed always protects the block. Set to 1,200 for obsidian. |
| `destruction.entityDamageShielding` | false | boolean | Apply cover to conventional damage and impulse, the prompt nuclear flash and both nuclear blast waves |
| `destruction.dropChance` | 0.05 | 0–1 | Base chance of a loot roll before preset scaling |
| `destruction.workerThreads` | 0 | 0–8 | 0 selects half the available cores, clamped to 2–4. 1 plans on the server thread. 2–8 selects the number of background workers. |
| `destruction.maxBlocksPerTick` | 180,000 | 250–250,000 | Server-wide nuclear and scheduled wave edits per tick |

### Entity damage curves

The server reads `destruction.damage` values on each hit. The Mods configuration screen and the server TOML expose the same settings. For the two conventional shells and the nuclear flash, each term uses `max(0, 1 − distance / reach) ^ exponent`. The baseline uses entity reach. Peak damage adds a second term whose reach is `coreRadiusFraction` times the conventional crater radius or nuclear thermal range.

| TOML section under `destruction.damage` | baseDamage | falloffExponent | coreBonus | coreRadiusFraction | coreExponent | Center HP |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| heavy | 60 | 2 | 740 | 0.50 | 1.5 | 800 |
| superHeavy | 240 | 1.25 | 1460 | 0.55 | 1.9 | 1700 |
| fission.flash | 220 | 1 | 4800 | 0.20 | 2.5 | 5020 |
| fusion.flash | 360 | 1 | 11640 | 0.20 | 2.5 | 12000 |

Fission and fusion expose `machDamage` (800/1600 HP) and `sustainedDamage` (1200/2400 HP). Their exponents default to 1. The Mach exponent applies to the remaining fraction of shock range. The sustained exponent applies to local wave strength. The fusion EMP defaults to 4 HP. Damage values accept 0–1,000,000 HP, radius fractions 0.01–1 and exponents 0.1–12. Cover, nuclear surface breakout and the power multiplier apply outside the damage exponents. Knockback retains its original distance curve.

The Java 21 offline release passed 54 unit tests and all 113 required GameTests. The Warden fixtures killed a fresh 500 HP Warden at 1.5 blocks (380mm) and at 6 blocks (500kg). Damage probes measured both nuclear presets at the center across all three fronts and verified runtime config edits. The conventional fluid matrix excavated stone and dirt through 1, 2 and 3 blocks of either lava or water for each preset. The 40-tick barrage peaked at 24.974 ms with a p95 of 7.749 ms. Four simultaneous 380mm impacts took 11.072 ms for the whole tick. The highest tick across seven nuclear scenarios was 28.163 ms.

At a radius multiplier of 1, 380mm excavates an 11.385–13.455 block core in a single stage. The 500kg core spans a radius of 26.91–31.05 blocks, and its tight surface wave reaches 1.25×Rc (33.6–38.8 blocks). Nominal core, terrain cut, timber and fragile sweep radii are 56, 95.16, 146.06 and 180 blocks for FISSION. The corresponding FUSION radii are 76, 118.95, 194.58 and 245. Each strike captures both multipliers at ignition. Changing power preserves the horizontal reach, front clocks and particle parameters. Terrain resistance, cover and build height still limit the actual cut.

**Conventional cores are synchronous.** The server traces and excavates the conventional core during impact. Each core charges its actual edits against the current server tick. A core may exceed the configured edit budget. Queued waves use the remaining allowance, and resume on the next tick when the allowance is exhausted. Doubling the radius roughly quadruples the ray count and can increase the volume of affected terrain eightfold.

### Craters and loot

| Preset | Spherical core radius (Rc) | Terrain reach | Nominal expansion | Loot roll / stack cap |
| --- | --- | --- | --- | --- |
| HEAVY | uniform 11.385–13.455 | Rc | Instant | 1.5 × base (7.5% default), 48 stacks |
| SUPER_HEAVY | uniform 26.91–31.05 | 1.25 Rc | 5 ticks | 0.5 × base (2.5% default), 64 stacks |

At the fuze position, the conventional core traces a rotated Fibonacci sphere with a nominal spacing at Rc of 0.85 blocks for ground contact and one block elsewhere. Three seeded sine waves over directions in 3D vary the starting energy by up to 16%. Base energy is `0.94 × Rc × powerMultiplier`. The per-ray jitter amplitude at ground contact is `min(0.075, 0.9 / Rc)`, versus 0.16 in air or underground. At ground contact two higher-frequency directional waves shorten neighboring grazing rays by up to `min(0.26 Rc, 3.5)` blocks. Their energy reduction is capped at a fraction of `min(0.46, 6 / Rc)`, with the broad directional lobe contributing up to 14% extra variation. This variation fades to zero as the absolute vertical direction component reaches 0.70. Rc caps the distance to each excavated block center.

The voxel cache samples intact states from loaded chunks. Air costs 0.58 energy per block travelled. Pure water (including bubble columns) costs 1.0 per block and lava costs 1.2, including flowing variants. For solids, including waterlogged blocks, use the host’s contextual resistance at the voxel, `m = max(0, block resistance) + 0.3`. Cleared cells expose the surviving fluid at the rim to scheduled flow ticks. The additional cost is `0.39 + 0.28m` in bulk or `0.17 + 0.21m` with an air-exposed face. A ray needs at least a quarter block of energy at the local cost to fracture a voxel, including at a grazed corner. Negative destroy speed, the configured resistance threshold and missing terrain stop the ray. A targeted ray can clear a surviving block when all six faces are open after the planned excavation. At airbursts it can also repair a missed thin shell with opposing originally open faces beside a sampled air cell. Each repair tests the original path resistance and changes only its target. Upward rays stop above the highest original surface in their quadrant, including a one-block neighbor halo. The airburst shell search intersects each loaded column with the core sphere and the original surface height. The isolated-block pass visits the face neighbors of carved runs. Before clearing, ground strikes retain contiguous dirt beneath a surviving dirt roof to support the surface tooth.

The flat-bed GameTest replays seed 721 on each material at unit power. Depth counts empty blocks at the center and area counts excavated blocks in the surface layer. The fixture checks the stone rim against its opposite side and requires the two sides of the dirt pit to differ by at least two blocks in depth at one pair of equal-distance positions. A scan of both horizontal axes counts extra air runs from re-entrant soil edges. At Rc 12 and 29 the seed-721 fixtures produced 17 and 36 such runs. Seeds 1531 and 9843 produced 20/30 and 20/35 runs at the same two radii. The fixture also checks for detached soil tips and one-block-wide spikes taller than two blocks.

| Rc | Dirt depth / area | Oak planks | Stone | Obsidian |
| --- | --- | --- | --- | --- |
| 12 | 9 / 347 | 6 / 165 | 4 / 87 | 0 / 0 |
| 29 | 23 / 2,142 | 14 / 928 | 10 / 470 | 0 / 0 |

A bit set records excavated solids. The server clears them bottom-up with `UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE`, checking that callbacks have preserved the original state before each write. One pass over the exposed faces notifies surviving neighbors and schedules touching fluids. A second bit set records finite-resistance solid voxels where a ray stopped short of fracture. After clearance, each surviving endpoint beside a cleared face gets at most one CBC transformation attempt, subject to the original-state, immunity and chunk-permission checks. With CBC’s `projectilesChangeSurroundings` enabled, the server writes the datapack result through `BlastBlocks.replace` and schedules a gravity tick for falling blocks. Those writes count toward the impact edit budget. Nuclear heat keeps its own material rules. Detonation sends long-distance vanilla explosion emitters and puffs at ground zero and at spaced sites around the ground rim.

On a selected loot roll, `Block.getDrops` receives the original state and live block entity. Items spawn after a successful clear. One per-blast stack allowance covers the core, ring, inventory ejections and synchronous support-loss callbacks. Ordinary loot honors the world's block-drops rule. No fire is placed.

### Forest canopy and cover

The sustained wave tests exposed foliage throughout its structural reach. The first conventional shell also checks the core for foliage left between excavation rays. In the outer conventional band, leaves and vines share a seeded 4×4 horizontal patch sample. Their probability falls with horizontal distance. The nuclear Mach sweep clears exposed fragile blocks across its spherical reach and follows a contacted crown to its top.

The Mach wave and the outer conventional band share a fragile classifier that excludes natural ground, including modded soft soils. Alongside the existing glass, foliage and decor groups, they sweep dry, non-occluding blocks whose static hardness and explosion resistance are each at least zero and strictly below 0.5. Vanilla cactus and carpets qualify despite their occlusion flag in 1.21.1. Air, block entities, saplings, logs, planks, beds and points of interest are excluded from the property rule. The per-state classification cache resets on tag reload.

Removing foliage or cutting a trunk seeds an upward cursor in the same column. It follows the original contiguous trunk and crown above the spherical cap, including segments already cleared by another front. Each step tests the original transmission path to that height. Original air gaps, replacement blocks, unloaded chunks and hard shadows stop the cursor. Each probe and removal consumes the caller’s terrain budget. 500kg core contacts wait for the first scheduled shell. The 380mm crater runs without an ignition-terrain snapshot or canopy sweep.

Both wave types read copy-on-first-write ignition terrain. A leaf may change its vanilla support distance while a wave is in flight. Matching requires the same leaf block and the same values for every other property, including persistence and waterlogging. Outside the force-clear core a replacement species or newly placed block survives the delayed edit.

### Conventional wave and entity hits

The five 500kg shell boundaries are `Rc × (1 + 0.05 × step)` for steps 1 through 5. A voxel belongs to exactly one shell when its center's 3D distance satisfies `inner < distance ≤ outer`. Each column uses the spherical cross-section to bound its eligible heights, including the caps above and below the impact. The cursor uses the world-surface and motion-blocking-without-leaves heightmaps to locate exposed blocks, skips empty chunk sections, and stops two blocks below natural ground. A roof or elevated window can share a column with a lower target. The scan checks the ignition snapshot before treating surviving natural material as ground, so a roof converted to stone by the core still exposes the lower target. Natural rock and soil survive the wave.

Glass and panes (including stained variants), ice, lanterns, torches (including redstone), leaves, vines, flowers, grasses, ferns, crops and snow layers are wave targets. Inner shells also break fences, gates, wooden doors/trapdoors, banners, hay, saplings and weak fixtures with decreasing probability from 90% at Rc to zero at 1.1625 Rc. Exposed fragile blocks have full contact probability through 1.1625 Rc and a smooth falloff to zero at 1.25 Rc. Foliage uses horizontal distance for its probability and a 3D shell for initial contact. Heavy load extends the terrain pass beyond its nominal duration.

Both presets apply entity damage before excavation out to their initial hit radius. For 380mm this is the full entity range of 2 Rc (22.77–26.91 blocks at default scale). For 500kg it is Rc. By default a covered entity and an open entity at the same distance receive the same damage and impulse. 500kg outer hits occur when the scheduler opens the corresponding shell. Each blast records hit entity IDs to prevent repeated hits across shells. Distance uses the center of the entity bounding box. Damage combines a distance-dependent baseline and a short-range spike as specified above. The entity reach is 2 Rc for 380mm and 1.25 Rc for 500kg. The same multiplier scales the applied impulse. With entity shielding enabled, five collision-shape sight rays to the bounding box scale damage and impulse from 30% under full cover to 100% in the open. When a surface fuze starts inside a floor, sight rays to samples above the exposed face start just above that face. Damage and arrival still use the original 3D impact position. An overhead target and a horizontal target at equal distance and visibility receive equal damage. The server applies outward motion with a larger upward component in the core, and attributes the explosion damage to the shell and its owner.

For the conventional presets, operators with permission level 2 can run `/cbcstratagems debug blast 380mm [pos]` or `500kg [pos]`. For all four presets, a player omitting coordinates uses the same look ray as `debug impactfx`, extending 1.8 times the preset ring radius. A miss checks 32 blocks downward from the endpoint for ground or fluid. A second miss uses the look endpoint. A non-player blast uses the command source position. A disabled command reports the server setting. `/cbcstratagems debug impactfx` remains an effects preview.

## Phase 2 nuclear destruction

Protocol 15 carries the original emission tick, variation seed, scale and a server-issued blast ID. ID zero and emission −1 select a local preview. The width, height, lifetime and ring variation draws remain shared by both sides. The server unicasts the blast ID and crossing age to each player before applying impulse. In-range sound and camera feedback use that stamp. Late starts can reconstruct past crossings and returning players receive their recorded stamp. Preview and distant sonic travel use the shared radius function.

| Nominal value at unit scale | FISSION | FUSION |
| --- | ---: | ---: |
| Core radius Rc | 56 | 76 |
| Rock cut limit Rb | 95.16 | 118.95 |
| Soft-soil cut limit | 111.45 | 143.15 |
| Soil depth at Rb (unit power) | 2.2 | 2.6 |
| Sustained entity range Rs | 146.4 | 183 |
| Timber limit | 146.06 | 194.58 |
| Center depth D0 | 34 | 46 |
| Shoulder coefficient D1 | 13 | 16.5 |
| Thermal radius | 115 | 160 |
| EMP radius | — | 76 |
| Launch Mach / sonic transition | 2.00 / 145 | 2.35 / 200 |
| Fragile block sweep radius | 180 | 245 |

### Geometry and time

Let `S(u) = u³(10 − 15u + 6u²)` with u clamped to [0,1], and `f = 1 − S`. The flat-ground rock depth is

```text
u = r/Rs
w = f((r − Rc)/(Rb − Rc))
(D0 − D1) f(r/Rc) + D1 [0.70 f(u) + 0.30] w
```

Soft soil gains a shallow cut as the rock shoulder fades. At Rb the soil cut reaches 2.2 blocks for fission or 2.6 for fusion, scaled by power and capped at three blocks before ground-contact attenuation. It then tapers to zero across 32% of the distance from Rb to the timber limit. Within that band, the soil profile blends the eight-block timber noise (45%), an independent 2.8-block pocket noise (35%), and seeded column jitter (20%). The blend shifts the local radius and varies the cut depth. Deep pockets and surviving tufts near the shoulder give way to scattered shallow pits at the outer edge. The planner rounds column depth once and clips soil runs at the first hard substrate. Both the frozen and live materials must qualify for soil stripping.

The profile radius includes seeded third and fifth azimuthal harmonics with at most 5.3% deformation. Their amplitude tapers to zero at Rb. The hard-clear footprint and ground-burst tile ordering use horizontal Euclidean distance. Only the effective vertical gap from ignition down to the ground reduces contact for both bowl depth and slope retreat. The original solid bed supplies H0 underwater, with each contiguous block of water counting as half a block of vertical separation up to the fuze elevation. Each tile excavates its final rounded height once. The same shoulder weight tapers crest lowering and relief retreat. At Rb the cut, its slope and its curvature reach zero. At unit scale, contact falls to zero across dry gaps of 46 and 62 blocks respectively.

The mesa reference is the minimum of original neighboring ground elevation plus 0.85 times horizontal distance on a 16-block disc. For each source row, the planner retains only heights lower than all nearer horizontal samples. All 16 destination rows reuse those candidates, squared offsets and precomputed Euclidean distances. This preserves both the minimizer and its radial taper. A taper across the outer seven blocks of the neighborhood and local blast strength control the retreat. Power multiplies D0, D1 and the slope term once each. At unit power the slope term can remove up to 1.3 times the weighted relief, with relief capped at 0.85 Rc. For surface ignition, the core first lowers any terrain above the ignition plane to that plane before cutting the bowl. This uses the upper surface of the ground block (H0 + 1). Outside the core, this lowering tapers to zero at the rim. Only the relief left after lowering contributes to additional slope retreat, so a tall isolated pillar on level ground shares its neighbors’ bowl floor. The column scan includes the original crest even above the structural height window. In the core it also follows any cap directly attached to that crest. An air gap ends the extension. Structural intervals above natural ground include roofs, walls and detached decks. In the core, each live occupant in the planned runs clears to air unless its destroy speed is negative or its host block meets the configured shield threshold. Shields retain only their own cells. The planner includes water, lava, bubble columns and waterlogged hosts. Ordinary block types have their threshold classification cached. A custom contextual resistance override is checked at its live position. Pure fluids bypass resistance. A neighboring open-sky column reaching the ignition cell’s side identifies an exposed cliff face even when natural rock lies directly overhead.

At ignition the server measures the contiguous natural rock or soil cap up to its first gap, structure or immune block. An exposed cliff face has zero cover. For cover thickness H and containment depth C = 0.85 D0, the surface breakout weight is B = 1 − S(H/C), using the same clamped quintic as the bowl. At default fission scale, four blocks of cover give B = 0.979 and 28.9 blocks give B = 0. The rock, soil and structural bands contract toward the core radius. Floor and roof heights interpolate between the surface excavation and a dome centered on the fuze. Its upper height is 0.45 D0 at the axis and tapers to zero at the core edge. The planner clips the blended ceiling to the occupied column, so a shallow cap can clear through its original top.

Surface transmission and sight rays start at the cap surface while B is positive. The original terrain still supplies all obstacles along the outgoing path. Mach, flash and sustained surface pressure reach, thermal dose, structural resistance and transmission allowance scale with B. At full containment the underground excavation still runs. The event’s outer radius covers the greater of the excavation and Mach radii.

For outer columns the planner clips runs before scanning voxels. The vertical reference moves from ignition Y towards H0 + 1 by 1 − w. The fragile scan adds (1 − S((r − Rc)/(Rs − Rc))) × sqrt(Rs² − r²) / 0.75. The strong sphere bounds rock excavation on slopes, connected crests and their attached core caps. The soil sphere bounds shallow stripping on raised and sunken terrain. Above the bed it scans structures out to the timber sphere. The cap always includes the ground surface, with depth and slope retreat given by the continuous bowl. The new taper has zero first and second derivatives at the join with the core. An actual foliage contact can continue up a contiguous crown. The inner structural ceiling of 56 times sustained power blends to 6 at Rb. Across the first 60% of the distance from Rb to the fragile limit, the ceiling smoothly passes planks (3) and logs (2), then falls to zero. All thresholds scale with the configured power multiplier. A continuous eight-block noise field and height above the original bed shift the log threshold within this band. Trees at the same radius can retain stumps of different heights. The outer 40% retains trunks. Outer transmission allowance is scaled D0 × (0.40 + 1.35 × local sustained power).

### Ignition terrain, shading and light

A server-side LevelChunk write hook saves a section palette and its chunk’s pre-edit column heights on first modification. The nuclear batch writer preserves the same snapshot before editing a live section. Thermal scans and shape rays can resume after another strike, a player or a world tick has altered the terrain. Commit checks the live block. Overlapping strikes recognize each other’s surface finishes so a coating cannot prevent excavation.

The server classifies each distinct ignition state against the captured shield threshold. Section and corridor tables bound path cost by the maximum static absorption in their volume. Uniform sections advance in 16-block steps. A heterogeneous path first tries the conservative bound and falls back to exact voxel lengths if it exhausts the budget. A block with custom contextual resistance or destroy speed, a possible hard barrier, and missing chunks require exact checks along the ray. A hard shield blocks rays intersecting its collision shape. For other materials, excess resistance above 6 adds a finite cost of `0.12 × excess / (1 + excess/180)` per block traversed. Open water costs 0.06 per block in both uniform and mixed sections. Ordinary rock costs 0.12. Along outer rays a waterlogged host contributes its material cost and collision shielding plus 0.06 for fluid. Outside the core its resident fluid survives host removal.

Within each terrain quantum, the crater, Mach front and connected crowns group eligible vertical runs by chunk section and replacement. Each section acquires its palette once and each touched column repairs its heightmaps and sky sources. Every changed position enters vanilla chunk tracking and invalidates its path-type cache. Mob paths are reconsidered together per section. Modded states and points of interest retain the level state-change callback. Block entities, custom removal callbacks, custom block-state classes, snapshot capture and debug worlds use regular level writes. When the due interior core batch covers every remaining occupied cell, a guarded palette reset preserves the live section and its biome container.

Column masks identify the exposed faces of the cleared volume, including across section seams. Falling blocks, fluids, attachments, redstone and modded survivors receive boundary notifications. Pure vanilla inert rock and solid log or plank faces can skip the notification. In the core the replacement is air even under a full ocean. Core-edge runs record adjoining fluid cells outside the radius. Once the core is complete, the server rechecks the open faces and wakes the shoreline while the outer front advances. Finishing notifications share the same allowance of up to 384 newly scheduled fluid cells per tick, reduced to 48 after 12 ms of pre-scheduler work. Dry faces continue when the fluid allowance is exhausted. Outside the core, inert rock below a fed vanilla water column can take its downward flowing state. Exposed outlets feed the bowl and pre-existing caves through vanilla fluid ticks. Natural backflow depends on the shape of the floor and Minecraft’s horizontal flow distance.

With entity shielding enabled, the prompt entity flash samples five collision rays at ignition. Surface heating reads the ignition view. The local heat term requires a face actually uncovered by that strike. With `destruction.alterBlockMaterials = false`, exposed surfaces retain their original blocks. Neighbor notifications, fluid wakeups, isolated fragment removal, vegetation loss and entity heating still run. Exposed flammable tops can catch ordinary fire at a flash dose of 0.18 or greater when fire ticks are enabled. With the option enabled, the finish pass combines both doses on exposed blocks, including vertical faces. A world-coordinate 3D mineral field shifts thresholds continuously. Ordinary and stained terracotta retain layer color at low dose and progress through brown, gray and dark rock. Red and pale sand retain separate warm transitions and vitrify in contiguous patches. The hottest pockets can expose magma. Nuclear edits suppress drops, and the flash retains the existing client whiteout.

FUSION divides the EMP volume into ten interleaved groups of chunk columns, one per tick from 0 through 9. Section palettes skip volumes without electronic blocks. Collision shapes screen the remaining devices and nearby entities. Position and entity-ID sets deduplicate successful hits. Redstone wire, repeaters, comparators, redstone torches, lamps, levers, observers, daylight detectors, both sculk sensors, target blocks and tripwire hooks qualify. The EMP expires on the emission clock.

### Expanding fronts and scheduling

`StrikeWaveMath` owns the Mach integral, sonic continuation, dust easing, sustained radius, vertical reach and power. For Mach excess `e`, range `S` and sound speed `c = 17.15`, the sonic transition is `T = S / (c × (1 + e/3))`. Before T the radius is `c × t × (1 + e × (1 − t/T + (t/T)²/3))`. After T the visual and acoustic front continues at sound speed. Entity hits stop at S. The spherical Mach sweep continues to a nominal 180 or 245 blocks. One CraterRings cursor surveys the original column tops of each 4×4 tile in four-quadrant order. The nearest column contact admits the tile to the live front. Lower columns and individual fragile cells farther from ignition wait for their own spherical arrival. Each terrain column is scanned once. Cached ignition palettes skip sections with neither fragile blocks nor natural terrain. Due Mach work alternates with crater work ahead of the thermal terrain pass. At or above the fragile range over the ignition column, the Mach terrain pass has no tiles. Contact probability falls smoothly across the outer 20% using a shared seeded sample per 4×4 patch. A successful foliage contact retains its connected upward crown sweep and per-cell shadow checks. Per-strike entity IDs enforce a single hit in the 3D interval `(previous, current]`, including the final fractional shell. Players use eye position on both sides. With entity shielding enabled, full collision cover leaves 30% of open shock damage and impulse. Shock and EMP use damage-type tags to let each stage register during the preceding hit's cooldown.

The block front follows `min(max(Rs, timber limit), 1.8 × dustFront(t))`, with `waveTicks = 0.23 × duration`. The nuclear skirt uses a weighted sum of quadratic ease-outs, 40% over 14 ticks and 60% over waveTicks. The shared emission clock sets the earliest eligible work. A merge of sorted lattice rows emits 4×4 tile centers in ascending squared Euclidean distance. Each offset rotates through four quadrants before the next offset enters the queue. For surface and buried bursts the server processes these tiles in FIFO order. For airbursts it groups the columns within each tile by arrival tick. Each column uses the horizontal distance to its center and the vertical drop to its original top block center, clamped to zero above ignition. Columns outside the sustained sphere are skipped before requesting a plan. The queue processes earlier arrivals first, so a high tower can precede low ground in the same tile. The active group retains its column and run cursors across budget boundaries.

The server captures original heights, copies section palettes in slices and resolves up to 256 potentially position-dependent collision cells per slice. Tiles can prepare three ticks ahead of arrival. Workers derive the bed, water column, slope envelope, continuous edit intervals, foliage candidates and conservative transmission decisions from those frozen inputs. A completion queue delivers plans to the server. Their completion order cannot reorder the tile buckets. Before committing a run the server checks loaded neighbors, the live state, immunity and any unresolved contextual rays. All world mutations, block callbacks, light updates, entity hits and packet sends run on that thread. Stopping the server shuts down the shared daemon pool.

The sustained wave retains 48% of peak power at the former rim and fades smoothly to zero at the extended edge. Exposed contact damage peaks at 1200 or 2400 health points. The local vertical reach goes from 34 or 48 blocks to one block at the rim. Both impulses and all damage stages use the configured power multiplier. Each entity receives at most one sustained hit. With entity shielding disabled, the pressure front also visits tiles where hard cover prevented all terrain edits. Each tick with excavation contacts emits a uniform ring at their mean tile radius. Its 8–20 vanilla bursts use the original surface at each angular sample and alternate emitters and puffs according to power. Airbursts emit only at samples inside the sustained range that the current spherical front has reached.

### Committed surfaces and client particles

`blast_surface` carries blast ID, chunk coordinates, a strictly increasing revision, commit tick and up to 32 contacts. Each contact carries packed local X/Z, absolute collision-surface Y, face, liquid flag and progress. Tracking clients receive full sparse replacements. The chunk-sent event replays the current revision. A player entering the visible area receives the original emission and a paced replay of tracked chunks.

Protocol 16 records the shortest ignition clearance to supporting terrain in loaded columns for all four destruction presets. The scan starts beneath the burst and expands in chunk rings to include nearby slopes. The client retains this clearance through excavation and late replay. Previews sample it once at plume creation. Live clients start collision scans at the synchronized MOTION_BLOCKING heightmap, skip leaves and use the local solid or fluid surface in loaded chunks. An overhang can have a separate contact layer beneath it. A matching server anchor refines the root position. The server drains up to 24 dirty chunks per blast tick and replays up to eight tracked chunks per observer per tick.

For a submerged detonation the skirt starts spreading at the waterline as the wave expands. The visible stem grows from that surface once the cloud neck breaches it.

Each ground coupling follows `1 − smoothstep(0, reach, clearance)`. Nuclear fireball reach is 1.25 times the varied vertical radius, dust reach is 1.22 times the ground ring, and Mach reach follows the visible shock range. Conventional fireball and dust reaches are 1.4 times the varied radius and 1.8 times the ground ring. The 500kg visual preset uses radius 20, ring 68, height 58 and cap radius 18 before variation. The dust budget ramps over the first 8% of dust reach beyond touchdown. The skirt follows the ground projection of the radial front and continues emitting on its footprint through 95% of the plume duration. BASE samples the inner wake. While the crater opens, each new column sample interpolates from its current floor to the cloud neck. Existing BASE follows the full support displacement. Column support tapers smoothly from full at the floor to zero at half height. Under the global particle cap, rotating grants sample eight lower and eight upper height bands, the base and the skirt. Uphill steps lift a rolling skirt puff onto the new surface. At a downward discontinuity it falls at 1.25 blocks on the first tick and accelerates by 0.75 per tick up to 5.75, retaining 35% of radial advance. New births replay the same capped trajectory from the lip. Individual sprite bounds include the billboard diagonal and the plume bounds include the sampled crater floor.

FUSION uses an ivory emissive cloud for underlit crown, column and debris smoke. Its fire flipbook fades from pale apricot to warm ivory. Grounded 500kg and 380mm strikes share the same 0–3 initial debris arcs, flight and wake. Grounded FISSION and FUSION strikes allocate 20–26 and 25–32 trails respectively. Trail counts scale with fireball coupling and round to whole trajectories, reaching zero at or below 5% coupling. The nuclear underside and tail gain emission as the fireball lifts away. The cooler, narrowing dust stem can still reach the underside after the sustained wave intersects terrain. Falling embers and debris sample the live surface beneath their paths. The 500kg fireball, underlit cloud, glare, initial skirt displacement and camera impulse carry its heavier impact.

Operators can run `/cbcstratagems debug blast <380mm|500kg|fission|fusion|cluster|airburst|railcannon> [pos]`. Fallout integrations can subscribe to the ignition event and own their persistence, exposure and cleanup.

## Verification

The power regressions compare 0.25×, 1× and 4× on world blocks and living entities. They measure center depth, outer structural resistance reach, force clearing behind end stone and an ender chest, prompt heat, Mach and sustained contact. The forest fixtures cover 500kg, FISSION and FUSION, an isolated high crown, dense two-level foliage, changed leaf distance, a replacement species and both hard shields. A separate fringe fixture drives each outer wave with three edits and nineteen probes per call. The forest latency fixture measures a 40×31 stand with two persistent crown layers from ignition through the lighting and chunk-work drain.

### Release benchmarks

#### Sea-level badlands pillars

The clean Java 21.0.10 build passed 17 JUnit cases and all 91 required GameTests. Both nuclear presets cut through 55–70-block terracotta pillars at 4, 25 and Rc − 6 blocks from ignition. The tests check every cell above the surviving floor across each pillar footprint and compare that floor with an adjacent flat-ground control to within one block. They also check near and far outer crests, an attached masonry cap above the normal scan window, and a detached platform beyond reach. At 70 blocks above dry terrain both presets preserve the test pad. The four-quadrant cursor test now also checks an annulus outside the hard-clear core.

The mesa timing fixture includes a 70-block spire on the striped plateau. The table gives elapsed game ticks and the longest complete server tick in each 20 TPS benchmark window.

| Fixture | Core complete (ticks) | Outer complete (ticks) | Worst whole tick (ms) |
| --- | ---: | ---: | ---: |
| Stone, FISSION | 5 | 25 | 28.053 |
| Badlands spire, FUSION | 11 | 35 | 28.169 |
| Two-level forest, FISSION | 5 | 26 | 28.036 |
| Ocean, FISSION | 7 | 26 | 28.016 |
| Varied mountain, FUSION | 12 | 31 | 28.011 |
| Overlapping FUSION and FISSION | 17 | 35 | 28.036 |
| Stone at twice the radius, FISSION | 25 | 56 | 28.033 |
| 500kg and four 380mm | — | — | 32.723 |

Measured cadence ranged from 19.985 to 19.999 TPS. Ocean backflow reached the bowl from all four sides and the adjacent cave. Its fluid queue peaked at 7,954 and drained to zero.

#### Single-pass release on 29 November 2026

The offline Java 21.0.10 build passed 16 JUnit cases and 88 required GameTests on Minecraft 1.21.1 and NeoForge 21.1.225. The eight fixtures use the dedicated GameTest server on arm64 macOS, eight available processors, four automatic planners and a 2–4 GiB heap. During each measured window a server task drives the normal inter-tick executor and waits for successive 50 ms deadlines. The last column reports the wall-clock rate actually observed. The historical release used GameTestServer’s default fast-forward between ticks.

Core completion is the first age at which every tile that could intersect the Euclidean core has finished. Outer completion includes the last sustained tile and its crown sweep. Task completion also includes the Mach, thermal and surface notification lanes. The two task ages in each row come from the preceding workspace release and this run. Nuclear sample counts include downstream lighting, chunk tasks, pending fluids and five consecutive idle observations. The conventional fixture uses a fixed 40-tick window. Milliseconds are nearest-rank percentiles and maxima for the full Pre-to-final-Post interval.

| Fixture | Core age | Outer age | Task age, previous → current | Whole ticks sampled | p95 ms | Worst ms | Observed TPS |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Stone, FISSION | 8 | 26 | 65 → 27 | 32 | 24.022 | 24.113 | 19.991 |
| Striped mesa, FUSION | 10 | 34 | 122 → 35 | 40 | 24.006 | 24.008 | 19.993 |
| Two-level forest, FISSION | 11 | 27 | 63 → 27 | 32 | 24.005 | 24.005 | 19.991 |
| 18-block ocean, FISSION | 9 | 27 | 358 → 39 | 443 | 24.003 | 24.010 | 19.999 |
| Overlapping FUSION and FISSION | 10 | 36 | 105 → 37 | 42 | 24.012 | 24.028 | 19.992 |
| Stone, FISSION at 2× radius | 38 | 73 | 391 → 77 | 88 | 24.009 | 24.043 | 19.994 |
| Varied mountain, FUSION | 11 | 31 | 84 → 33 | 46 | 24.013 | 24.023 | 19.994 |
| 500kg and four 380mm | — | — | 10 → 10 | 40 | 5.598 | 31.721 | 19.985 |

The ocean fixture observed air at the original waterline, halfway down the water column and twelve blocks below the original bed before refill. Vanilla water returned below the original bed on all four sides and reached a dry opening beside the surviving water column. Its queue peaked at 7379 and drained to zero. Complete ocean drain took 443 sampled ticks, compared with 367 in the previous release, where the core retained water. At twice the nominal radius the core and outer front took 38 and 73 ticks respectively.

The partial-front regression interrupts excavation every 37 edits. Every prefix of the tested inner disc has a sector-count difference of at most one tile, and no tile emits a second excavation contact. Additional fixtures check the surviving upper deck above a narrowed window, exposed surface glass, distinct floor cuts, crown continuity, waterlogged barrier immunity and zero-wake-budget excavation. One and four planners produce identical block IDs over 203,391 cells. A client regression drops the entire supporting floor by 34 or 46 blocks in one update and follows both established skirt and column roots to the new floor.

Two separate loopback Minecraft clients loaded the classes and resources extracted from the release JAR. At roughly 95 and 129 blocks the server registered FISSION crossings at 4 and 6 ticks, and FUSION at 3 and 5 ticks. Each client recorded its own exact server stamp. A separate FUSION start sent nine ticks late reconstructed crossing ages 4 and 6. On restored ground the visible root at plume age 10 was Y=67 for FISSION and Y=55 for FUSION on both clients, matching the server surface. Packet delivery and display frame timing remain subject to network and rendering latency.

#### Previous four-stage excavation

The workspace release and an independent clean output directory passed all 15 JUnit cases and 85 required GameTests on Java 21.0.10, Minecraft 1.21.1 and NeoForge 21.1.225. The dedicated server used the default worker setting (four workers on eight available processors), a 2–4 GiB heap and a configured 20 TPS. The timer spans the highest-priority Pre observer to the final Post observer. Nuclear scenarios continue through the light, fluid and chunk-work drain. The conventional scenario includes a synchronous 500kg impact followed by four 380mm impacts on one tick.

| Fixture | Release ticks | Release p95 (ms) | Release worst (ms) | Clean worst (ms) |
| --- | ---: | ---: | ---: | ---: |
| Stone, FISSION | 229 | 8.873 | 22.358 | 22.253 |
| Striped mesa, FUSION | 127 | 8.899 | 19.175 | 18.612 |
| Two-level forest, FISSION | 68 | 13.865 | 19.919 | 21.367 |
| 18-block ocean, FISSION | 367 | 6.449 | 15.124 | 14.380 |
| Overlapping FUSION and FISSION | 110 | 8.349 | 19.238 | 19.440 |
| Stone, FISSION at 2× radius | 396 | 13.709 | 25.436 | 20.204 |
| Varied mountain, FUSION | 89 | 13.726 | 18.421 | 18.810 |
| 500kg and four 380mm | 40 | 6.941 | 31.706 | 33.557 |

The mountain contains granite, andesite, deepslate, copper ore, terracotta, Create limestone, diorite and tuff, with ridges, troughs and a steep plateau. During tuning, ocean peaks reached 39.437 and 47.471 ms. A later run with the old fluid-queue observer reached 51.702 ms, including 51.670 ms before the Post scheduler. The final scheduler charges exposed fluid faces to the opening allowance and limits enclosed water-column writes while their light checks drain. The release and clean basins refilled their dry caves and drained from peaks of 739 and 774 pending fluid ticks to zero. The clean measurement used the same production code and the earlier observer which reacquired full chunks for queue counts. The release observer uses the already held chunks.

The cliff and canyon envelope regression compares each of the 256 central columns against an exhaustive Euclidean disc search, including a missing neighbor chunk. In a separate single-threaded Java 21 comparison on this 48×48 input, the previous 4×4-minimum search with populated height and minimum caches took 236 µs per output chunk. Reusing the horizontal candidates took 19 µs, a 12.4× improvement in the slope calculation. Measurements are the median of nine 100-chunk batches after 400 warm-up calls per implementation.

The flat-ground GameTest advances one edit at a time and reads the first column’s actual floor when excavation starts in the next column. The threading fixture compares 203,391 block states after carving and surface notification with one and four configured threads. Two headless client instances check both nuclear presets at the same eye position, including a start packet delivered after the crossing tick. The benchmark counts queued fluids directly on full chunks held by fixture tickets. Each nuclear fixture records wall time before and during the Post event for its longest tick. Its timestamp can be matched against the dedicated test server’s rotating `gc.log`. The beacon regressions place their open-air caller above the actual world surface and construct the underground rejection case under a roof.

#### Previous 70/94-core measurements

The workspace release and an independent clean build each passed 12 JUnit cases and all 81 required GameTests on an arm64 Mac with Java 21.0.10, Minecraft 1.21.1 and NeoForge 21.1.225. The dedicated test server ran at a configured 20 TPS with eight available processors and a 2–4 GiB heap. The hard ceiling applies to each measured whole tick from the Pre event through the final Post observer, including ignition and downstream updates.

| Fixture | Whole ticks | p95 ms | Release worst ms | Clean worst ms | Ground cut at 50% / 90% of nominal dust ring (ticks) |
| --- | ---: | ---: | ---: | ---: | ---: |
| Stone, FISSION | 80 | 13.565 | 18.747 | 17.918 | 8 / 16 |
| Mesa, FUSION | 167 | 10.209 | 15.971 | 20.646 | 12 / 32 |
| Two-level forest, FISSION | 87 | 9.228 | 19.000 | 19.770 | 7 / 19 |
| 18-block ocean, FISSION | 179 | 17.947 | 20.620 | 20.540 | 7 / 17 |
| Overlapping FUSION and FISSION | 204 | 9.150 | 19.800 | 19.914 | 13 / 35 |
| 500kg and four 380mm | 40 | 6.121 | 31.706 | 29.827 | — |
| Stone, FISSION at 2× radius | 490 | 13.786 | 28.006 | 23.918 | 35 / 99 |

Tick counts, percentiles and ground-probe arrivals in the table come from the workspace release. The ground probes observe actual changes at the original bed on an unobstructed radius. At unit FISSION scale they are 60 and 108 blocks from ignition. The footprint includes the maximum varied Mach radius and loaded neighbors. The test disc retains at least eight blocks of substrate below the maximum flat-ground cut. The ocean fixture completed terrain work at tick 140. The vanilla fluid queue peaked at 1,500 ticks, refilled the original cave and drained to zero. Nuclear fixtures verify zero item drops. Conventional timings include synchronous cores and all four simultaneous 380mm hits.

### Power and forest release measurements

The following measurements describe the previous 46/62-block core profiles.

Both the clean build and the release build passed all 78 required GameTests on the local arm64 server with Java 21, Minecraft 1.21.1 and NeoForge 21.1.225. Each fixture asserts a configured tick rate of 20 TPS and a worst whole tick below 35 ms. Both deep-water runs drained the pending fluid queue to zero.

| Fixture | Clean max (ms) | Release ticks | Release p95 (ms) | Release max (ms) |
| --- | ---: | ---: | ---: | ---: |
| 500kg and four 380mm | 28.409 | 40 | 5.773 | 15.833 |
| FISSION on stone | 19.617 | 155 | 10.298 | 19.535 |
| FUSION on the mesa | 17.554 | 82 | 14.379 | 17.467 |
| FISSION in 18-block water | 24.708 | 778 | 12.813 | 25.639 |
| Overlapping FUSION and FISSION | 17.577 | 82 | 12.722 | 17.094 |
| FISSION on stone at 2× radius | 15.854 | 205 | 10.492 | 12.218 |
| FISSION in a two-level forest | 11.350 | 59 | 13.506 | 16.124 |

### Reproducing the run

Run `./gradlew --offline clean test runGameTestServer build` with Java 21. The build starts the dedicated NeoForge GameTest server. The weathering tests exercise native stone-brick outcomes for both conventional presets. A test-only polished basalt → gravel → clay chain verifies the CBC switch, a chunk claim simulated through Detonate, one transformation per coordinate, gravity, and preservation of the original wall material under fission and fusion. The tests also cover dedicated shell fuze routing and native CBC HE explosions, command/event routing, stone and soil penetration, a connected buried cavity, an airburst beside a tower and immune panels, upper and lower wave caps, surface-fuze visibility, and equal-distance horizontal and overhead targets. Other fixtures verify boundary notifications, stack caps, loaded-chunk safety, and the shared 250-edit budget across two simultaneous waves.

The `barrageLatency` GameTest times a single 500kg impact and four simultaneous 380mm impacts three ticks later, while the first wave is active. Each of the 40 measured server ticks includes the Post scheduler and must finish in less than 35 ms. The log line `Strike benchmark (ms)` reports the synchronous trigger times and the whole-tick measurements separately.

The unfiltered dedicated server measured a 22.355 ms whole tick for 500kg (22.034 ms synchronous trigger) and 10.640 ms for four 380mm strikes (8.081 ms synchronous triggers). Across 40 ticks the p95 was 9.466 ms, the maximum was 22.355 ms and the wave completed at age 5. A separate 31-test server run measured 8.469 ms for the bomb tick, 7.336 ms for the barrage tick and 3.747 ms at p95, with work also complete at age 5. The radius change scales nominal core volume by `0.9³ = 0.729`; the number of actual edits also depends on terrain, direction and material.

Before the 10% radius reduction, the unfiltered 107-test run measured 49.014 ms for the 500kg impact tick and 13.362 ms for four 380mm impacts. The 40-tick p95 was 7.755 ms and work finished at tick 5. The 500kg result exceeded the existing 35 ms limit. Earlier full runs during this retune measured maxima of 31.722, 34.598 and 41.863 ms.

The table records earlier conventional penetration settings on the local arm64 Mac with Java 21. In an earlier clean build the whole 500kg impact tick took 27.149 ms, and the four-impact tick took 37.319 ms. Across the 40-tick window p95 was 25.847 ms, p99.9 and max were 37.319 ms, and all five strikes completed at tick 10 from the first impact. Times are in milliseconds.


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


### Phase 2 measurements

The deep-water measurements in the historical tables below predate the sea-floor excavation assertion. The earlier enclosed-water fixture checked refill at five points 12 blocks below the original bed and measured pending fluid work across the footprint.

In the 70-test clean release run, the revised 18-block FISSION basin took 742 ticks to finish terrain work. The 751 whole ticks through drain measured p95 13.515 ms and max 28.057 ms. The pending fluid queue peaked at 4,586 and drained to zero.

The original four primary fixtures cover a stone disc, a stone base with a 24-block striped terracotta mesa, an 18-block-deep basin and two overlapping blasts separated by (14, 0, 9). A fifth run exercises the maximum configured radius multiplier. All runs use full loaded chunks. Setup and initial lighting and fluid work drain before measurement. The timer includes ignition and every whole server tick between Pre and the final Post handler. The test records the age at which terrain work finishes and continues through lighting, scheduled fluids and five consecutive idle observations. Percentiles use nearest rank. Peak heap is total used server JVM heap during that run. Dedicated GameTest benchmarks have no network clients.

Two clean offline builds ran on local arm64 macOS with Java 21.0.10, Minecraft 1.21.1 and NeoForge 21.1.225. Both passed all 59 required GameTests. The table reports the final build, including downstream drain. The last two columns retain the earlier pre-tuning work age and the maximum measured in the other tuning run.

| Fixture | Terrain complete (tick age) | Whole ticks including drain | p95 ms | p99.9 ms | Max ms | Ignition ms | Peak heap MiB | Pre-tuning complete | Other run max ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Stone, FISSION | 61 | 171 | 10.435 | 19.659 | 19.659 | 19.659 | 1229 | 136 | 20.633 |
| Mesa, FUSION | 94 | 99 | 15.764 | 17.458 | 17.458 | 17.304 | 1898 | 227 | 17.420 |
| Deep water, FISSION | 74 | 79 | 17.169 | 20.524 | 20.524 | 19.436 | 771 | 273 | 16.193 |
| Overlap, FUSION and FISSION | 88 | 93 | 9.685 | 11.912 | 11.912 | 11.912 | 1138 | 284 | 12.695 |
| Stone, FISSION ×2 | 225 | 230 | 9.679 | 18.665 | 18.665 | 17.680 | 1925 | 619 | 16.611 |

All five scenarios assert a worst whole tick below 35 ms. Each run had fewer than 1,000 samples per fixture, so its nearest-rank p99.9 equals its maximum.

The same five fixtures were also run on a separate GameTest server with material alteration explicitly enabled. The whole-tick timer, drain conditions and 35 ms assertion were identical. Each strike samples its usual radius variation.

| Material alteration enabled | Terrain complete (tick age) | Whole ticks including drain | p95 ms | p99.9 ms | Max ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Stone, FISSION | 64 | 138 | 12.028 | 22.640 | 22.640 |
| Mesa, FUSION | 86 | 212 | 10.367 | 17.561 | 17.561 |
| Deep water, FISSION | 73 | 96 | 13.096 | 18.505 | 18.505 |
| Overlap, FUSION and FISSION | 107 | 112 | 10.378 | 12.478 | 12.478 |
| Stone, FISSION ×2 | 282 | 287 | 9.681 | 16.698 | 16.698 |

For reference, the preceding six-slice implementation’s mixed stone/dirt fixtures measured 29.119 ms maximum for FISSION and 29.089 ms for FUSION on this machine.

Two separate NeoForge clients ran against a loopback dedicated server. At approximately 95 and 129 blocks, server damage and client arrival agreed at ticks 4 and 6 for FISSION and 3 and 5 for FUSION. A FUSION packet delivered nine ticks after emission recovered crossings 4 and 6. In the mesa-top run, the FISSION origin stayed at Y=112 while the root at the center dropped from Y=85 at tick 10 to Y=72 at tick 20. Across the two clients the largest measured downward steps were 5.74 blocks/tick for both the preview and destructive skirt, 5.71 for BASE smoke older than 10 ticks and 5.73 for old column roots. These are measured sprite displacements including drift and lift. The 19-block ledge GameTest also checks forward motion while falling and landing by the eighth tick after leaving the ledge.
