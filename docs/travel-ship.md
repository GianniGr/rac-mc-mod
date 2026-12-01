# Travel Ship gameplay (#13)

Single-seat atmospheric vehicle for the Overworld. The gameplay branch uses a temporary
Minecraft cuboid hull. Class 531 presentation is separate; no game disc extraction or
retail animation is part of this branch. The normal client ISO policy is unchanged.

## Test in a fresh world

Use Minecraft Java 1.21.1, NeoForge 21.1.265, Java 21, and the same build on client and
server. Use a disposable Overworld and the existing legal-media setup normally required by
the mod. Don't use an owner's existing world for this checklist.

1. Find **Travel Ship (Creative Placement)** in the mod's Creative tab. Right-click the top
   of a solid block at the center of a dry, open pad with at least 7×7 clear space and room
   above. Placement refuses other modes/dimensions, unsupported or obstructed placements,
   and craft or living entities in the placement space. There is no recipe, drop, spawn or
   Survival acquisition policy yet.
2. Right-click the hull to board. The access phases are server-owned; a second player can
   observe but cannot board until the seat is empty. **Space** lifts from the pad. Once the
   hull clears the ground, press **W** to engage forward cruise; releasing W keeps cruise
   engaged. **S** takes precedence over W and brakes to a hover. After braking, losing focus,
   changing seats or hitting a flight guard, release W and press it again to resume.
3. Tap your configured **Sprint** key (**Left Ctrl** by default) to toggle forward boost
   during airborne cruise. Releasing Sprint leaves boost on; tap again to turn it off and
   ease back to cruise speed. Braking, descending with Sneak, landing, a flight guard or
   interrupted controls turn boost off. Resuming with W requires a separate fresh boost
   press to boost again. Sprint alone cannot start cruise or lift the ship. The Boost HUD
   label and audio reflect delivered motion. Current playtest tuning:

   | Movement (20 TPS) | Target or bound |
   |---|---:|
   | Cruise | 8 blocks/s (0.40/tick) |
   | Forward boost at level pitch | 30 blocks/s (1.50/tick) |
   | Climb | 3.6 blocks/s (0.18/tick) |
   | Descend | 2.8 blocks/s (0.14/tick) |
   | Airborne A/D yaw | 70°/s (3.5°/tick) |
   | Mouse steering | Up to 6° per axis per control frame |
   | Visible nose pitch | 7° nose-up or nose-down |

4. On the pad, mouse look is native and the hull does not turn, including on the first Space
   step that lifts it off. Once airborne, mouse X steers the hull; **A/D** yaw when there is
   no horizontal mouse turn on that server tick. After engaging W, mouse Y pitches the hull
   and aims cruise or boost up/down, using Minecraft's sensitivity and inversion. At full
   mouse pitch, cruise can reach **3.6 blocks/s up** or **2.8 blocks/s down** after ramp-up,
   with roughly **7.13 blocks/s** of horizontal speed. The motion uses a ±27° projection
   before the vertical speed caps; the visible nose stays within ±7° to keep the existing
   cockpit and camera envelope. A pitched stationary hover does not climb or dive.
   Space/Sneak override pitch-driven vertical travel.
   Hold **Ship Free Look** (**Left Alt** by default; rebind under **Travel Ship** in Controls)
   to move the camera without steering either axis. Release it to resume steering from
   the same view angle, without recentering or replaying queued movement. F5 still changes
   the vanilla view.
5. Hold **Sneak** (**Left Shift** by default) to descend. It ends forward propulsion,
   including when Sneak and Sprint share a binding. Once low over terrain, the hull stops
   horizontal movement. Holding Sneak through landing keeps you seated; once stopped and
   supported, release and press Sneak again for a checked exit. If exit is blocked, clear a
   side and retry. Both Sneak and Sprint use their physical binding even in Toggle mode,
   with native on-foot behavior.
