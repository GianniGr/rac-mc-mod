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
