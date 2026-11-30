# Bomb Glove v0.1-beta gameplay

Gadgetron sells the Bomb Glove for **1,000 bolts** when the shopper does not own
it and tops their dedicated ammo up to ten. This is a Minecraft adaptation:
the original Veldin grant was free, not a kiosk sale. An owned Glove offers
ammo (5 bolts per round in Gadgetron, 25 in the ammo-only PDA; cap 40
including offhand). The old beta claim marker is retained in saves but no
longer grants or blocks anything. Item delivery and debit are atomic and need
the matching presented quote and explicit confirmation.

## Throw and payment

The registered weapon is `racmc:bomb_glove` (single item); its only ammo is
`racmc:bomb_glove_ammo` (stack 64). `BombGloveAmmo.count` counts main inventory
and offhand once; it does not enforce the future commerce cap. The server starts
native use in the main hand and snapshots world, selected slot and exact stack.
The sixth native use tick is the one release marker. Let-go before it, a stale
stack or slot, death, logout or a world change ends or invalidates the windup.
Keeping use held after this marker does not repeat.

Release uses the mirrored world-space palm socket in `BombGlovePose`, not the
camera ray or the original physical release offset. The server sweeps the bomb's
entire release volume from the player root to that palm against collision shapes.
Obstruction rejects without a blast, payment or cooldown. A refused entity
spawn refunds exactly the one reserved item. An admitted throw costs one round
offhand-first in Survival/Adventure, is free in Creative, and starts a
seven-tick cooldown. It never enters the Blaster firing session.

## Flight and blast

R19's pinned Novalis trace supports class 121's lob, swept contact (not dry
bounce), descending water entry and sink, roughly five-second flight timeout,
and the dry radius changing from 0.5 to 2.5. Minecraft adapts the original
horizontal speed and gravity at 20 ticks/second, derives the vertical component
from player look instead of source auto-aim, and does not simulate original
carrier inheritance. Flight persists with its remaining tick budget; unloaded
collision boundaries do not force chunks. Dry contact or timeout starts the
five-tick expanding wave; shallow contact still uses the dry path, but terminal
contact/timeout after seven sinking ticks is a deep burst with no dry damage
wave. Saving and reloading a terminal phase does not replay it.

Direct contact uses native projectile damage; the wave uses native explosion
damage attribution without instantiating a vanilla terrain `Explosion`.
Direct hits deal 8 Minecraft HP and the wave deals 3 HP before native
mitigation. This is Minecraft balancing; the original used 2 in its own
damage units for both. Direct damage and wave share a per-bomb
deduplication set; only accepted damage adds a modest
outward/upward impulse. Owner splash and direct contact are excluded. The
original aged direct self-hit is distinct from splash and is deferred. Other
players must pass the server's PvP and scoreboard friendly-fire checks. Mob
damage uses native damage events and a solid-block line-of-sight check for
the wave, a Minecraft protection adapter not claimed for the original.

Block effects use registered RaC crate hooks with permission checks and
`BreakEvent`. A dry blast from an accepted, attributable throw can start a
red RaC explosive crate's normal fuse. The fuse retains that owner across
falling and save/restore; other hits do not shorten or reattribute it. Its
terminal blast fails closed without a live same-world owner, respects event
vetoes and owner/PvP/team protection, and cannot chain or affect other crates.
Vanilla TNT, vendor blocks, ordinary terrain and fire are never changed.

## Presentation seam

`BombGlovePose.windingUp` and `palm` expose the common hand timing and socket;
the server-only `BombGloveActionEvent` exposes accepted `RELEASE`, `WATER_ENTRY`,
`BLAST`, and `DEEP_BURST`. `Rac1Bomb.phase`, `blastStep` and `blastRadius` expose
tracked state for renderers and late observers. These are presentation inputs,
never client authority. No proprietary art, sound or effects are bundled.

For the held-to-flight handoff, renderers use `BombGloveClientTracking.heldBomb`
and `flight` rather than predicting from native use. A server `READY` snapshot
reserves a throw ID and `WINDUP` keeps that ID. The projectile receives the
matching owner/world/session/throw key only after admission and payment commit.
An abort cannot produce drawable flight. The snapshot contains the owner entity
ID, a revision and a server phase tick; late tracking gets the current snapshot
without replaying events. A committed flight suppresses matching or older held
state even if its metadata arrives first or the entity is later removed. If
the release arrives first, held hides and flight waits for its metadata. Either
ordering can briefly show neither, but it cannot show both for that throw.

First person draws the imported Glove on the configured primary side without
the Steve arm/sleeve. It uses the worn arm's wrist orientation and keeps its
low, off-center carry position. The third-person glove keeps its native carry
and throw transforms. Both views seat and orient the bomb against the same
palmar rim using the bomb mesh's directional support distance. In the ready
pose the bomb stays fixed relative to the palm. Only during the forward cast does the visual
offset converge to zero and the held mesh turn toward the flight mesh's rest
orientation at the unmodified world launch socket. Aiming across the edge of
the low carry area during the cast now shifts the convergence timing smoothly,
without moving that socket.

