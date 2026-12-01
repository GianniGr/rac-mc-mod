# Tesla Claw

Hold **Use Item** with the Tesla Claw in the main hand. The server owns the
warm-up, ammo, aim and electric contact. An early or empty press requests the
original dud cue once. Keeping the key held can start the beam once the claw is
ready and has ammo. Release, holster, death, disconnect or a dimension change
ends contact. The last round still gets its admitted contact; an empty reserve
ends the beam on the next update. Creative does not spend ammo.

The original item is **19**. Both verified retail discs start selling it on
Oltanis for **40,000 bolts** (**30,000** with the Persuader), grant an initial
**120** rounds against a **240** cap, and price ammo at **1** bolt in Gadgetron
or **10** in the PDA. A normal pickup supplies **20** rounds. The integrated
Minecraft catalog owns availability, quote validation, pickup, and cap handling;
the claw itself counts only its dedicated ammo, offhand then main inventory.

## Contact and clock

- Both retail Novalis update functions call the regional count scaler with
  **16** for item warm-up and **10** for the active ammo timer. Minecraft uses
  canonical 60 Hz counts at three per 20 Hz server tick. The equip warm-up
  therefore admits firing at six ticks; the active interval carries the
  remainder instead of rounding every round to four ticks. The paid interval
  and hit guard survive release and slot cycling in the same world.
- The free beam grows from **0.8** toward **12** blocks. Original units are
  interpreted as blocks for targeting. The server uses the player's view and
  a separate handed world muzzle, with a **15**-block search, **32°** view cone,
  and at most **20** blocks of retained reach. It checks sight from the eye
  and muzzle, and clears immediately when the target is no longer valid.
  Players require a direct server aim and normal PvP/team admission; mobs
  can be assisted. No client camera state enters these decisions.
- Only one creature is locked. Other creatures along the line do not receive
  contact damage. The base target guard advances with the ammo timer and
  admits another native hit after five paid wakes. The original also has a
  target-record quick branch and a conditional timeout for a lost target;
  Minecraft has no matching target records and drops invalid targets immediately.
  An admitted target hit is **15 HP** before native mitigation (`2 × 5 × 1.5`).
- Terrain and falling RaC crates can stop the ray; only ordinary registered
  RaC crates can receive the protected grounded/airborne hit on a paid wake.
  A protection veto still blocks the beam. The contact does not create an
  explosion, light a fuse, spread fire, or sweep nearby terrain or entities.

## Original local media

Both verified discs resolve class **177** as the held and vendor weapon,
class **213** as both pickup and vendor ammo hologram, and **60019** as the
five-frame 32×32 icon. Item and beam art are decoded in memory from the client's
verified media. The held renderer uses the original normal geometry and a
Minecraft hand fit; the original chrome pass is not submitted by that renderer.
The beam uses original Novalis FX slots **14**, **16**, and **11** on
client-drawn arcs and a claw glow. Shape and placement are Minecraft
approximations of the original 20-point chain and its secondary strips.

### Standalone item display and source icons

Inventory, Creative and hotbar slots render the original class-177 idle 3D mesh
in a grip-up, three-quarter view. It uses the same slot-fitting routine as the
Pyrocitor. This affects the slot display; held views keep their own fits.
Gadgetron still uses the original weapon-offer tile (frame 0) and ammo-offer
tile (frame 2); the PDA uses the ammo-offer tile.

