# Novalis Gold Room walkability test

The test dimension `racmc:novalis_gold_room` opens the room center, display aisles, reachable portions of the raised rim, and the return pad. Its invisible blocks are ordinary Minecraft block states shared by server and client. The shell follows the room perimeter, with a terrace at the rim and a taper toward the ceiling. Each of the ten displayed cases has its own blocker; space between cases is available where Steve's body fits.

## Test inputs

| Input | Effective behavior |
|---|---|
| `/racmc_novalis enter` | Operator permission level 2; self only, no arguments or target coordinates. Run as a grounded player in the Overworld at the intended return point. The server checks standing clearance, support, player overlap, hazards, chunk availability and world border, then records that pose and sends the player to the room center facing the pad. A failed check ends the request without moving the player. |
| Right-click the return pad | Stand on the solid pad, look down and use the normal block-interact input (empty main hand for testing). The server checks actual pad support, current dimension and the caller's saved anchor, then revalidates the destination. Walking onto the pad alone never teleports. If the origin is obstructed, occupied or unloaded, the player remains in the room and may retry. |

The test command prepares the four room chunks around `X=0` and `Z=0`. Preparation first checks the entire footprint. It can replace air and a known original lane state at its original coordinate; other blocks deny preparation without being overwritten. A mixed layout left by interruption can be retried, but entry and saved-visit resumption require all four loaded chunks to match the current profile. Original lane state IDs remain readable for that migration.

`NovalisRoomVisit.isReady` checks the loaded authoritative layout without preparing it; it does not represent client visual readiness. The server keeps the operator's origin chunk available while they are connected on the visit. The versioned anchor is saved on that player; migration keeps existing anchors. On rejoin a valid visitor resumes in place after clearance and overlap checks. Leaving the room or respawning ends the visit. An unsafe rejoin attempts the same validated saved return once; if that is unavailable, the connection is refused with a diagnostic.

## Geometry references

- Placement `962` at source `(253.863800, 128.129501, 54.468517)` maps to `(8.5, 65, 8.5)` with `0.5` blocks per source unit, using `(dx, dz, -dy)`. Source yaw `1.838649` maps to Minecraft yaw about `164.65°`. The test arrival uses a separate supported floor position at the room center; the original linked-pad `+0.2` source-Z transfer is below the measured pad support top and is not the Minecraft arrival target.
- The authored central floor, central roof and pad top are at `65`, `67.84375` and `65.125`. Against the original physical measurements, their transformed height errors are about `0.00012`, `0.01551` and `0.000004` block. The pad is an inscribed strip approximation of a `0.58`-block-radius disk. R25 measured physical pad radii of about `0.589–0.609` block; P59 measured the original visual skirt reaching `1.043` blocks. The skirt provides no pad support or interaction surface.
- Both verified editions gave the same bounded reference survey: 192 baked room-shell triangles in four components, no hero-only groups, ten separately placed class-304 case collision instances, and the distinct class-1135 pad. The wall narrows toward the ceiling and the first raised rim sits roughly `0.18` block above the flat floor. Props without original collision do not get a substitute blocker.
- The shared profile uses an independently authored faceted envelope, terraced rim and tapered case volumes on `1/16` horizontal tiles with `1/32` elevation increments. A `0.6 × 1.8` standing body or `0.6 × 1.5` crouched body can catch earlier or later on these boxes than on the original oblique faces. Native volumes also block from either side. The original source has [one-sided baked and separate moby collision][re-world]. No original faces are used at runtime.
- The pinned sources corroborate the [world collision layout][open-world], [grounded pad input][open-pad], [partner transfer][re-pad] and [source forward axis][re-yaw].

## Verification

Run on Java 21: `.\gradlew.bat --offline --max-workers=2 compileJava test --tests 'com.github.giannigr.racmc.novalis.NovalisRoomTest' --tests 'com.github.giannigr.racmc.asset.Rac1CoordinateTransformTest'`. The unit fixture uses registered states, vanilla block collision and ray picking without opening a world or network session.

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
