# Decoy Glove

Press **Use Item** in the main hand to cast one inflatable decoy. Survival
and Adventure spend one Decoy Glove Ammo, checking the offhand before the main
inventory. Creative uses no ammo. An empty press clicks once. Releasing early,
changing slots, losing the owner or a rejected entity admission cannot spend
ammo or leave a stale throw. The cast starts at the same handed world palm
socket as the Bomb Glove. The arc is short and camera-directed; the server
owns the launch and all contact.

## Deployment and creature response

- The folded decoy bounces against solid collision before inflating on a stable
  floor. Casting into an obstructed palm creates a brief wall-facing decoy
  that deflates without becoming a target. Fluid contact pops it. Breaking
  supporting terrain lets it fall and settle again.
- On the original console, creatures that use the compatible target search
  choose an inflated decoy within their search. Minecraft adapts this to
  zombies, husks, zombie villagers, spiders, cave spiders, silverfish and
  endermites within 12 blocks and in sight. A supported mob with no target,
  targeting the owner, or targeting a farther decoy belonging to that same
  owner can switch through its native target setter. An unrelated current
  target, AI-disabled mob, allied mob, Creeper, ranged mob or mod-added mob
  is left alone. Target vetoes and substitutions remain authoritative.
- The target accepts native direct attacks from those mobs, with a 10-tick
  same-attacker guard and vanilla protection events. The original four
  health units correspond to 20 Minecraft HP. The base burst is presentation
  only. As a Minecraft adaptation, the paid throw can interact with the first
  RaC crate physically in its swept path: ordinary break or short red fuse,
  subject to normal protection. Inflation, luring and burst never hit crates.
  Gold is outside the base weapon scope.
- The sixth-deployment limit applies per owner. The next cast retires the
  oldest active decoy. Replaced, deflating or removed decoys relinquish
  targets they acquired if a listener permits it; native AI chooses what to
  do next. Decoys are temporary and do not save with a chunk. A missing,
  respawned, disconnected, spectator or cross-dimension owner ends the decoy.
  An unloaded boundary aborts movement without loading chunks. A three-minute
  upper bound on idle standing decoys is a Minecraft cleanup adaptation.

## Gadgetron, PDA and ordinary ammo crates

| Source item | First kiosk stock | Weapon | Starter ammo | Refill cap | Kiosk/PDA per unit | Ordinary pickup |
|---|---|---:|---:|---:|---:|---:|
| 25 | Pokitaru | 7,500 bolts | 10 | 20 | 10 / 50 bolts | 2 |

Both validated versions specify a 5,000-bolt weapon price with the Persuader.
The Minecraft kiosk uses the base price and the existing preview availability
policy. The PDA only refills when the player owns the weapon. Ordinary ammo
crates use shared owned-stock selection with the same preference for
under-cap reserves. Creative
lists the single weapon and its dedicated ammo as **Decoy Glove** and **Decoy
Glove Ammo**. Shared registrations use `racmc:decoy_glove`,
`racmc:decoy_glove_ammo`, `racmc:decoy`, and shop wire ID `8`.

## Local presentation

Both retail regions supply class 562 (held and vendor), class 203 (folded,
inflate and standing animation), class 1449 (pickup and vendor ammo) and the
five-frame 32×32 icon 60025. The first-person hand and world decoy share the
world camera projection; the folded model and cast converge on the shared
playable palm socket. Showing the loaded decoy in Minecraft first person is
an adaptation; the original hides it there. The native third-person palm has
a separate uniform scale and seating for each skin width. The physical skin
and sleeve end inside the moving cuff on the rendered hand. Remote observers
only see a loaded decoy during a cast because their clients do not have the
owner's inventory. The first-contact reticle uses Novalis additive FX slots
17 and 18; the Minecraft preview uses a block-only trajectory and does not
change server admission.

Inventory, Creative and hotbar slots draw the original class-562 glove and
class-1449 ammo as 3D models. Frame 3 is the retail equipped-weapon emblem.
The original Gadgetron/PDA actor and icon-strip contexts use the
source placement and their framed weapon/ammo tiles. The held and standing
renderers draw the normal material. The surface pop uses particle definition
5 (slot 1); the hostile-hit burst uses the class-112 flash. A timed red tint
marks a surviving hit. The Minecraft renderers approximate the PS2 flash
and pop envelopes.

On both discs the standing Decoy measures 1.5684 source units tall at the
first wobble key, or 1.114 times Ratchet's neutral indexed height of 1.4082.
The Minecraft standing fit raises the visual height from 1.004 to 1.161
blocks at that key. The sole stays on the native support plane and X/Z
retain the original Minecraft footprint, including the broad inflated
silhouette. The existing `.58 × 1.0` standing target, launch clearance,
support probes and 12-block lure are independent of this visual height.

| Event | Novalis source |
|---|---|
| Dry press | Class 562, slot 0, cue 181 |
| Release | Ratchet class 0, slot `0x1a`, cue 42 |
| Bounce or accepted hit | Class 203, slot 0, cue 142 |
| Damage burst | Class 203, slot 2, cue 90: pitch-bend grain followed by tones at 0, 10 and 40 steps of the 240 Hz cue clock |

Native item use and entity tracking carry gameplay state. An optional
clientbound `racmc:decoy_glove_event` carries only location and one-shot
presentation kind. The client decodes original media in memory from the
current verified lease; no proprietary payload is written to a cache or
sent over the network.

## Source and verification

- [OpenRAC PAL spawning, launch, contact, and states][pal];
  [ReRAC glove and hand-point path][glove];
  [ReRAC class-203 update][decoy];
  [ReRAC creature targeting][target];
  [ReRAC reticle and particle roles][fx].
- `RealDiscDecoyGloveTest` checks in-place NTSC-U v1.00 and PAL v2.00 reads,
  source economy, models, timelines, presentation cues, icon contexts and
  held geometry. `DecoyGloveViewTest` checks both arms and both skin widths,
  including the first-person outer lane at 60°, 70° and 90° across 4:3,
  16:9 and 21:9.
- `DecoyCommerceTest` and the optional `racmc_decoy` GameTest batch exercise
  the integrated side. The batch uses `src/test/fixtures/integration.init.gradle`
  and `src/test/fixtures/decoy.init.gradle`, `-PintegrationNamespace=racmc_decoy`,
  and a private `-PintegrationDirectory`. T44 owns final shared consolidation
  and in-game appearance, sound and multi-client checks.

[pal]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/trespasser_and_throwing_gloves.c#L1329-L2002
[glove]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/gloves.rs
[decoy]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/decoy.rs
[target]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/creature/target.rs
[fx]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/targeting.rs#L428