The Novalis item-19 definition points to **60019** at `+0x38` on both discs.
The [PAL weapon HUD](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/weapon_hud_and_counters.c#L2282-L2323)
and [NTSC weapon HUD](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hud.rs#L1464-L1486)
draw **frame 3** as the equipped weapon emblem, separately from the panel
background and ammo digits.

| Frame | HUD palette / image page | Original use or measured distinction |
|---|---|---|
| 0 | 5 / 38 | Opaque blue-backed base tile in owned Weapons, Quick Select and weapon offers |
| 1 | 6 / 121 | Opaque lighter tile; no standalone role established |
| 2 | 7 / 39 | Opaque ammo-offer tile |
| 3 | 8 / 40 | Active weapon emblem; dark shading, cool accents and a transparent surround |
| 4 | 9 / 122 | Opaque gold-upgrade tile in Weapons and Quick Select |

The [owned Weapons list](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/pause/pages.rs#L631-L646),
[Quick Select](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/quick_select.rs#L648-L669)
and [vendor strip](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/vendor.rs#L906-L920)
establish the other selection contexts. Both retail decodes have the same
frame-3 ARGB SHA-256, `0b253aa3bff05e263aa3d0580235f9b60947b0181087bdad3b5c0edc7ab1b414`,
with 375 fully transparent, 100 partially transparent and 549 opaque pixels.

### Held views and beam join

The accepted #61 Devastator poses (`506df2a`, final `468bab8`) provide the
separate hand-camera and palm placement, and the world-projected emitter
precedent. Class 177 has its own grip and proportions. Its held Z extent is
1.094 source units and attachment list 0 ends at joint 10, centered at
`(0.053892, 0.000010, 1.030163)` near the forward edge of the claw. The
[original Tesla update](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/tesla.rs#L14-L21)
identifies that list as the claw origin. The upright grip is +X up, +Z
forward. The `.62` world-palm scale yields a claw about `.64` blocks long on
a default `.9375` player model. The idle item follows the body with a slight
downward tilt; firing raises the hand and aligns the claw with resolved aim.

First person frames the emitter at `(±.36, −.36)` in normalized screen
coordinates before native camera bob and look lag. The model turns slightly
inward to show the claw head. The fit adapts to focal length and aspect,
allowing the grip to crop at the outside or bottom. Third person uses the
rendered hand's joint in that frame. First person lifts the projected emitter
to the accepted muzzle depth. The depth-tested early strip converges to the
accepted beam over at most **1.4 blocks**, with the original contact endpoint.
The join falls back to the accepted strip if the hand is hidden, the ray is
too short or too far from the emitter, or terrain or a falling crate obstructs
the join. The server and attached audio still use their original accepted
positions.

Live item-slot fit remains pending: check that the idle 3D mesh is visible and
unclipped in inventory, Creative and hotbar slots, and confirm the Gadgetron
weapon and ammo tiles and the PDA ammo tile. Compare
both physical hands at narrow and wide FOV, with bob and during take-out, and
check the two third-person cameras and a nearby observer while idle, moving,
crouching and firing level or at steep pitch. Check emitter continuity in
open space and fallback against a close wall or falling crate; recheck nearest
contact, release and the last paid round. Headless checks on both discs cover
the slot geometry and source icons. GPU appearance and camera feel still need
in-game checks.

### Audio

| Class 177 slot | Novalis cue | Use |
|---|---:|---|
| 0 | 120 | Early or empty press |
| 1 | 121 | Acquired lock |
| 2 | 122 | Draw, sequence 0 at key time 8/16 |
| 3 | 123 | Draw, sequence 0 at key time 114/16 |
| 4 | 124 | Held hum, waveform loop `[28, 16548)` samples |

Draw audio is owner-local. The ten-keys-per-second sequence places the
crossings at 0.05 and 0.7125 seconds; the server schedules them on the first
and fifteenth ticks after equip. The lock cue belongs to acquisition, not damage. Beam snapshots reach
tracking clients (and the shooter), who own a bounded spatial voice while the
beam remains active. Release stops that voice without another cue. Missing
media leaves gameplay intact and does not substitute other weapon audio.

### Evidence and verification

- [OpenRAC PAL update and beam initialization](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L2774-L3087)
  and [chain builder](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/walloper_and_beam_effects.c).
- [ReRAC Novalis update, target and hit paths](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/tesla.rs)
  and [draw pass](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-engine/src/tesla_render.rs).
- In-place, full-image-verified NTSC-U v1.00 and PAL v2.00 reads confirmed the
  boot economy rows, Novalis item/vendor rows, class geometry, class-sound
  definitions, cue programs and wave loop metadata. The update sites were
  read at Novalis VAs `0x2ce448` (NTSC-U) and `0x2cf668` (PAL); both call the
  count scaler at update offsets `+0x198` and `+0x6f4` with 10 and 16.
  No game bytes or private media paths are part of the mod.
- The Java 21 headless tests exercise the warm-up, ammo remainder, guard,
  wire bounds and real-disc decode. Live first- and third-person visuals,
  audible playback, combat/contact integration and two-player behavior require
  integrated runtime verification.