6. Independently verify the controls and presentation with two clients on the same build:
   - Board holding W/Sprint/Sneak, then lift. Check that only Space lifts and W needs a
     fresh press when clear. Release W during cruise; tap Sprint on and off, and check
     that release keeps boost on. Test W+S, the descent chord, focus loss, low terrain,
     a wall, a ceiling, and an unloaded border. Resume W while holding Sprint and check
     that boost needs a fresh tap.
   - Move both mouse axes and press A/D while grounded and during liftoff; verify the
     hull stays pointed in the same direction until airborne input arrives. In cruise
     and boost, pitch up/down, then test stationary hover, Space/Sneak priority and
     low-terrain/ceiling guards. Compare low/high frame rates, standard/inverted mouse,
     F5 and remapped Free Look. Check focus/menu and Free Look for queued turns or camera jumps.
   - From pilot and near/far observer views, check hull banking and tracker motion against
     the upright collision envelope and rider eye. Check that the base engine survives
     boost edges, boost audio stops on the second press or guard, and late trackers hear only
     current loops. Verify that each eligible tracker hears a single liftoff and touchdown.
   - Hold Sneak through touchdown, try a blocked exit, then exit with a fresh Sneak press.
     Rejoin after disconnect and check that the ship is empty and does not restore thrust.

## Persistence and safety

The entity uses normal chunk storage for identity, position and yaw. Unload/restart clears
momentum, active player input, seat authority, pending access, and cruise; a restored hull
never auto-boards a reconnecting player. It cannot be normally boarded while parked in the air.
Player saves do not duplicate the hull as a `RootVehicle`. If the pilot disconnects, or a save
occurs while occupied, the server tries a checked nearby exit or an earlier berth (within
24 horizontal and 64 vertical blocks, only if already loaded and still safe). A forced
detach with no valid berth leaves the player where they are with normal Minecraft hazards,
including falling. An airborne empty hull holds its last position.

Collision uses an upright 1.8×2.45 block envelope including the seat and a one-block loaded
collision halo for each swept motion. No ship chunk tickets, world generation, blocks
broken or placed by flight, portal travel, combat or additional seats are implemented.
`travel-ship-4` control frames carry craft ID, seat session, sequence, ground token,
button flags, signed mouse yaw/pitch deltas (hundredths of a degree per axis, ±600,
zero if absent), and a client control epoch to invalidate stale focus/menu inputs.
The server owns boost; it accepts a press only after an accepted release in the same
seat and control epoch and consumes the edge once. Pitch does not carry between seats.
The server admits at most one valid frame each tick, only from the current live pilot.
Duplicate or out-of-order frames are rejected, and a skipped frame cannot create an exit
edge. Mouse intent is consumed once. At input age five ticks, thrust ends and velocity
eases to neutral. Focus loss and menus clear queued mouse movement and disarm cruise/exit
locally even if no neutral frame is sent. Flight cannot propel forward within 0.85 blocks
of solid terrain under the current or next swept footprint; that guard also ends cruise.
Grounded steering is discarded. Touchdown clears the bank and pitch targets; the hull's
yaw stays fixed on the ground.

## Class 531 presentation interface

`Rac1TravelShip.accessSnapshot()` returns a read-only `AccessSnapshot`: `phase` (`PARKED`,
`BOARDING`, `PILOTING`, `EXITING`), `startTick` (server level game time), `serial` (increasing
per live entity), and `boardingLocal`, `seatLocal`, `exitLocal`. Anchors are in Minecraft
blocks, relative to the ship at yaw zero (+X east, +Y up, +Z bow); use `localToWorld` for
current world coordinates or apply the renderer's yaw once. `seatLocal` is always present;
boarding/exit anchors exist only for their phases. Vanilla passenger tracking is the rider
identity source. Eight server ticks are reserved for each ordinary access phase in this
gameplay revision. The view can seed late tracking from the replicated start/serial; authored
animation, canopy geometry, and Steve presentation must not change the server's mount,
input, collision, or dismount timing.

