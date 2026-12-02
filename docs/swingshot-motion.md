# Swingshot movement (#72)

Take the **Swingshot** (`racmc:swingshot`) from the RaC Creative tab. It uses no
ammo and can be used in Survival. Aim at a native Versa-Target and hold your
configured **Use Item** button. One hold fires at most one hook; release before
the next shot. A Pull target reels you in and brakes as you
approach; a Swing target lets you move on its rope. Hold movement keys to pump the
swing, release Use during the forward rise to carry that motion, then aim and
hold again to chain. See the [standalone test course](swingshot-test-course.md).

## Retail rules and the Minecraft host

- One source unit maps to one block on this course. The anchor is the exact
  center of a native target block (the counterpart of the original Moby origin).
  The server queries loaded placements within 30 blocks and uses 30 for Pull
  and 16 for Swing. Pull requires at least four horizontal blocks and a ±30°
  yaw cone without an ordinary pitch limit. Swing uses ±45° yaw/pitch, widened
  to ±70° yaw and ±65° pitch in a post-swing fall, and does not admit a player
  more than three blocks above the target. Feet determine reach, native view
  determines angles, and distance × (1 + yaw error in radians) ranks the
  candidates. The best of each kind gets the feet + 0.5 collision ray; a blocked
  winner does not fall back within its kind. The lower usable score wins, with
  ties going to Pull. The client draw-visibility penalty is omitted.
- Timing uses three source-60 steps per Minecraft tick. Rates in seconds are
  shared across the checked NTSC-U/PAL revisions; the client disc never chooses
  server gameplay. Hook travel uses Pull 24 units/s (48 when launched more than
  two blocks above support) or Swing in five source steps while the gadget has
  been in hand less than 30 source steps, seven otherwise. Visible boundaries
  round up to Minecraft ticks: Pull settles for two ticks after contact, Swing
  for at least one, with powered Swing starting at least four ticks after fire
  and the source 40-step lockout rounded to 14 ticks. Initial hook travel and
  unpowered latch use native player travel.
- Pull accelerates toward 27 units/s at 80 units/s². At the positive braking
  root for a 1.9-unit radial standoff, it switches to 42 units/s² braking.
  The late vertical approach uses the source `29 × dt² × max(0, 30 − ETA)`
  term. It ends inside the standoff tolerance or below 4 units/s while braking;
  Pull handoff preserves collision-resolved direction up to the source 7 units/s.
  The direction is radial from native feet, without the retail hero hand offset.
- Swing starts at the entry radius, springs toward 7 units with .025 stiffness,
  .33 damping and a limit of 11 units/s, and uses gravity 40 units/s² (plus
  57 during the first rise), air drag, a 14 units/s initial kick and a nominal
  22 units/s speed cap. The rope can shorten or constrain the native body but
  cannot push it outward while slack. Release keeps collision-resolved
  momentum, and normal native travel resumes. A valid release retracts the hook
  at 80 units/s without pulling or emitting a sound. A newer fire replaces it.

These are native-host adaptations of the PAL
[OpenRAC item input](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/hero_wrench_and_grapple.c)
and the NTSC [ReRAC Swingshot behavioral trace](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/swingshot.rs)
cross-checked against both supported retail editions. The standalone feature
does not recreate look stance, grind-rail, level-script overrides or retail
frame-exact trajectories.

## Authority and presentation seam

The server pins the original target placement identity, validates cable and
swept body against loaded native terrain, and retires it if an obstruction or
replacement invalidates that placement. Clients send native Use and a short
held-input lease with digital direction; there are no client body, hook, target
or collision coordinates. While the server moves the body it substitutes its
actual position in native movement packets and still accepts ordinary view
rotation. Compatible native fall processing remains active. Hand or context
loss, starvation, incompatible travel, death, teleport, dimension and logout
retire the action.

`SwingshotView.latest(Player)` returns a fresh tracked `SwingshotFrame`
or no view. `FIRE`, `LATCH`, `PULL`, `SWING` and `RETRACT` carry the accepted
world hook and fallback hand points. Only original launch, contact and powered
Pull edges can carry `cue=true`. A late tracker gets the current presentation
without an edge. `RESET` clears the view. Retraction has no cue or movement
authority. The server requires no original media.
