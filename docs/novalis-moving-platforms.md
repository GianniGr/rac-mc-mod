# Novalis moving platforms

The exterior has one native landing-to-crater lift and seven Waterworks pistons.
Walk or jump onto the deck. It carries supported bodies without mounting them,
so you can walk around or jump off normally. Step onto a dry shore at a stop.

| Placement | Class | Native deck centers (X, Y, Z) | Travel |
|---|---:|---|---|
| 1 | 726 | `(-0.125, 65, -6.75)` ↔ `(9.5, 50.75, -16.875)` | Calls from the other dock, or moves when boarded after re-arming. |
| 714 | 703 | `(41.75, 76.625 → 73.25, 12.25)` | Automatic, 15 travel ticks each way. |
| 715 | 703 | `(36.5625, 70.25 → 73.25, 11.8125)` | Automatic, 15 ticks. |
| 727 | 715 | `(70.5, 81.875 → 83.375, -4.9375)` | Automatic, 8 ticks. |
| 728 | 715 | `(86.8125, 84.875 → 86.375, -8.6875)` | Automatic, 8 ticks. |
| 729 | 715 | `(91.6875, 84.875 → 87.875, -31.5625)` | Automatic, 8 ticks. |
| 730 | 715 | `(94.125, 90.875 → 87.875, -29.8125)` | Automatic, 8 ticks. |
| 731 | 715 | `(94.375, 84.875 → 86.375, -16.8125)` | Automatic, 8 ticks. |

The crater lift starts at the landing. It follows an independently authored
path with a nearly level exit, a turn and a 14.25-block total
descent. Its retail path 40 takes roughly 4.5 seconds with acceleration. In
Minecraft a grounded visitor can call the empty lift from within five blocks of
the opposite stop. After a stop, leaving the lift clear re-arms boarding. The
five-tick stop delay and the ten-tick descending retry follow the source timing
at Minecraft's tick rate. The pistons pause 40 ticks at each stop and need no
switch or story flag. The 0.375-second pistons round up to eight travel ticks.
No crank, Worker or Chairman events are synthesized; the static route supplies
local connections where that progression is unavailable.

The platform and every rider are checked against the actual loaded blocks and
other occupied bodies before a motion step is accepted. A blocked deck or rider
holds the whole platform, including its saved progress, until a clear retry.
Someone standing on the adjoining bank keeps static footing when their center
is over it. Only the piston caps have native collision; the original visual
shafts can telescope into the surrounding floor. The native stop coordinates
and shallow cap boxes use measurements from the two supported retail discs.
There is no retail path, mesh or collider data in the save or in movement packets.

The dimension saves the bounded path progress and movement phase separately
from the tracked entity. A loaded view is recreated from that state after
chunk unload or server restart. Rejoin accepts saved deck footing only on the
same still-loaded entity, at the same progress, with dry standing clearance and
no occupants. If the deck moved, was recreated, or became unsafe, the existing
Novalis visit logic uses the saved Overworld berth. Travel anchors and the
linked Gold Room are unchanged.

The client uses the verified Level 01 mesh at each exact placement. The rest
art covers first tracking, then the original mesh follows the native entity.
Its translated bounds drive culling and draw order. A lost tracked entity
doesn't reinstate a rest-pose double. When that mesh is unavailable, the
tracked entity shows a temporary cap at the native support height.

## Verification

Run the focused checks on Java 21:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests '*PlatformMotionTest' --tests '*NovalisPlatformRetailArtTest'
```

Set `RACMC_NOVALIS_LEVEL_NTSC` and `RACMC_NOVALIS_LEVEL_PAL` to the approved
in-place discs to include the original CPU mesh and moved draw selection
checks. The motion and fallback tests do not require a disc.

Use the [Novalis travel GameTest fixture](novalis-test-route.md#verification)
in a fresh private directory with `-PnovalisTravelStage=platformCheck`.
The fixture supplies test shores to exercise native movement independently
of the production terrain fit. `platformWrite` and `platformRead` use fresh
writer and reader directories. Copy only the private writer's `runtime/world`
to the reader's `runtime/world` after the writer passes and shuts down. The
reader checks saved platform progress and the visit's Overworld recovery.
Connected clients still need to check boarding while a piston is moving,
walking and jumping off a cap, simultaneous riders, crossing the chunk seam,
and third-person fit and translucency in ordinary and Fabulous rendering.

Source: [ReRAC path lift][path] and [OpenRAC piston update][piston].

[path]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/path_platform.rs
[piston]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/l01_novalis/elevator_and_birdbot.c#L3297-L3355