In Minecraft the dominant first-person Blaster uses the Glove's neutral carry
as its framing reference. The receiver extends above and inward from its
socket, so the fitting moves the socket farther down and out and scales the
whole viewmodel uniformly at `1.875 / 1.408195999` blocks per original unit,
using the measured neutral Steve and Ratchet heights. The fit keeps the
receiver upright and forward-facing, with native hand motion and the
existing animation correction.
The local first-person shot and its short launch trail start from the barrel's
projected position and blend into the native projectile path over four blocks.
The correction reuses the same frame's hand projection and native item
transforms, and leaves the original draw in place when the hand is absent or
the visual launch is obstructed. Remote and third-person effects, the server
launch position, obstruction, impact and hit aim remain authoritative.

The glove shell remains visible at zero Survival ammo. In both local views the
held bomb needs the tracked permission and usable local ammo; remote views use
the server's tracked permission. The last admitted round ends the held state,
and ammo pickup restores it once the use/cooldown gates permit. Creative with
zero inventory ammo can still display, throw and reload normally. Live
FOV/pose, handoff and two-client checks are pending.

### Original presentation evidence

- [ReRAC, right-arm pose layer](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#L777-L801)
  and [hand-item attachment](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/items.rs#L497-L535):
  Ratchet holds the original in his right hand. Class 192 uses the joint-chain
  attachment and copies Ratchet's hand pose (joints 55–70). Minecraft adapts
  the fit to either primary arm and both Steve arm widths.
- [OpenRAC PAL, joint 0 and throw trigger](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/trespasser_and_throwing_gloves.c#L1037-L1097)
  and [ReRAC, glove behavior](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/gloves.rs#L175-L267):
  the held class-121 bomb follows joint 0 plus a joint-local offset. The
  original launch point is separate (about 0.859 units out, 0.491 up);
  [PAL release writes that point into the bomb](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/mine_bomb_and_debris.c#L1221-L1229).
  Minecraft retains its existing shared world palm socket and uses a visual
  seating offset only before release.
- [OpenRAC PAL, held-only visibility branch](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/mine_bomb_and_debris.c#L1495-L1508)
  and [ReRAC, first-person flag interpretation](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/bomb.rs#L149-L170):
  the original hides the held bomb in first person. Showing the loaded bomb
  in Minecraft first person is deliberate.
- The PAL throw trigger above calls Ratchet voice entry `0x1a`. The ReRAC
  [weapon swap trace](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#L870-L885)
  shows the Blaster advances its take-out sounds but gloves do not advance
  those animation triggers. ReRAC's
  [glove-specific branches](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/gloves.rs#L113-L167)
  assign class sound 0 to empty Doom/Decoy throws; the Bomb Glove branch
  creates a bomb. Neither pin verifies a Bomb Glove equip cue.
  The original free grant also provides no evidence of a paid kiosk-sale cue.
- [OpenRAC PAL, Blaster launch branch](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L1191-L1217)
  and [ReRAC, Blaster presentation and fire](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#L393-L403)
  distinguish the original first-person camera-relative shot from the hand
  item's joint-0 path. Neither sets the shared Minecraft carry anchor.

### Blaster start-of-shot presentation

[OpenRAC PAL](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L1288-L1312)
places separate muzzle sparks and a flash at the launch point.
[ReRAC's shot trace](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/blaster_shot.rs#L9-L26)
distinguishes those from the class-305 head glow and trail, which follow the
shot after an initial obstruction check. Minecraft adapts that head and
trail to its native projectile; it does not use the original camera-relative
trajectory.

`Rac1BlasterArrowRenderer` admits the native UUID to the effect session, and
`Rac1EffectClient` submits the interpolated world head and trail at
`AFTER_PARTICLES`. The class-305 head and zero-distance trail slot can share
an anchor; the draw snapshot does not expose their projectile UUID or roles.
Texture ID alone cannot identify the relevant draw (the head texture is
also used for sparks). The original near cut also means the first visible
glow need not be the first simulation tick.

`GameRenderer` clears world depth and switches to the hand projection
before the dominant hand hook and item renderer produce the actual
animated barrel. The world effects pass therefore cannot sample that
barrel in the same frame, and drawing an extra glow after the depth clear
would lose world occlusion. The 4K retest observed the resulting early
screen separation; the world shot remains unchanged.

A bounded cosmetic correction needs a coordinated render seam that keeps
valid world depth available when the actual hand muzzle is known. It
would identify the launch draw by native projectile UUID and draw role,
replace the early local first-person head in place, and join the existing
effect without synthesizing a second glow. If the same-frame hand draw,
world depth, or matching in-flight projectile cannot be validated, it
should submit the existing world draw once. This avoids reusing a stale
muzzle on a quick turn, weapon switch, or camera change.
