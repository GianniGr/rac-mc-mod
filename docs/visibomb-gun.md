# Visibomb Gun

The base weapon is `racmc:visibomb_gun` (**Visibomb Gun**, one per stack).
It takes `racmc:visibomb_ammo` (**Visibomb Ammo**, stacks of 64). Press **Use Item**
with the weapon in the main hand while standing on solid ground. Once the missile
view opens, steer with the mouse, hold Jump to boost, press
Use Item again after one second to detonate, or press Sneak to cancel. Release
the initial Use press before trying to detonate. Creative does not spend ammo.

## Retail and commerce

| Property | NTSC-U v1.00 and PAL v2.00 |
|---|---:|
| Retail item / original stock unlock | 13 / Orxon (level 10) |
| Gadgetron weapon / original Persuader price | 15,000 / 10,000 bolts |
| Gadgetron / PDA refill per round | 100 / 200 bolts |
| Ordinary pickup / reserve cap / first fill | 1 / 20 / 10 |

The Minecraft catalog offers pre-Orxon Gadgetron **preview availability** at
15,000. It does not add planetary progression or a Persuader service. The PDA
remains an owned-weapon refill only. Item 13 is eligible for ordinary Gadgetron
ammo crates: the original authored class-511 crate selector 8 maps to item `0xd`,
and its generic/repeated branch admits owned ammo items with room, using the
vendor ammo list. The Minecraft generic crate adaptation chooses from the
eligible locally owned stock and emits one pickup, containing one round for
this weapon, using the existing crate reward flow. The Minecraft shop wire
offer is **10**, separate from the retail item number.

## Flight and camera

- The native main-hand Use press starts a paid launch. The server verifies the
  player, exact hand stack, selected slot, level, mode, native camera and menu
  context, cooldown, and a clear loaded line from eye to muzzle. Survival and
  Adventure take one dedicated round, offhand first. A rejected entity
  admission restores the reservation. A successful launch publishes only
  after payment. A proposed entity is silent and invisible until committed;
  a committed flight stays paid if a later protection or invalidation stops it.
- The server owns the missile's origin, course, collision, damage and life.
  The optional `racmc:visibomb_mouse_control` channel carries the active missile
  UUID, signed yaw and pitch deltas in 1/16° units (`−120…120` per axis), and
  boost, detonate or cancel flags. Both peers must support the new control
  channel to launch; observer frames keep their existing format. Controls are
  scoped to the current player incarnation, level, hand, slot and exact stack.
  Only the first steering sample per server tick applies. Boost moves toward
  1.7 blocks/tick from a 1.2-block/tick cruise, with the existing ramp.
  Steering responds directly up to 7.5° per tick per axis; pitch is limited to
  ±89.9°. There is no client position, target, hit, damage, or elapsed-time input.
- Mouse steering and the faster turn are Minecraft adaptations. OpenRAC's PAL
  update and ReRAC's NTSC trace use a stick eased by 10% per source count with
  a 0.7° turn factor. Here, processed mouse deltas follow Minecraft's sensitivity,
  invert Y, and optional smooth camera. Smoothing history is cleared when input
  switches between the player and missile. Frames accumulate into one sample
  per client tick; only sub-unit motion carries forward. A neutral sample keeps the
  current heading and pitch. Sustained maximum flat turn takes 12 server ticks
  for 90°; the measured steady-speed turn diameters are 18.35 blocks at cruise
  and 25.99 at boost (the launch ramp starts at rest).
- The source 3,000-count maximum and 60-count arming/rearm time map to 1,000
  and 20 server ticks. Minecraft also limits flight to a 48-block launch radius,
  loaded entity-ticking chunks, build height and world border. Missiles are
  ephemeral and do not resume after chunk unload or world load. The source
  authored level corridors and initial floor-following branch do not apply
  to Minecraft terrain; native swept block collision controls contact.
- Solid and admitted living or falling-crate contact trigger one terminal
  burst. A projectile-impact cancellation ends the flight quietly. The
  four-block, occlusion-limited blast uses the original base damage 6,
  scaled to 45 HP before native defenses (`6 × 5 × 1.5`). It excludes the
  owner, allies and non-admitted PvP. Ordinary registered crate contacts
  follow the protected `BreakEvent` and reward path for grounded and falling
  crates. The same candidate geometry applies to red crates, which use their
  own deferred impact fuse. A callback that invalidates the owner, missile,
  target or crate cannot authorize subsequent stale contacts. The blast leaves
  normal blocks, vanilla TNT and Gadgetron vendors alone.
- The owner client only binds a fresh acknowledged Use to a live, owned,
  tracked missile in its local level. Observer frames cannot bind a camera.
  Camera renewals cannot replay START. The view and local piloting inputs
  end on contact, detonation, cancel, expiry, item/slot or player/context
  change, opening a screen, losing focus, losing tracking or invalidating the
  media/resource generation. An eight-tick heartbeat bounds missing STOP,
  and a five-tick arrival window bounds the initial wait for entity tracking.
  Pending views never attach to a replacement entity. The server does not
  change the player's camera, location, dimension or chunk tickets. The
  client suppresses both first-person arms and their held items only while a
  valid lease owns the missile camera. It restores normal mouse look and hand
  rendering when that lease ends, restores the prior camera type when still
  owned, and respects camera changes initiated elsewhere. The original
  post-impact orbit is replaced by immediate restoration.

