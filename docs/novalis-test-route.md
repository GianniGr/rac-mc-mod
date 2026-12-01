# Novalis Gold Room test route

The test dimension `racmc:novalis_gold_room` admits one route from the surveyed room center to the return pad. Its invisible blocks are ordinary Minecraft block states shared by server and client. The layout is an independently authored lane with containment at its edges; those edges are test boundaries rather than approximations of the original walls. The rest of the room is outside the admitted route.

## Test inputs

| Input | Effective behavior |
|---|---|
| `/racmc_novalis enter` | Operator permission level 2; self only, no arguments or target coordinates. Run as a grounded player in the Overworld at the intended return point. The server checks standing clearance, support, player overlap, hazards, chunk availability and world border, then records that pose and sends the player to the room center facing the pad. A failed check ends the request without moving the player. |
| Right-click the return pad | Stand on the solid pad, look down and use the normal block-interact input (empty main hand for testing). The server checks actual pad support, current dimension and the caller's saved anchor, then revalidates the destination. Walking onto the pad alone never teleports. If the origin is obstructed, occupied or unloaded, the player remains in the room and may retry. |

The test command prepares a single room chunk. `NovalisRoomVisit.isReady` checks the loaded authoritative layout without preparing it; it does not represent client visual readiness. The server keeps the operator's origin chunk available while they are connected on the visit. The versioned anchor is saved on that player; a valid rejoin keeps their room position and renews the ticket. Leaving the room or respawning ends the visit. If rejoin finds the player outside the admitted route or inside an obstruction, it attempts the same safe saved return once; if that is unavailable, the connection is refused with a diagnostic. Restore the origin clearance or use an operator-controlled safe exit when testing recovery.

## Geometry references

- Placement `962` at source `(253.863800, 128.129501, 54.468517)` maps to `(8.5, 65, 8.5)` with `0.5` blocks per source unit, using `(dx, dz, -dy)`. Source yaw `1.838649` maps to Minecraft yaw about `164.65°`. The test arrival uses a separate supported floor position at the room center; the original linked-pad `+0.2` source-Z transfer is below the measured pad support top and is not the Minecraft arrival target.
- The authored floor, roof and pad top are at `65`, `67.84375` and `65.125`. Against the R25 central reference measurements, their transformed height errors are about `0.00012`, `0.01551` and `0.000004` block. The `0.125` step is native. The pad is an inscribed strip approximation of an independently authored `0.58`-block-radius disk. R25 measured physical rim radii of about `0.589–0.609` block; P59 measured the original visual skirt reaching `1.043` blocks. The skirt provides no pad support or interaction surface. Original rim completeness and case/perimeter access are outside the route claim.
- Public facts checked at the pinned sources: [OpenRAC's grounded teleporter input and partner transfer][open-pad], [OpenRAC's separate world collision decoder][open-world], [ReRAC's partner rotation and height][re-pad], [ReRAC's one-sided baked and separate moby collision][re-world] and [ReRAC's source forward vector][re-yaw]. The layout does not contain original collision faces or retail asset data.

## Verification

Run on Java 21: `.\gradlew.bat --offline compileJava test --tests 'com.github.giannigr.racmc.novalis.NovalisRoomTest' --tests 'com.github.giannigr.racmc.asset.Rac1CoordinateTransformTest'`. The unit fixture uses registered block states, vanilla block collision and ray picking without opening a world or network session.

The reserved runtime check should use the exact combined P59/P60 tree with two clients on a server that has no Novalis ISO. Verify center arrival, ordinary walk and step onto the pad, the explicit supported return, a blocked/occupied anchor and retry, wrong dimension and off-pad/airborne input, independent return anchors, denied overlapping landings, rejoin and a clean server restart. Observe normal/sprint/jump approaches for clipping or repeated collision corrections and confirm that the original pad and floor align with the physical route. These runtime cases are pending.

[open-pad]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/gold_bolts_and_teleporters.c#L1676-L1765
[open-world]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/tools/extract/collision.py#L40-L103
[re-pad]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/teleporter.rs#L259-L281
[re-world]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/collision_queries.md#L30-L100
[re-yaw]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/follow_camera.rs#L2479
