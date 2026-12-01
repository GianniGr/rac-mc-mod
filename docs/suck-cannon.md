# Suck Cannon

The base weapon is `racmc:suck_cannon`. Its ammunition is the creatures it
captures; the five slots belong to each individual cannon. A new cannon starts
empty in every game mode. The hotbar meter and tooltip show its current load.

## What the original does

The [OpenRAC PAL update][pal-update] and [ReRAC Novalis update][ntsc-update]
identify item **9**, held class **849**, and a five-creature magazine. An empty
cannon waits for its ready state, spins up, and pulls eligible creatures while
Use remains held. A pull entered from empty can fill other slots. Once loaded,
a fresh press fires one stored creature; holding the same press does not
repeat-fire or change from capture to firing. The next loaded shot uses the
first filled slot. The original has a 15-unit pull, a 12° cone (110° within
3 units), and an aim-limited homing shot. A normal shot hits for 2 original HP,
bounces off the floor, then bursts at a wall, after 300 counts, beyond 60
units of the owner, or when moving too slowly. Gold doubles capacity and adds
area damage; this is the base weapon.

RaC1 does not vacuum crates. Its [class reaction and crate trace][reaction]
distinguishes pulling a registered creature, vacuuming certain original
pickups, and a launched creature directly breaking a crate. The source
acquisition is a [placed, free Logging Site reward on Eudora][origin].
Both validated discs have exactly one class-1120 pickup in Eudora's instance
table (zero-based **516**), item 9 has ammo class `-1`, and the ordinary shop
price and ammo fields are zero. Neither retail unlock table names item 9.

## Minecraft controls and protection

- Hold main-hand **Use Item** while empty. After the six-tick empty ready gate
  and four-tick windup, the server can pull a chicken, silverfish, endermite,
  size-one slime, rabbit or bat. This narrow vanilla list is the equivalent of
  class eligibility. Named, mounted, leashed, allied, invulnerable and
  invisible-to-owner mobs are excluded; players, tameables and bosses cannot
  become ammunition. The 12°/110° cones are 3-D Minecraft checks, with direct
  sight from both eye and muzzle. The server bounds incoming time and rejects
  ungeared, switched, dead, disconnected or dimension-changed users.
- A pull targets one creature at a time. Only the server can admit movement
  or swallow. It checks interaction restrictions, the ordinary NeoForge
  attack and incoming-damage vetoes, and rechecks the exact hand stack, target
  and line after callbacks. Swallow removes the original creature before
  appending its type. The magazine stores up to five fixed type values with
  no UUID, inventory, owner, custom name or arbitrary entity data. It persists
  with the item and does not recreate a living mob. Swallow grants no drops,
  bolts or XP. Minecraft leaves the ordinary pickups and bolt systems alone.
- Release and press with a loaded cannon. The loaded ready gate is eight
  ticks, then the firing key is one tick after admission. The shot must join
  the world before a token is spent; a canceled spawn or stale stack does
  not launch an armed round or spend ammo. Creative still spends captures.
  Cooldowns are nine ticks between loaded shots and seven after the last.
  A release during active suction lets an existing pull continue within its
  seven-tick minimum window, but starts no new target. Switching away
  cancels the pull immediately.
- The server uses a handed muzzle, an unobstructed direct eye-ray target or
  a 26° cone for assisted mob targeting, and limits steering to 10° per tick.
  The shot flies at **1.3386 blocks per tick** plus shooter motion, uses native
  projectile impact and attributed damage (**15 HP** before defenses), and
  does not save in-flight shots. It can contact a grounded or falling ordinary
  RaC crate via the protected `BreakEvent` and shared crate reward path.
  Terrain, vendors and explosive crates block a round without receiving
  ordinary crate rewards or a generated blast. This base port does not
  create a terrain explosion or an area hit. Floor rolling, range,
  flight lifetime and launch/impact visuals are Minecraft adaptations.

**Availability for owner decision.** Use an empty, named **Suck Cannon** in the
mod's Creative tab or an operator grant while there is no equivalent of
Eudora's Logging Site mission. No Survival unlock, Gadgetron price, PDA refill,
crate-ammo row, generated world reward or fake Eudora progression is proposed.

## Original local media and held fit

Both validated releases provide the same Novalis class 849: 20 joints,
1,593 vertices, 1,755 triangles, one 128×128 texture, seven sequences and
socket chain `0 → 1 → 2 → 3 → 5 → 6 → 7`. The idle mouth joint is at
`(−0.000752, −0.029977, 0.824152)` in converted axes. Its forward basis
is the joint's first column, aligned with model `+Z`; the indexed front lip
reaches `Z=0.965494`. The visible socket advances `0.141342` units from the
idle joint and scales with the animation. Both discs specify Ratchet stance
sequence **51** and two arms; grip joint 56 places `+X` up and `+Z` forward.
Minecraft keeps `+X` upright and uses an independent compact palm scale and
hand-camera placement, retaining bob/look lag, support-arm availability and
the exact rendered socket. At an obstructed join the effect falls back to the
server segment. The original meshes are loaded under the selected verified
media lease. The renderer submits normal geometry.

