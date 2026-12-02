# Novalis native exterior terrain

The exterior uses a bounded, independently authored Minecraft terrain layout. The dedicated server
generates the blocks without a disc, cache, renderer, or extracted collision data. The separate
`racmc:novalis_gold_room` keeps its existing footprint and states.

## Travel and generation contract

Use the `racmc:novalis_terrain` chunk generator with `"biome": "minecraft:the_void"`. The
exterior dimension's build range is Y16–143 inclusive. Travel owns the dimension definition,
source-to-Minecraft transform, tickets, occupied-space checks, use handling, and saved visits.
The generator installs blocks only at vanilla's noise stage, one chunk at a time; it does not
force-load the map, use a per-world install marker, or reopen a saved full chunk to repair it.
Player blocks and player removals persist across a normal save and restart. Expansion of the
layout must account for already generated borders.

| Landmark | Supported feet | Native pick or support |
|---|---|---|
| Ship arrival at the original hero landing | `(0.5, 65, 0.5)` | Dry paved floor. The higher ship berth is a separate terrace. |
| Novalis half of the linked Gold Room pad, placement 961 | `(-2.167755, 65.1875, -1.689861)` | `racmc:novalis_exterior_pad`, six fitted cells at Y65, X = -3/-2 and Z = -3/-2/-1. `NovalisExteriorPadBlock.matches` checks the cell and exact section state. |
| Separate Overworld return action | `(2, 65, 2)` | Four `minecraft:chiseled_stone_bricks` at Y64, X = 1/2 and Z = 1/2. |

`NovalisTerrainSupport.requiredChunks(AABB)` includes Minecraft's one-block collision search
halo and returns an empty list for invalid or oversized boxes. At default standing dimensions,
the landing requires four ready chunks and the other two centers require one each.
`hasSafeSupport(ServerLevel, Entity, AABB)` reads already available full chunks on the server
thread. It checks world/build limits, nonintersecting native clearance, dry/nonhazardous body
and contact cells, and support near the center underfoot. It performs no ticketing, generation,
repair, occupancy check, or transfer. A saved edit can deny a later visit to an obstructed or
unsupported endpoint.

The iron-faced pad support and visual/picking/collision shapes are the same six pieces. Its
3/16-block rise matches the survey; its stepped perimeter is inset relative to the measured
0.9146-block physical radius. The art skirt can extend beyond the physical cap and does not
support movement or use. Vanilla blocks remain visible at the landing and Overworld marker;
the original pad art may cover the native pad model once ready. Live camera behavior and
terrain/prop depth agreement with the client artwork still need integrated verification.

## Traversal scope

The hand-laid paths use half-block steps and independent layers for caves, roofs, decks and
water. The R36 both-disc transects and placement survey identify the landmarks; they do not prove
clearance or continuously reachable floor across the source map. The original hero used a
[capsule, one-sided collision, separate prop collision and water surface filtering][collision].
Minecraft uses native blocks and fluids, so oblique or low edges, falls, stair grades, water
surface height and current behavior can differ.

| Region | Native support | Missing or unproved |
|---|---|---|
| Landing hub | Shared floor, distinct exterior pad and Overworld marker, half-block steps up to the ship berth. | Retail props, exact sill and edge fits, occupied arrivals and actual visit behavior are integration checks. |
| Waterworks | Dry bank around east shallows, lower passage with a separate overhang, stair/switchback ascent and upper galleries toward the Worker side. Local upper reservoir remains below elevated spans. | Original dynamic lifts/cranks, wall-jump path, complete upper chamber fit and continuous rapids descent. The stairs are an alternate; the original straight lower gap is open. |
| Mushroom Cave | Dry entrance behind the berth, deep pool and submerged spans, short roofs alternating with surface air, distinct far-side dry chamber. | Original crank gates, breakable rock, alternate treasure branches and live surface-to-bank traversal. The swim and dry chamber samples are distinct. |
| Tobruk Crater | Dry bypass beside the retail lift's fall, native bridge deck above river, lower checkpoint approach and ridge route. | Rotating/hinged bridge mechanics, exact Chairman destination and route beyond the rock stop. |
| Crater river | Wet corridor below dry bridge, separate rising bank approach to the upper side. | Hydro-Pack gate/current behavior and live climb from water to bank. |
| Western underpass | Lower dry stepped ledge below a separate upper shelf. | West water continuation and alternate exit identity. |

These are supported paths through the exterior; distant imported scenery and routes outside the
authored footprint can have no native floor. The rock stops mark two unproved continuations.
There is no full exterior traverse or visual fit certification. Gold purchases and mission
actors are outside this terrain implementation.

## Verification

Run the focused tests on Java 21:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests 'com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupportTest' --tests 'com.github.giannigr.racmc.novalis.NovalisRoomTest'
```

The opt-in native fixture is a no-listener GameTestServer with a private flat-preset test
dimension using the production generator. Use a fresh private `$root` outside every worktree;
create the `native/write` and `native/read` directories with loopback-only `server.properties`
(`server-ip=127.0.0.1`, `server-port=0`, `enable-query=false`, `enable-rcon=false`).
Wait for the writer to report its required test passing and all dimensions saved before
copying its world. The destination must be absent.

```powershell
$init = 'src/test/fixtures/novalis-terrain.init.gradle'
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 --init-script $init "-PnovalisTerrainTestDirectory=$root" -PnovalisTerrainTestStage=write runGameTestServer
Copy-Item -LiteralPath "$root/native/write/world" -Destination "$root/native/read/world" -Recurse
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 --init-script $init "-PnovalisTerrainTestDirectory=$root" -PnovalisTerrainTestStage=read runGameTestServer
```

The writer checks no-load denial, standing/crouching seam traversal, exact local travel
supports, cap collision/outline/visual rays, berth steps, native up/down movement, a fall
onto the wet bed, sampled walking and swimming paths, and denial after an edit. The reader
checks the unaffected pad and return marker and confirms a removed floor and placed glass
survive the restart. The fixture uses movement vectors and native collision on test players;
it does not simulate client input, a retail playthrough, or P102's interaction sequence.
The writer passed across 48 explicitly requested chunks, with 1,810 walk samples over
447.07 horizontal blocks and 515 swim-pose samples over 128.09 horizontal blocks.
The 13 focused JUnit tests include 11 legacy Gold Room regression tests.

[collision]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/collision_queries.md#L30-L110
