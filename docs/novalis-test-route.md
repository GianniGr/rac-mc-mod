# Novalis travel and Gold Weapons room

Park the Travel Ship on a supported Overworld berth, open the Galactic Map, select Novalis and
confirm **Blast Off**. The server validates the parked pilot, ship, berth and destination; the
cinematic leads to the Novalis landing area (`racmc:novalis`). The ship stays at its Overworld berth.
The same map offers [Kerwan travel](kerwan-route.md); other planets can still be browsed.

| Where | Explicit use | Destination |
|---|---|---|
| Novalis, original exterior pad | Stand on the solid pad, look down at its top and use it with an empty main hand. | The supported floor of the Gold Weapons room (`racmc:novalis_gold_room`). |
| Gold Weapons room, original partner pad | Stand on the pad and use its top the same way. | The supported exterior pad top near the landing area; the Overworld berth remains saved. |
| Novalis, separate landing-area departure | Stand at the marked floor near `(2, 65, 2)`, look down at it and use it the same way. | The exact saved Overworld berth, provided it is still supported and clear. |

Walking onto a use point never starts a transfer. Each use checks world permission, footing, the
actual authored block at the clicked position, and the first solid hit from the server-retained eye
and view direction. A blocked or occupied destination leaves the visitor and their route in place.
Wait for the other visitor to move or clear the obstruction and try again. Player block placing and
breaking are disabled in the two Novalis dimensions.

The verified PAL v2.00 and NTSC-U v1.00 Level 01 placements link **1135 #961 / UID 402** in the
exterior to **1135 #962 / UID 403** in the room and back. Retail uses grounded Triangle, activates
the exterior pad only in Challenge Mode and transfers to the partner position plus `0.2` source Z.
Minecraft uses explicit block interaction, makes the route available on the first visit, and
lands on safe support. There is no campaign or Gold Weapons purchase prerequisite.
The separate Overworld departure is a Minecraft adaptation. The exterior transform is
`0.75 × (dx, dz, -dy)` from source `(162.530319, 136.393478, 60)` to `(0.5, 65, 0.5)`;
that supported landing is distinct from the original ship model berth. The exterior cap supports
the return at Y `65.1875`, and the existing room cap remains at Y `65.125`.

The save record under `racmc:novalis_test_return` retains beta versions 1 (operator room visit)
and 2 (direct ship-to-room visit). New ship visits use version 3: a nested version 2 Overworld
berth and the server-owned route identity (`novalis_landing` or `novalis_gold_link`). On-foot
operator visits use version 4 with the same route identities. Neither pad action writes a new
Overworld berth. Only a linked room visit returns to Novalis; the room pad on the legacy route
returns directly to the saved Overworld anchor. There is no saved
cinematic offer, pad activation or stale exterior coordinate to replay.

The server loads only the required native destination chunks. At return it can prepare the
saved berth's local collision halo even before the background ticket finishes after rejoin.
The approval and final native transfer use loaded-state rechecks. A failed transfer does not consume the visit or
detach a pilot who has not departed. Logout drops temporary tickets; a supported saved visit
resumes after rejoin or restart. If the saved position or dimension cannot be restored safely,
the server tries the exact saved Overworld berth. If that is also unavailable, it refuses the
connection with a diagnostic and retains the anchor for retry. Death ends the visit and uses
normal Minecraft respawn. Native worlds can use the full route without retail media.

## Gold Weapons room and operator commands

The room includes the center, display aisles, reachable portions of the raised rim, and the
return pad. Fresh worlds admitted to the original room profile generate only the return pad's
five blocks. The verified room shell and case faces provide collision; right-clicking a visible
case uses the same server-authorized quote and purchase as its native counterpart. Existing
unadmitted rooms keep their native block palette and existing saves.

## Test inputs

| Input | Effective behavior |
|---|---|
| `/racmc_novalis enter` | Operator permission level 2. Run on foot in the Overworld at the intended return point. The command records the supported stand and facing, then uses the normal Novalis exterior landing and links. |
| `/racmc_novalis enter_gold_room` | Explicit operator test shortcut to the room center. The return pad takes this visitor directly to the saved Overworld stand. |

Native preparation checks the four room chunks around `X=0` and `Z=0`. It can replace air and
a known original lane state at its original coordinate; other blocks deny preparation without
being overwritten. Original mode checks the generated pad without modifying the loaded chunks.

`NovalisRoomVisit.isReady` checks the loaded authoritative room layout without preparing it.
Client visual readiness is separate. The Overworld anchor's local chunks are retained while a
visitor is connected. A related room-to-exterior transition within a linked visit keeps the anchor;
leaving the managed route ends the visit.

## Geometry references

- Placement `962` at source `(253.863800, 128.129501, 54.468517)` maps to `(8.5, 65, 8.5)` with `0.5` blocks per source unit, using `(dx, dz, -dy)`. Source yaw `1.838649` maps to Minecraft yaw about `164.65°`. The test arrival uses a separate supported floor position at the room center; the original linked-pad `+0.2` source-Z transfer is below the measured pad support top and is not the Minecraft arrival target.
- The authored central floor, central roof and pad top are at `65`, `67.84375` and `65.125`. Against the original physical measurements, their transformed height errors are about `0.00012`, `0.01551` and `0.000004` block. The pad is an inscribed strip approximation of a `0.58`-block-radius disk. R25 measured physical pad radii of about `0.589–0.609` block; P59 measured the original visual skirt reaching `1.043` blocks. The skirt provides no pad support or interaction surface.
- Both verified editions gave the same bounded reference survey: 192 baked room-shell triangles in four components, no hero-only groups, ten separately placed class-304 case collision instances, and the distinct class-1135 pad. The wall narrows toward the ceiling and the first raised rim sits roughly `0.18` block above the flat floor. Props without original collision do not get a substitute blocker.
- The native layout uses authored terraced and tapered volumes on `1/16` horizontal tiles with
  `1/32` elevation increments. The fresh original profile uses the 192 bounded shell triangles
  and 96 class-304 faces at each of the ten case placements. Both discs yield the same 1,152
  triangles; Minecraft's triangle collision is two-sided. The [retail query rules][re-world]
  differ. The original-mode arrival is 0.001 block above the rounded native floor to clear
  the baked center at Y `65.0001165`.