The source uses a [separate tank meter][tank] for the held count. The generic
weapon HUD's frame-3 rule does not apply: for icon **60009** both discs decode
frame 3 to the same opaque placeholder as frames 1 and 2. **Frame 0** is the
retail base owned/Quick Select tile. Inventory, Creative and hotbar slots draw
the original weapon in its 3D idle pose, independently of the Minecraft load
bar. The gold tile (frame 4) and tank art are not used.

The client uses source [FX slot 21][vortex] for the additive ten-ring vortex
and particle definitions 23 and 18 (both texture 0) for in-flow smoke and
the creature trail. The curved join, brightness, and terminal puff are
Minecraft render adaptations; the full original particle burst and the
first-person red/green aiming overlay are not reproduced. Shot models use
the captured Minecraft creature's appearance at reduced size. The client
uses the original cue programs; audio and art are never sent by the server.

| Class slot | Cue / grain | Event |
|---|---|---|
| 4, 0, 3 | 251 / 537, 247 / 533, 250 / 536 | Draw sequence 0, authored times 48, 144, 256 (key/16) |
| 2 | 249 / 535 | Suction, intro then loop samples `[84, 12208)` |
| 5 | 252 / 538 | Swallow |
| 1 | 248 / 534 | Fire sequence 5, authored time 32 (key/16) |

Both discs give a 30 Hz class-animation key rate. Draw cue offsets are 2, 6
and 11 Minecraft ticks after take-out; the firing cue is 2 ticks after
the accepted launch. The headless projection matrix tested both hands
at 60°/70°/90° for 4:3, 16:9 and 21:9: the idle shell covers **5.58–9.86%**
of the viewport, with the reticle clear for the measured action samples.
The standing third-person palm fit is about **0.643 blocks** long; the
matrix checks both arm sizes and ±60° aim without moving the wrist origin.

## Integration seams

- `SuckCannonItem(Properties, Supplier<DataComponentType<SuckCannonMagazine>>,
  Supplier<EntityType<SuckCannonShot>>)` uses lazy registry dependencies.
  Register a persistent and network-synchronized `suck_cannon_magazine` using
  `SuckCannonMagazine.CODEC` and `STREAM_CODEC`. An absent component reads as
  empty, including existing stacks.
- Register `racmc:suck_cannon_shot` as `SuckCannonShot::new` (`MISC`, about
  `.22 × .22`, 8-chunk tracking, update interval 1, `noSave()`). Register
  `SuckCannonNetwork::register` on the mod bus. The client subscribes to the
  mod/client events in its own package and discovers those registered IDs.
  Native Use is the only input. The optional `racmc:suck_cannon_frame` is
  S2C presentation and uses no shared action or catalog ID.
- Extend the shared Creative weapon list once. Language bindings:
  `item.racmc.suck_cannon` → `Suck Cannon` and
  `item.racmc.suck_cannon.loaded` → `Creatures: %s/%s`. The JSON item model
  and verified local importer are weapon-owned. No shared cache schema is
  needed.

## T44 acceptance cases

1. Check the named Creative entry and `/give`; verify an empty stack, no
   Gadgetron/PDA offers and no Suck Cannon ammo drop or chest route.
2. Empty press, early release, sustained pull to five, the sixth candidate
   remains, hold after full, and fresh loaded shots until empty. Repeat in
   Creative and Survival; one press must spend one actual captured type.
3. Check small slime versus larger slime, all allowed creature types, player,
   named/owned mob, boss and mounted target, blocked eye and blocked mouth,
   closed/open door, a falling crate and a chunk boundary. Independently
   veto NeoForge attack and incoming damage, and check no motion or capture.
4. Two simultaneous users aiming at one creature can remove it and credit a
   snapshot only once. Interrupt incoming pull with swap, drop, logout, death
   and dimension change. Reload a loaded stack from disk and transfer it
   between owners; malformed/oversize component must fail closed.
5. Test a spawn veto, inventory change in a spawn callback, canceled projectile
   impact, nearby homing target, floor bounce, wall impact, no splash, PVP or
   team denial, and ground/falling crate contact with and without `BreakEvent`
   veto. Verify no generic terrain mutation or explosive fuse on direct hit.
6. On both discs, verify the original 3D model in Creative and the hotbar. Use both
   physical hands and classic/slim skins, FOV 60/70/90 and 4:3 through 21:9.
   Check take-out, crouch, motion, bob, steep pitch, both third-person cameras
   and a second client. Empty and occupied offhands retain usable poses.
7. Observe the vortex start at the visible animated lip, with short fallback
   at a nearby obstruction. Verify draw crossings, swallow and launch cues,
   one suction voice for each tracking client, its stop and late tracking,
   and lifecycle fences on world, media and resource changes.

[pal-update]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/nanotech_ball_and_suck_cannon.c#L1336-L1663
[ntsc-update]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/suck_cannon.rs
[reaction]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#102-crates-the-bolt-pickup-sound-and-the-coverage-audit-2026-09-28-the-users-play-test
[origin]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/eudora_story.rs#L1-L21
[tank]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hud.rs#L285-L294
[vortex]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/suck_vortex.rs
