# Walloper

Press **Use Item** with the Walloper in the main hand while standing on the
ground. It winds up, lunges, and punches. Releasing Use does not cancel an
admitted punch; holding it does not repeat one. The item needs no ammo. The
main-hand stack and selected slot must remain the same through contact.

## Retail and Gadgetron

Both validated Novalis overlays identify item **18**, held class **180**,
icon **60018**, no holding layer, and ammo class **−1**. The boot price
and stock tables place its first sale on **Gaspar** at **7,500 bolts** or
**5,000** with the Persuader. All refill, pickup, capacity and first-fill
fields are zero. There is no gold Walloper.

For Minecraft, the content entry is `racmc:walloper` with the display name
**Walloper**. Gadgetron's offer is weapon-only, with the original 7,500-bolt
base price. Listing it at a Minecraft Gadgetron before Gaspar exists is a
**Minecraft availability adaptation**. A shared offer has no ammo row, PDA
refill, pickup/drop route, or starter claim. The combined catalog owns offer
IDs and reachability.

Original icon 60018 has two opaque 32×32 frames; frame **0** is the original
offer tile. Inventory, Creative and hotbar slots draw the class-180 weapon
in its 3D idle pose. The Walloper has no transparent frame-3 ammo-HUD emblem.
Frame 0's decoded ARGB SHA-256 is
`de25ae115b966835ccfe969e2508bfb380c3537bd925a2719d03abccdfe76afb` on both discs.

The kiosk's item-18 monitor row has rotation `(0,0,0)`, offset
`(−1,−.2,−.1)`, and weapon Z adjustment `.09`. The separate above-pad weapon
actor has post `(0,.1,0)`, rotation `(3,1.57)`, offset `(1,−.05,.2)`.
Both tables use an item stride of `0x30`. These transforms use original axes
and are independent of Minecraft's held fits.

## Punch and crate contacts