`seatLocal` is the same feet anchor used by native rider positioning and hence the real
player view. Do not compensate for a hull scale change with a render-only seat offset.
`ShipCockpitProfile.CURRENT` holds the shared source scale, seat, sill, and collision/placement
dimensions. Boarding checks the standing player capsule at every possible yaw; the
server-selected exit is computed outside the actual hull and revalidated, not scaled from
a visual anchor. Use `seatLocal` for the third-person body, `sillLocal` for the access join,
and the vanilla pilot eye height relative to that same body on each peer. Do not force
rotation to the ship yaw; the renderer can face the seated body along +Z while preserving look.

P46's `4686d4a` handoff supplies baseline bounds, not a chosen class 531 cockpit fit.
The profile therefore retains `.20` scale, `(0,.54,0)` seat, `(0,.65,.20)` sill and the
`1.8×2.45` envelope. An integration candidate needs the smallest confirmed source scale,
seat/sill and outer bounds in block units, the minimum floor/roof/side clearance and
tolerance at the classic/slim head/eye, arms and leg stations (including outer layers),
and a closed-canopy/ingress/egress check. Vanilla physical capsule checks do not certify
visual clearance. Do not use the `.225` envelope comparison as a cockpit fit.

### Engine effects contract

- `Rac1TravelShip.engineState()` is the current replicated `ShipEngineState`:
  `UNVERIFIED`, `SUPPORTED`, `AIRBORNE`, or `APPROACH`. Only `APPROACH` permits
  pre-contact exhaust, and only if presentation has the verified source material and
  anchors. Do not use `PILOTING`, `groundSerial()`, the Boost flag or client positions to
  infer takeoff, landing, or approach. `UNVERIFIED` includes parked/unoccupied and
  invalidated sweeps; it does not authorize any engine transition effect.
- `Rac1TravelShip.engineBeat()` is a short-lived client admission sample (`null` if absent).
  Its `ShipEngineBeat` contains `kind` (`LIFTOFF` or `TOUCHDOWN`), entity ID and UUID,
  increasing `serial` for the live entity, and `serverTick` (level game time).
  Sample it every presentation frame and start a beat at most once per live entity
  and serial. The getter keeps the accepted beat for at most two client entity ticks;
  any verified effect's own clock is separate. An unavailable material can skip a beat;
  do not wait and replay it when imports become ready. Do not require the state and packet
  to arrive simultaneously.
- The server sends beats only to **current trackers**. A late/retracking observer gets
  only the current state, never a `LIFTOFF`/`TOUCHDOWN` payload from pairing or saves.
  Receipt rejects a mismatched live entity and older/repeated serials. Detach,
  invalidation, reload, or entity removal clears the applicable visual sample.
- `LIFTOFF` is real upward travel away from verified central block contact;
  `TOUCHDOWN` is real downward travel onto verified central block contact. A wall,
  ceiling, entity, near floor, unknown chunk, or unsafe contact is not proof.
  `APPROACH` requires current unclipped descent followed by predicted safe block
  contact within at most **eight physics steps** using the current controls and
  the same collision envelope. Any unsafe/missing swept chunk, lateral blockage,
  or unresolved support fails closed. The lookahead is read-only: it neither
  moves the ship nor requests chunk tickets. It is a presentation proof window,
  not a new scene duration or a promise if the pilot changes inputs.
- `Rac1TravelShip.engineThrust()` replicates delivered rear thrust: `OFF`, `NORMAL`
  or `BOOST`. Boost requires an active server toggle, forward propulsion, verified flight,
  and unclipped movement toward the bow. Brake, descent, guards and stale input clear it.
  The renderer combines smoothed server pitch with visual bank around the cockpit.
  The hull, attached effects and rear-camera framing share that pose; the collision
  envelope, seat and rider-eye position remain upright.
