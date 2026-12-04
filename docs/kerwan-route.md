# Kerwan / Metropolis travel

Park the Travel Ship on a supported Overworld berth, select **Kerwan** on the
Galactic Map, and confirm **Blast Off**. The pilot arrives on the dry landing
deck in `racmc:kerwan`; the ship remains parked in the Overworld.

To leave, stand on the chiseled stone marker at `(-2.5, 65, 1.5)`, look at its
top, and use it with an empty main hand. Walking onto the marker does not
activate it. If the saved berth is obstructed, the pilot stays in Kerwan and
can retry at the same marker after the berth is clear.

## Native route

Both verified Level 03 editions place hero marker #0 / UID 59 at source
`(263.9819641113281, 102.09247589111328, 54.5)`, on the baked dry deck at source
Z54.5. `KerwanLevel` maps this to `(0.5, 65, 0.5)` with yaw `180°`, facing the
city approach. The affine mapping is `worldOrigin + 0.75 × (dx, dz, -dy)`.
The original ship berth is separately at source
`(248.46194458007812, 98.92123413085938, 55.5)`, or approximately
`(-11.140015, 65.75, 2.878431)` at `−50.337°` in Minecraft. The original ship
path 105 starts above that berth; neither the berth nor the path is the
player's arrival support.

| Region | Native traversal |
|---|---|
| Landing deck and covered gate | Dry deck to a narrowing supported passage with side jambs and overhead clearance. The departure marker is a separate Minecraft adaptation on the same deck. |
| Descent and first plaza | Quarter- and half-block grades follow the connected narrow descent to the broad plaza. The vendor apron is reachable on foot. |
| West grade and first arcade | Graded dry pavement leads through the shallow rise at music box 20 to a visible cutoff at the first arcade. There is room to turn and walk back. |

The server generates fitted floor, wall, ceiling and ledge volumes using
native block states. Shapes are based on R42's both-disc landmark and contact
survey; they do not depend on original collision geometry, retail media or
client art. The backs of the platform and the downhill surroundings leave
the original taxi and transit gaps open. The separate ship berth, original
trains and traffic, animated obstacles, Helga's course, and vendor and story
progression are outside the playable footprint.

The normal block models show the native terrain during art load or failure.
The client scene may hide the art-backed shapes in the bounded region given
by `KerwanLevel.nativeArtBounds()`. The cutoff and departure marker stay
visible. Generated blocks and existing edits persist through restart.

## Original fitness course

Starting in 0.4.2-beta, wall jumping is a shared player move wherever verified Original collision is loaded.
The move probes the baked wall in front of an airborne player, admits suitable collision types and angles,
and requires a fresh Jump. A chained kick requires a nearly opposite face. No shaft needs a hand-written
coordinate envelope or triangle list. Player-built walls do not qualify.

For a diagnostic attempt, add the JVM option `-Dracmc.kerwanWallTrace=true`
on the server and, for mirror diagnostics, on the client. The default is off.
Using ordinary movement and a fresh Jump press at the lower wall produces
`KERWAN_WALL_TRACE` lines with input age, contact, accepted movement, and
mirror outcomes. The trace is limited to 80 samples per side per process.
Wall jump has no held-item requirement; cable acquisition still requires a
carried OmniWrench.

The lower and upper shafts still need live route checks, including the landings and the continuous course link to cable 0.
The stationary yellow object has not been matched to an authored placement.
The tower movers remain unenrolled: their startup contacts with baked terrain
do not establish support, and a separate rider-clearance obstruction remains.
The course needs an ordinary cable-0 landing witness and a clear, supported
transfer before tower rider carry can be enabled.

## Saved return and verification

Kerwan uses the existing version 3 visit record with `kerwan_landing` and the
original Overworld berth. Arrival, rejoin and return wait for the full chunks
and entity data needed by the destination pose. Checks at the native transfer
use the actual clearance, footing and occupancy. Temporary tickets are
released when the attempt ends. Rejoin can resume a safe native pose or
recover to the same saved Overworld berth; if neither is safe, the server
refuses recovery and preserves the return record. Death follows normal
Minecraft respawn. Novalis and Gold Weapons room saves retain their existing
formats and routes.

The ISO-free travel fixture uses the production dimensions in its private
flat preset. Run Java 21 with distinct private `$check`, `$writer` and
`$reader` directories. After a successful writer shuts down and saves,
copy its `runtime/world` into the fresh reader's `runtime` directory:

```powershell
$init = 'src/test/fixtures/novalis-travel.init.gradle'
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 -I $init "-PnovalisTravelDirectory=$check" -PnovalisTravelStage=kerwanCheck runGameTestServer
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 -I $init "-PnovalisTravelDirectory=$writer" -PnovalisTravelStage=kerwanWrite runGameTestServer
Copy-Item -LiteralPath "$writer/runtime/world" -Destination "$reader/runtime/world" -Recurse
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 -I $init "-PnovalisTravelDirectory=$reader" -PnovalisTravelStage=kerwanRead runGameTestServer
```

The fixture exercises cold arrival preparation, exact ticket coverage and
cleanup, native movement and shape rays, and blocked return followed by exact
berth retry after restart. A live client pass is still needed for map input,
cinematic handoff and original art alignment.