[OpenRAC's PAL Novalis physics][pal-physics] and
[ReRAC's NTSC reconstruction][ntsc-walloper] agree on Ratchet state `0x20`,
hero sequence `0x67` and glove sequence 3 from key 4. A source-frame lunge
accelerates toward 18 units/s between counts 10 and 18; hits run after count
10 and before count 22. Three radius-.8 spheres sit .8 forward of Ratchet
and .55 above his source root, one at the facing angle and the other two
at ±50°. Contact is attributed to Ratchet with damage 3, flags `0x30000`,
and a push of 2 forward and 1.3 up. The original targets via a wider melee
aim search and emits Ratchet after-images during the lunge.

Minecraft samples on ticks **4–7** at 20 TPS and has **17 ticks** of recovery.
The lunge uses target forward speeds of **.55, .90, .28, 0 blocks/tick**
across that window. The .90 peak converts the source's 18 units/s; the
shorter ramp and brake are Minecraft tick and movement adaptations. The
server checks swept body clearance and support in short steps before
issuing native velocity. It reconciles its own residual impulse after
ordinary ground drag, so lateral, vertical and independently changed
velocity remain available. The server captures aim
on the admitted click. At each sample the three spheres reach at most **1.6
blocks** from the contact root (eye height minus .67), before terrain
occlusion. There is no long-distance aim assist. PvP requires a direct
central line, server PvP enabled, and normal team permission. Native item-use
and attack vetoes apply. Each target is attempted once per punch. Native
`playerAttack` delivers **22.5 HP** before defense or event changes
(`3 × 5 × 1.5`), with additional native directional knockback on an accepted
hit. The pose and arc placement never choose the hit target.

The [source crate update][ntsc-crate] accepts the punch flags for ordinary
crate breakage and loads one update into an idle red crate's fuse. A long
already-burning fuse can be shortened. Minecraft ordinary crates go through
the shared protected reward transaction, including falling carriers. A red
crate contact only schedules the ordinary red-crate lifecycle: an idle fuse
gets one server tick, a long unowned fuse can become short through the
existing fuse policy, and a Bomb Glove-owned fuse keeps its attribution and
timing. Both paths check protection and revalidate the state, owner and
reward incarnation after the `BreakEvent`. They do not mutate vendor blocks
or unrelated terrain.

## Held presentation

The original class-180 normal mesh has 789 vertices, 902 triangles, five
joints and one texture. Sequence 1 is the folded carry, sequence 0 is draw,
and sequence 3 drives the glove piston. Its fist extends from an idle
forward mesh extent of about `.51` to `.78` source units during the contact
window. The arc origin follows the moving outer fist, using joints 3 and
4 to follow its axis. First person uses the Bomb Glove's shell-only
presentation and a projection-aware fit that keeps the fist in the lower
side of the view as it extends. At `.84` classic or `.78` slim world scale,
the visible forearm
and sleeve end inside the cuff on both physical hands and both classic
and slim models. The arm reaches along the accepted aim during contact;
the mesh and effects retain the same animated fist socket.

The [PAL update and draw][pal-fx] and NTSC item update use FX **14** for the
core, **16** for the outer strip and **8** for the blue fist glow. The Minecraft
renderer uses these local textures on ten short alternating strips and the
fading fist card. An accepted living hit emits four gold/white pairs using
particle definition 53, entry 0. Ratchet after-images are omitted; Steve's
pose, fist and FX carry the strike. The retail sound slots are:

| Class 180 slot | Novalis cue | Event |
|---|---:|---|
| 0 | 125 | Admitted swing |
| 1 | 126 | First accepted contact of the punch |
| 2 | 127 | Draw sequence 0 at key16 `8` |

Draw audio is owner-local; tracking players can see the draw and hear the
spatial swing and impact. Initial observation after join or world change
does not play a draw cue. Media decoding is lazy, in memory, on a client
worker issuing a local verified media lease. There is no loop audio and
no media data in the payload.

## Integration and checks

- Register `WalloperItem` as a single-stack `racmc:walloper` and add it to
  the Creative arsenal; use `item.racmc.walloper` for the label.
- Add `WalloperSignal.register` to the mod payload registrar and call
  `WalloperClient.install()` and `WalloperRendering.register(event)` at
  client extension registration. Call `WalloperClient.afterSetup` from the
  shared player-model pose hook after native arm setup.
- Native Use is the only Walloper input. `racmc:walloper_frame` is optional
  play-to-client presentation (`DRAW`, `PUNCH`, `IMPACT`, `SPARKLE`, `STOP`).
- For shared shop previews, `WalloperArt.held(level)` accepts the existing
  Novalis level in the shop worker. Use class 180, the original monitor and
  weapon actor rows above, and two frames for icon 60018. There is no ammo
  actor. `WalloperMedia.get()` is the lazy client-only held-media entry.

`RealDiscWalloperTest` takes the admitted NTSC properties pointer and PAL
pointer through `RACMC_P83_NTSC_PROPERTIES` and `RACMC_P83_PAL_POINTER`.
It verifies both retail images in place before checking original item,
economy, shop transforms, icon, FX, cue roles and the shipping held rig.
The indexed projection checks exercise both hands at 60°, 70° and 90°
across 4:3, 16:9 and 21:9, including draw, contact, and recovery. The native
server suite uses the scoped registration overlay and the opt-in
`src/test/fixtures/walloper/walloper.init.gradle` with a fresh `p83Runtime`.
Independent T44 should verify the combined Creative and Gadgetron screens,
first- and third-person moving/equipping/punching on both body models, audio,
and observer synchronization in a real client.

[pal-physics]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/l01_novalis/hero_movement.c#L1282-L1366
[pal-fx]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/walloper_and_beam_effects.c#L928-L1286
[ntsc-walloper]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/walloper.rs
[ntsc-crate]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/crate_.rs#L418-L480
