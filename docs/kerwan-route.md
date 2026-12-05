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

Ledge grip, A/D shimmy and Jump-to-climb use the shared Original collision rules.
Before a grip is established, an eligible airborne wall contact has priority.
An established grip keeps Jump for climbing; an accepted wall arc or cable ride
prevents ledge travel.

For a diagnostic attempt, add the JVM option `-Dracmc.kerwanWallTrace=true`
on the server and, for mirror diagnostics, on the client. The default is off.
Using ordinary movement and a fresh Jump press at the lower wall produces
`KERWAN_WALL_TRACE` lines with input age, contact, accepted movement, and
mirror outcomes. The trace is limited to 80 samples per side per process.
Wall jump has no held-item requirement; cable acquisition still requires a
carried OmniWrench.

The retained course fixture records opposing baked-face pairs on both shafts:
the lower pair faces along Z, and the upper pair along X. Those samples establish
wall geometry only. Normal-input contact, kicks, landings and the continuous
course link to cable 0 still need live checks for both shafts.

### Yellow tower moving blocks

The class-928 movers remain held: neither row is registered as a moving
platform, so no moving deck, tracked art, or rider carry is active for them.
The pictured yellow object identifies the area; its exact art placement is
unverified. The two verified collider placements are:

| Row | UID | Authored spline | Stop-to-stop travel |
|---|---|---|---|
| 957 | 80 | 39 | 2.044 blocks along world Z |
| 958 | 82 | 41 | 2.043 blocks along world Z |

Both editions match the placement records and class collider. The P173
standing probe found source face `18` as center support for each row.
Faces `22` and `10` are also from the authored collider; the evidence does
not identify either as decorative art or establish a substitute deck shape.

- **Mover hull contact:** the closed NTSC-U r8704 receipt found four transverse
  interior crossings with fixed baked face `48516` (raw type `0x4a`): face
  `22` at each first stop and face `10` at each near-last pose. The latter is
  less than `0.000071` blocks from the exact last stop. That remaining
  translation lies in the mover face's horizontal plane, and the crossing
  witness is more than `0.030` blocks inside both triangles. The witness
  therefore remains inside at the exact last stop too. A detour or different
  timing between the same stops cannot clear those hull contacts.
- **Rider clearance:** the separate P173 forward sweep failed in all nine
  sampled lateral standing strips (row 957 on face `53848`, row 958 on
  `53838`). Both modeled center bodies also overlapped `48516` at phase 120.
  At the last stop they overlap `54897` (and `54898` for row 957).
  No sampled static step-off reached support. A timed transfer during an earlier
  exposed interval was outside that probe.

#### Authored movement and course order

The [pinned ReRAC mover update][kerwan-mover] writes the authored spline pose
without a baked-world veto and publishes `CarryRiders` with the pose delta.
The [hero update][kerwan-rider] then resolves the carried capsule, probes
ground again and records the displacement actually applied. A deck can
therefore cross baked geometry in the original while the rider still collides
with it. The hull contacts at the stops do not by themselves rule out a
transfer; the separate rider hits, including `48516` at phase 120, still rule
out the measured body paths.

The [PS2 walkthrough][kerwan-course] describes the first zipline before the
tower, then boarding exposed platforms, timed lower-to-upper transfers, and
a wall-jump ascent. This agrees with the gate order in `KerwanHelgaCourseFixture`.
Neither source binds those transfers to rows 957/958 or identifies a receiving
surface for either row. The fixture's cable-0 landing is an isolated fit
witness; the ordinary landing and walk from it to a tower approach remain
separate course checks.

#### Translated stop fit

- Moving either stop up to `1/64` block on each axis, including combined
  shifts, leaves the r8704 crossings. A witness on the fixed plane and the
  translated mover plane stays inside both triangles.
- Translating both stops `0.25` block along `+Z` preserves each stroke and
  separates the four measured hull/terrain pairs. It still leaves the fitted
  standing rider at the far stop inside baked face `54897` on each row.
  The same face cuts the same translated body at the last stop and phase 120,
  so it cuts the body between those poses as well. A second face shared by
  phases 120 and 92 (`53848` or `53838`, respectively) extends that continuous
  blocked interval to `+1.443` blocks for 957 and `+1.4429` for 958 (rounded).
- The nearest retained clear center sample along that rail is about
  `+1.456` blocks from each far stop. That is a standing-body sample only.
  Bringing just the far stop there would remove about 71% of the stroke;
  moving both stops there would put the other stop beyond the sampled track.

The retained records contain contact IDs, margins, and stance samples, but
do not include the local triangle coverage or the actual boarding and
receiving geometry needed to validate a lateral or raised fit. They also
do not establish that the two rows transfer directly to each other.
Connected clearance on loaded terrain and a usable climb remain unverified.

#### Requirements for shared platform enrollment

- **Admission:** bind the exact level/profile, placement IDs, collider and
  art anchor, and the validated stop and route data on both sides. The
  current square `PlatformRoute` deck needs evidence for the entire solid
  footprint; a center hit on face `18` is insufficient.
- **Movement:** use the shared loaded-area gates and keep baked terrain,
  native shapes (including edits), static objects, the other mover and
  occupants solid to the rider. Audit deck-hull contacts separately. Any
  motion-only allowance must be limited to the exact admitted mover and its
  verified baked contacts. A continuous full-body probe must cover boarding,
  carriage, takeoff, receiving support and settle. Publish only accepted poses.
- **Carry and presentation:** use the same accepted pose for support,
  queries, and tracked art. Reuse scoped watch and carry accounting so
  the upright rider moves only by the accepted displacement and stale
  frames cannot carry after the watch or level retires.

#### Next evidence pass

When a read-only serial lease is available, start with the NTSC-U r8704
contact baseline and the Kerwan Original v2
coordinate transform. Limit the probe to the 957/958 pair and its immediate
approach and receivers. Recover the exact placement transforms, scaled hull
faces and relative spline clock (direction, reversal and dwell) for both rows. Bind
the baked triangles around that pair, including the known blockers
`48516`, `53848`, `53838`, `54897` and `54898`, and identify the first real
takeoff surface, the lower and upper deck support faces, and the receiving
ledge or wall-jump faces by placement or triangle ID and standing pose.
Check the earliest candidate exposed interval before the known obstruction:
ordinary 20 Hz jump from supported ground, stable ride, timed lower-to-upper
transfer if the geometry establishes one, and swept exit to a clear supported
settle. Include both mover poses during any transfer and use the exact
Original profile with native shapes still present. Record the successful input
and phase interval with clearance margins, or the first blocking face and
phase if a stage fails. The fitting pass needs only local geometry and derived
witnesses; cable-0 continuity is a separate check.

[kerwan-mover]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/kerwan_mover.rs#L78-L152
[kerwan-rider]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/physics.rs#L1048-L1059
[kerwan-course]: https://gamefaqs.gamespot.com/ps2/561107-ratchet-and-clank/faqs/20714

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

The separate wall stages (`kerwanWallCompatibility`, `kerwanOriginalLowerWall`,
and `kerwanOriginalLowerWallCreative`) are unavailable from a clean checkout.
They require the private P170 wall overlay. A migrated overlay must provide
`com/github/giannigr/racmc/gameplay/traversal/walljump/KerwanLowerWallGameTests.java`
under the source root supplied by `-Pp173Overlay`.