## Original local presentation

The verified Novalis profile supplies class **163** (held, 1,596 triangles),
**222** (dedicated pickup, 208), **172** (missile, 320), and **179** (rear glow,
216). It also supplies FX **30** for the missile camera static and particle
texture **0** for blast sparks and puffs. The client decodes the chosen
profile in memory under its local media lease. Source media is never sent over
the network. The green fog and scanlines, distance static, and abbreviated
impact visuals adapt the original camera and effects without changing other
clients' fog, resource options or render distance.

Visibomb icon **60013** has four 32×32 frames on both releases. Frame **0** is
the native weapon offer tile, **2** the ammo offer, and **3** the alpha-blended
retail equipped weapon emblem. Inventory, Creative and hotbar slots draw
the original class-163 launcher and class-222 ammo as 3D models. The separate
ammunition-art context in commerce uses the native ammo tile and class 222.

The class-163 held mesh is about 0.723 source units along its +Z bore. It uses
the original draw, rest and fire sequences 0, 1 and 3. The first-person fit
frames the forward rim at `(±.43, −.43)` in normalized screen coordinates
before native bob and lag. The third-person mesh seats its grip at the
animated local palm, with scale `.93` (approximately `.63` blocks long on
the ordinary player). A free support hand can use a two-arm hold. Other
offhand items retain native poses. The short depth-tested appearance join
aligns the visible missile's origin to the drawn forward rim, blending to
the actual trajectory within 1.4 blocks. It falls back to the accepted
origin when it cannot establish a plausible or unoccluded join.

| Novalis class slot | Cue | Event |
|---|---:|---|
| 163:0 | 97 | Empty press |
| 163:1, 163:2 | 98, 99 | Draw sequence 0, source key16 32 and 128 |
| 172:0 | 105 | Spatial missile flight loop, samples `[28, 21784)` |
| 172:1 | 106 | Terminal burst |

The missile loop tracks the currently loaded entity and stops when the entity
leaves. The client does not queue one-shot cues while original media loads.

## Evidence and T44

- OpenRAC PAL `84bd565ff5d079384f1b673ac8e39ea3e06c68b7`:
  [gun update][gun], [launch and teardown][launch], [missile update][missile],
  [weapon HUD frame][hud].
- ReRAC `ae1e3432a0d5e21bd08d3872d3b04afef98be666`: [flight and camera
  trace][trace], [stock initialization][stock], [crate selector][crate],
  [owned ammo selection][pickup], [offer/UI frames][vendor].
- `RealDiscVisibombTest` validates the entire selected retail image, then
  checks the boot and Novalis overlay rows, model profiles, sampled geometry,
  four icon frames, FX definitions, draw events and audio loop. `RealDiscVisibombViewTest`
  uses the same admitted image and projects original indexed triangles at
  60°/70°/90°, 4:3/16:9/21:9, both hands, and draw/fire source keys. It checks
  classic/slim palm placement, camera lift and the short visual convergence.
- Use Corretto 21 and Gradle wrapper
  `--offline --console=plain --max-workers=1 -x downloadAssets test --rerun --tests "*Visibomb*Test"`.
  Run separately with `RACMC_P81_IMAGE` and `RACMC_P81_REVISION` set for
  `NTSC_U_V1_00` and `PAL_V2_00`. The image is read in place only.
  On the integrated catalog, also set `RACMC_P81_WIRING=1` to exercise the
  original Gadgetron preview importer and both independent offer tiles.
- Integrated/disposable headless checks:
  `--offline --no-configuration-cache -x downloadAssets -I src/test/fixtures/visibomb.init.gradle "-PvisibombTestDirectory=<fresh-private-directory>" runGameTestServer`.
  The fixture requires the item, network and entity registration wiring,
  supplies only a synthetic empty structure, and never opens a saved user world.
  Its test players declare registered channels; they do not prove real login
  negotiation or actual client camera restoration.
- On the integrated T44 branch, use two real clients to check simultaneous
  launch and independent steering, return from all three initial camera
  types, idle/moving take-out and firing in both hands and skin widths, muzzle
  continuity, native pickups and commerce, spatial sound and video. Exercise
  death, disconnect, dimension change, context or mode change, focus/screen
  interruption, chunk or render-distance loss, and normal spectator cameras.
  Check combat against cover, protected and falling crates, and PvP-disabled
  players. Headless checks do not establish those live results.

[gun]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L436-L521
[launch]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L1465-L1560
[missile]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L1718-L1887
[hud]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/weapon_hud_and_counters.c#L2282-L2323
[trace]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#L1380-L1493
[stock]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/game_state.md#L150-L155
[crate]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/crate_.rs#L833-L847
[pickup]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/pickup.rs#L253-L296
[vendor]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/vendor.rs#L906-L920