- Flight controls and sounds are a **Minecraft adaptation** inspired by RaC1 fighter
  cruise, pitch-directed travel and separate engine/boost layers. [OpenRAC's Gemlik
  fighter][gemlik-flight] and [ReRAC's Pokitaru jet][pokitaru-flight] use stick-driven
  pitch for travel and pose, with held boost. Class 531 uses scripted travel. The pitch
  gain and tap-to-toggle boost here are Minecraft controls. Each tracking client maintains one
  positional vanilla minecart engine per piloted airborne or approaching ship, plus a
  separate vanilla elytra wind layer only while `BOOST` is delivered. Stopping boost leaves
  the base engine running until touchdown or invalidated flight. Contact sounds are
  current-tracker-only fire charge and piston cues. No retail class-531, fighter, or
  cinematic audio is used.

[gemlik-flight]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/l13_gemlik/turrets_and_fighter_jet.c#L2530-L2657
[pokitaru-flight]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/pokitaru_jet.rs#L477-L554

### Ratio-cockpit access contract (proportional retest)

The measured profile is enabled in the isolated retest: `k=1.331490788`, body
seat `(0,1.30,2.12)`, eye Y `2.92` for the normal standing eye offset,
sill `(0,4.15,2.12)`, outer envelope `10.40×4.05`. NTSC uses the
in-memory local cut and verified glass; PAL retains its no-glass
fallback. Cushion and pedals are mod-authored on both. Use the same
artifact/profile on both peers; `-Dracmc.shipLegacyProfile=true` is
the isolated regression escape hatch, not a live toggle.

For Creative placement, stand outside the planned footprint and click the near
edge of a flat pad. The ship center goes five blocks inward along the dominant
horizontal direction from builder to click. Both blocks must support placement;
the full loaded footprint must be free of obstructions, hazards and overlap.
Reserve clear space above the roof for access as well as for the parked hull.

- `Rac1TravelShip.accessPath()` is optional replicated state. During routed
  `BOARDING` or `EXITING`, sample `ShipAccessPath.waypoints()` (ship-local
  feet), `startTick()`, `serial()`, `rollback()` and `durationTicks()`.
  `accessPathProgress()` is the last server-checked elapsed tick. The
  native rider uses `path.sample(progress)` in the ship frame on both
  peers, never the local clock to predict an unchecked step. Draw the
  body at the vanilla interpolated rider feet (no second translation);
  use the itinerary and confirmed progress for limb posing and joins.
  Each of the three normal legs lasts **8 server ticks (24 total)**:
  rise outside, cross above roof, descend to seat; reverse for exit.
  The access snapshot's phase clock and serial match the itinerary.
  Start/end support and model posing are not substitutes for the actual
  per-leg waypoint. On rollback there are one to three reverse-prefix
  legs under a new serial, not a jump or the rest of the old clip.
- Boarding starts at the player's real supported stand; no mounting snap to
  the seat. The native rider and first-person view follow the server path
  with free look. The ship cannot fly during access. Both load and collision
  checks use the entire asserted standing capsule per leg, including other
  living occupants; the outside endpoint must be loaded, dry, supported,
  unoccupied and outside the actual hull. The hull itself must be supported
  and stationary. All are rechecked during movement and at completion.
- On ordinary obstruction the traversed clear prefix is reversed, to safe
  ground on failed boarding or back to the seat on failed exit. If both
  directions become obstructed, forced recovery tries a currently validated
  outside berth; with no safe loaded endpoint it does not invent a teleport
  or force a chunk and ordinary Minecraft hazards still apply. Seat/path
  state is cleared on detach, logout/removal or reload; no route is saved.

Offline gates cover classic/slim model vertices at the supports, actual NTSC
triangles, native placement and access, and boosted boundary rejection. They
do not establish visual acceptance: observe pad contact, free look,
pilot/observer alignment during access and rollback, and near/far boosted
movement in the owner-coordinated retest.

### On-foot hull and cockpit-side interaction

The refit has separate collision shapes. The **10.40 × 4.05** yaw-safe box
still handles the ship's terrain sweep, tracker and vanilla pick broad phase.
An on-foot player instead collides with a yaw-rotated approximation bounded
by P46's measured exterior (X `±2.883597`, Z `−4.278368..5.006094`, Y
`0..3.994919`). At non-cardinal yaw it uses 0.20-block strips. This is a
conservative oriented hull, not a per-triangle mesh: fine nose/wing cutouts
are not represented yet, but the empty corners of the terrain square are
not walls. A moving ship also stops for an unrelated player in its swept
pedestrian footprint; terrain checks and chunk guards remain in force.