- The pinned sources corroborate the [world collision layout][open-world], [grounded pad input][open-pad], [partner transfer][re-pad] and [source forward axis][re-yaw].

## Verification

Run on Java 21: `.\gradlew.bat --offline --max-workers=2 compileJava test --tests 'com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomTest' --tests 'com.github.giannigr.racmc.games.rac1.asset.Rac1CoordinateTransformTest'`. The unit fixture uses registered states, vanilla block collision and ray picking without opening a world or network session.

On the combined tree with the exterior generator, the opt-in travel fixture runs an ISO-free
Minecraft GameTest server without opening a listening socket. Use a fresh private directory
outside the worktree. It generates a test-only flat preset using the production dimension
definitions and uses embedded client packet channels.

```powershell
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/novalis-travel.init.gradle "-PnovalisTravelDirectory=$check" runGameTestServer
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/novalis-travel.init.gradle "-PnovalisTravelDirectory=$writer" -PnovalisTravelStage=write runGameTestServer
# After a passing writer shuts down, copy its runtime/world to the fresh reader's runtime/world.
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/novalis-travel.init.gradle "-PnovalisTravelDirectory=$reader" -PnovalisTravelStage=read runGameTestServer
```

The fixture exercises the parked offer and cinematic timer, concurrent arrival, both pad uses
and the separate departure; blocked or canceled transfers, a recreated connection, death and
beta return; and a linked room visitor restored from native player and chunk files in another
process. It does not exercise a live client's cinematic, rendered terrain or network timing.

`-PnovalisTravelStage=operator` exercises command entry and the complete return. On the combined
original-profile tree, `-PnovalisTravelStage=originalRoom` uses the ordinary dedicated media
selection in the isolated runtime, checks five generated room blocks, walks both tested rim
routes in both directions and uses all ten cases, with Survival and Creative purchase checks.

The private, read-only regional probe used the Level 01 native gameplay, baked shell and separate case faces. It compared continuous translating Steve-sized AABBs against one-sided source faces and against the authored native volumes. These are geometric sweeps, not a replay of Ratchet's capsule or Minecraft input. The original pad is excluded below so its step does not mask shell and case hits; its unchanged support and use are covered by the native fixture. The two verified discs gave identical summary results.

| Sweep (counts per region) | Samples | Mean absolute first-hit difference | Worst earlier / later | Authored-only stop / passage at the endpoint |
|---|---:|---:|---:|---:|
| Near-flat-floor standing, shell only | 288 | 0.050 | 0.131 / 0.093 | 0 / 0 |
| Above-rim-height standing, shell only | 288 | 0.105 | 0.318 / 0.050 | 0 / 0 |
| Above-rim-height standing, shell and cases | 288 | 0.058 | 1.770 / 0.111 | 0 / 0 |
| Above-rim-height crouched, shell and cases | 288 | 0.059 | 1.792 / 0.111 | 0 / 0 |
| Elevated jump-height standing/crouched, shell and cases | 576 | 0.060 / 0.092 | 1.403 / 0.103 and 1.312 / 0.028 | 0 / 0 |
| Diagonal ascent, center and near raised rim, shell only | 432 | 0.130 | 0.623 / 0.113 | 0 / 0 |
| Across adjacent case pairs, standing, cases alone | 225 | 0.094 | 1.693 / 0.106 | 7 / 0 |

Distances are in blocks along the sweep. The large first-hit differences include grazing paths where a case stops one sweep and the farther shell (or the probe endpoint) stops the other. The 25 offsets per adjacent case pair found the same three passable pairs in both profiles: placements `298–299`, `301–302`, `304–305` (respectively `5/1`, `7/5`, `5/4` source/authored clear sweeps). This fit narrows some borderline offsets; none of the 225 complete gap sweeps pass only in the authored fit. The native fixture also checks the continuous floor, ceiling and exterior seal and walks a supported route through `301–302` across the negative-Z chunk seam and up the rim.

Independent runtime verification is pending on the full-room tree. Start with a copied lane-layout test save and an ISO-free server. Check a fresh entry and a saved visitor, seam and rim travel, walk/crouch/jump at the case gaps and wall, pad support and explicit return, a blocked or unloaded origin and retry, overlapping arrivals, rejoin and restart. Compare contact with the original scene visually and look for movement corrections. Test a conflict in one room chunk before migration and confirm it leaves the other chunks untouched.

[open-pad]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/gold_bolts_and_teleporters.c#L1676-L1765
[open-world]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/tools/extract/collision.py#L40-L103
[re-pad]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/teleporter.rs#L259-L281
[re-world]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/collision_queries.md#L30-L100
[re-yaw]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/follow_camera.rs#L2479
