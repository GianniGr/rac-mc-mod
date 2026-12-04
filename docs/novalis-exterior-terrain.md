# Novalis native exterior terrain

This describes the native terrain profile used in existing saves and ordinary
dedicated hosting. [Original collision in eligible new worlds](novalis-baked-collision.md#original-collision-in-new-worlds)
uses the same exterior transform and native travel infrastructure.

The exterior runs on bounded, independently authored Minecraft shapes. No original triangles,
collision grids, sampled heightmaps, extracted assets, or disc access are needed by the server.
The R36 and R41 both-disc surveys provide landmarks, approximate surface and opening heights,
and dimensions around features such as the lift stops. Terraces, banks, walls and ceilings are
authored independently from that evidence.

## Travel and generation

`racmc:novalis` uses `racmc:novalis_terrain`, biome `minecraft:the_void`, and build range Y16–143.
The exterior transform remains `0.75 × (dx, dz, -dy)` from source
`(162.530319,136.393478,60)` to Minecraft `(0.5,65,0.5)`. The Gold Weapons room has its own fixed
layout and transform. [Travel and saved visit behavior](novalis-test-route.md) belongs to the
existing server route.

| Landmark | Supported feet | Native pick or support |
|---|---|---|
| Ship arrival | `(0.5, 65, 0.5)` | Dry terrace. The separate ship berth behind it is higher. |
| Gold Weapons pad, placement 961 | `(-2.167755, 65.1875, -1.689861)` | Six unchanged `racmc:novalis_exterior_pad` sections at Y65, X = -3/-2 and Z = -3/-2/-1. |
| Overworld departure | `(2, 65, 2)` | Four unchanged `minecraft:chiseled_stone_bricks` at Y64, X = 1/2 and Z = 1/2. |

`NovalisTerrainSupport.requiredChunks(AABB)` includes Minecraft's one-block collision search halo
(four chunks for the arrival, one each for the other two centers). `hasSafeSupport` reads only
already available full chunks on the server thread. It checks native clearance and dry, safe
support below the center of the candidate. Existing ticketing, placement and interaction checks
continue to use the actual native states. The terrain block's collision, pick and camera rays use
the same shape. The pad and departure marker have separate visual handling.

## Playable terrain

The terrain follows separate floor, wall, ceiling, ledge and water layers. Quarter-block rises
round authored slopes for the native player step height, with eighth-block caps at the pump
bend, reservoir lip and Waterworks bonus ledge. A single column can have nothing
between a submerged bed and a higher platform or rock ceiling. Sound, renderer visibility and
other scenic geometry do not create server supports.

| Region | Native traversal | Limits |
|---|---|---|
| Landing hub and western overhang | Wider irregular pavement, raised berth, separate dry bypass and shallow-runout bed east of the pad; western ledge descends independently beneath the upper shelf. | The west reach ends near the measured wet cut. Its alternate exit is unconfirmed. |
| Waterworks foot and upper chambers | Lower rising gallery, overhead arch, lift boarding shelves and clear flight columns; separate intermediate gallery, a separate deck above the upper reservoir, and Worker hall. The west pump bend stays on the narrow rim around the open gap. | Moving platforms connect the vertical stages. The high Gold Bolt ledge has support but no wall-jump substitute. The rapids descent, currents, and crank progression remain unimplemented. |
| Mushroom Cave | Dry entrance beyond the berth, a wider deep bend, sill by the first door, submerged passage with resurfacing space, and a distinct far dry cavern with a ledge toward the second door. | Crank gates and breakable rock are unimplemented. Other deep branches and original item placement are unverified. |
| Tobruk Crater | High and low banks for the class-726 lift, lower basin, a wet crossing below the hinged-bridge gap, mission-side dry terrace, and rising ridge. | The lift replaces the cliff staircase. The hinged bridge and the route beyond the surveyed ridge are outside this fit. |
| Crater river and Hydro-Pack cavern | Two swimmable reaches at the lower elevation, separated from higher rock at the tunnel, with recovery banks and a dry upper cavern ledge. | Retail currents and Hydro-Pack gating are unimplemented; the dry cavern opening and swim-bank transitions need a live pass. |

Decorative scenery and distant vistas outside these footprints can have no playable floor. The
original game uses a [capsule and one-sided collision][collision]; the mod uses native shapes and
fluids. Diagonal side contacts, water surface heights and motion differ between the games.

Covered terrain uses a native collision state with no rendered quads while original exterior
art is ready. During loading or if art becomes unavailable, stone fallback quads show the
generated support, including the arrival path to the pad and departure tiles. Authored short
links that have no original art remain visible. Scene readiness switches the fallback; it isn't
evidence that a particular collider matches a visible surface. Check support and both sides of
a route boundary against the local art, including overhead clearance and deliberate gaps.
Native fluids and interactions are independent of these visual states.

### Fit checks from the #73 live trial

The supplied poses were replayed headlessly with the fresh generator and both discs' opaque
art. These are local rays, not a reconstruction of the screenshots, player motion or GPU depth.

| Site | Composed T55 pin | Corrected native terrain |
|---|---|---|
| Upper lift approach `(1.685, 65, -4.781)` | Native and imported floor both Y65; supplied yaw/pitch missed both. | Same floor and dock; removed the off-route cliff staircase whose mid-sections had no matching visible floor. |
| West pump room `(74.720, 84.25, -10.020)` | Native floor Y84.25; art Y84.124. The diagonal connector also supported nearby empty art columns. | Floor Y84.125 around the room, with a narrower route around the open bend and a side wall at the measured west edge. |
| Upper reservoir `(89.5, 84.25, -21.5)` | Native bed Y79 and water below the visible Y84.125 lip, with no lip support. | Local Y84.125 deck; water and submerged movement remain below it. |
| Mushroom approach `(2, 65.75, 15)` | An up ray hit a native roof at Y70; a west eye-level ray hit at X-1. Neither ray hit nearby opaque art. | No artificial entry roof or side wall at these contacts. The entrance keeps its dry floor. |
| Mushroom flying pose `(9.003, 68.810, 29.727)` | The center ray hit the native rim near `(-3.462, 62.626, 33)` before the selected rock floor near `(-6.775, 60.552, 33.870)`. | The bend is deeper through the earlier hit and has no solid hit within the first 16 blocks of the replay ray. |

The opaque cave ties can still enter the original camera's near plane without a native hit.
At the deep bend, the native source-water surface is Y65.889; R41 sampled original water at
Y65.785 nearby. Native collision probes separate these from rock hits. Imported water ordering,
near-plane clipping, and actual frame appearance remain renderer and client verification work.

## Moving-platform interfaces

The static terrain leaves the class-726 path and the seven Waterworks piston caps clear.
Accommodating a cap includes room for a standing player and leaves lower rock and water
separate. Banks below are generated native standing poses, in world coordinates; they need
not share a cell with the corresponding deck. Crossing short dock gaps uses a hop where the
deck does not abut a bank.

| Placement | Approaching bank | Other bank |
|---|---|---|
| Crater lift #1 | `(-0.125, 65, -4.5)` | North `(9.5, 50.25, -14.5)` or south `(9.5, 50.25, -18.5)` |
| Lower pistons #715 and #714 | `(36.5, 70.25, 9.5)` | Shared-height ledge at `(38.5–39.5, 73.25, 12.5)`, then `(42.5, 76.5, 14.5)` |
| Piston #727 | `(68.5, 81.25, -5.5)` | `(72.5, 83.5, -5.5)` |
| Piston #728 | `(85.5, 84.25, -8.5)` | `(88.5, 86.25, -8.5)` |
| Pistons #729 and #730 | `(91.5, 84.25, -33.5)` | Shared shelf `(93.5, 87.75, -31.5)`, then `(94.5, 90.75, -28.5)` |
| Piston #731 | `(94.5, 84.5, -18.5)` | `(94.5, 86.25, -15.5)` |

## Existing saves

Generation occurs in the noise stage. Existing full chunks, their blocks and prior edits remain as
saved, and the next newly generated chunk uses the fitted layout. This preserves existing visit
records, the pad, and Overworld return. A world with different terrain generations can retain the
old stairs, raised banks, or sharp seams. A saved block edit can still deny an unsafe endpoint.

For an upgrade of already generated terrain, first move visitors and their equipment to the
Overworld and make a stopped-world copy. Inventory the generated chunks and edits within the
target region of `dimensions/racmc/novalis`, including both sides of any route seam, the
collision halo around its docks, and player blocks or entities to retain. On the copy, replace
only the reviewed, unmodified exterior chunks needed to cover that connected route, and verify
arrival, pad/return, both edges of the route, and restart before adopting the copy. A mixed
chunk set is valid to keep with the limits above. There is no automatic converter, blanket
regeneration, or change to player data, the Overworld, or `racmc:novalis_gold_room`.

## Headless checks

Run on Java 21:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests '*NovalisTerrainSupportTest' --tests '*NovalisRoomTest' --tests '*NovalisVisitAnchorTest'
```

The opt-in fixture uses a private flat-preset test dimension with the production terrain codec.
Use a fresh private `$root` outside every worktree and create both stage directories with
loopback-only `server.properties` (`server-ip=127.0.0.1`, `server-port=0`, `enable-query=false`,
`enable-rcon=false`). Copy the writer world only after the required test succeeds and all
dimensions are saved; the reader's world directory must be absent.

```powershell
$init = 'src/test/fixtures/novalis-terrain.init.gradle'
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 --init-script $init "-PnovalisTerrainTestDirectory=$root" -PnovalisTerrainTestStage=write runGameTestServer
Copy-Item -LiteralPath "$root/native/write/world" -Destination "$root/native/read/world" -Recurse
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 --init-script $init "-PnovalisTerrainTestDirectory=$root" -PnovalisTerrainTestStage=read runGameTestServer
```

For a version-crossing check, run the writer with the pre-fit generator and fixture, and run
the fitted reader with `-PnovalisTerrainExpectLegacy=true`. This checks that the original
hub state, a removed floor and a placed glass block survive while a new Hydro-Pack chunk uses
the fitted layout.

The fitted writer checks two-way walking, short hops, swimming,
Mushroom Cave dry-to-pool and swim-to-bank seams, 16 lift-bank standing poses, and clearance
for the crater lift and seven Waterworks caps. Floor, wall,
ceiling and gap rays use all three native pick modes. The [travel
fixture](novalis-test-route.md#verification) exercises visits separately. GameTests move
native bodies and trace native shapes; original player input, rendered depth/fit and visual
readiness transitions require an integrated client playtest.

[collision]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/collision_queries.md#L30-L110