Stand beside the shared seat station and face/aim across the cockpit side.
The server uses the player's current eyes, look, native reach and a loaded
block ray, not a client-supplied hit point. Both the outside standing point
and overhead legs still require solid support/clearance where applicable.
Exit tries the boarding side first (or the measured captain side, source +X),
then the other side and verified existing
outer stands if needed. Only the ship's own rider and that pilot's scoped
server access-route check ignore its pedestrian shape; neither exemption
applies to another player or another hull.

Ship Presentation `256eea5` identifies the captain-side original pan, but its
trial body at `(0.60,1.23,2.12)` failed the sightline, free-look and access
checks. The authored pads/pedals and shared `seatLocal` are unchanged. Do not
move the authoritative seat into the unverified chair geometry.

In Creative, an empty main-hand punch removes an unoccupied ship without
drops. Aim at the hull, not an empty corner of the flight sweep; the server
checks reach and blocks in the way. A pilot aboard or transferring through
the access route prevents removal. Survival behavior is unchanged.

## Turbo interpolation retest (baseline `4686d4a`)

Minecraft's tracker sends relative position deltas (also occasional full coordinates).
The ship has no native controlling passenger: the pilot and observers both consume
server tracker targets, and the pilot does not send native vehicle transforms. A finite
`MoveVehicle` sent by a mounted test player did not move the hull or produce a correction.
The legacy presentation compared a new server target against the interpolated client
position and snapped above two blocks. At constant 1.50 blocks/tick this produces
alternating 0.75 and 2.25 block client steps. The sim follows native client tick order:
the snap moves the hull before pre-tick history is captured; the rider's earlier
position still anchors the camera at that frame's start. At half tick the resulting
longitudinal hull-to-rider error is 1.125 blocks in the replay. This is a verified
mechanism, not a recording of the owner's rendering.

The fix keeps two-tick smoothing on successive tracker targets; a warp is detected
from **target-to-target** displacement outside the native relative range, applied on
the client tick with hull and rider history rebased together. No movement is predicted,
including during packet stalls, and server motion/collision/Turbo caps are unchanged.
P46 hull, glasses, and pose transforms continue to sample the same ship partial-tick
pose. No rendering change is required to consume the corrected position.

For an owner retest, use the same new build on both peers. Optional JVM argument
`-Dracmc.shipMotionTrace=true` logs at most 1,800 `[ship-motion]` rows per process to
the normal local log. It records server requested/resolved movement and guard stops,
decoded vanilla tracker targets on the clients (the common entry of relative/full
packets), tick samples, and render-stage ship/rider/camera positions. Render samples
are labelled pilot or near (camera within 16 blocks) / far observer. Match rows by
ship UUID and tick; an observer's distance may change during a pass. Compare straight
boost, a powered turn, brake, a wall stop and a preloaded-border approach. Check
first/third person and a second client outside the immediate camera range but still
tracking. The trace does not send new gameplay packets or touch saves. JUnit replays
near steady and far-burst delivery; the native fixture logs relative packet types
and authority/brake/boundary assertions. Neither executes a real client renderer.

## Headless checks

```powershell
.\gradlew.bat test --offline --tests 'com.github.giannigr.racmc.ship.*' --tests 'com.github.giannigr.racmc.client.ship.*'
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/ship.init.gradle runGameTestServer --console=plain
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/ship.init.gradle -PshipRatioGameTest runGameTestServer --console=plain
```

The fixture writes only under `build/ship-gametest`. It exercises actual server entities,
native clientbound seat packets, collision and entity-region storage using local packet
sinks. It does not replace a live two-client input, HUD, presentation, or latency playtest.

For a real two-process dedicated restart, use a new case name and place the normal
`eula.txt` in `build/ship-gametest/<case>/`. Run the same command twice, with `write` and then
`read`; the disposable server uses loopback and stops automatically after each phase.

```powershell
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/ship.init.gradle -PshipDedicatedCase=restart-check -PshipDedicatedStage=write runServer
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/ship.init.gradle -PshipDedicatedCase=restart-check -PshipDedicatedStage=read runServer
```
