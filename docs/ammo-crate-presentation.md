# Ammo crate drop and take

A class-511 crate still releases one public Minecraft item stack. The existing routing, 4-in-5
single / 1-in-5 double roll, stack limits, default ten-tick pickup delay and protection hooks apply.
The source is the destroyed crate's bottom-center moby origin, including its current position
when destroyed mid-fall. The new presentation applies to the two implemented crate pickups.

## Retail motion and Minecraft adaptation

- [ReRAC, crate drop][drop] records a random heading, a horizontal speed of 0–2.5 world units/s
  and an upward speed of 4–6 units/s. [ReRAC, ammo physics and take][take] records the 9.8 units/s²
  fall, first-contact stop, and a distinct successful take: 120% initial scale, 8 units/s initial
  rise decelerating at 24 units/s², homing acceleration of 24 units/s² (limited to 64 units/s),
  and a distance-dependent scale that decreases toward the collector. The pinned OpenRAC
  [crate break][break], [debris][debris] and [weapon HUD][hud] references cover separate systems.
- One retail world unit corresponds to one Minecraft block, calibrated against the actual 511
  crate. The drop uses 20 Hz midpoint-gravity movement and native item collision shapes. On
  dry support contact the entire velocity is cleared that tick; block removal lets it fall
  again. Fluid movement, item damage, lifespan, pickup and merge remain native. No visual
  offset moves the ground model away from the authoritative item's position.
- The take uses three 60 Hz simulation steps per Minecraft tick. The visual starts at
  the server item position when inventory gain is confirmed, then flies to a body-height
  anchor. It follows the tracked collector while that entity still matches the server identity
  and is near the snapshotted body point; an observer without the collector entity uses the
  actual server body point for this take. At arrival the visual finishes shrinking and vanishes.
- The origin marker lives in the item entity's save data. It does not enter item components or
  player inventory. Unmarked saves and player tosses retain their existing look and motion.
  Native merge rules still choose the surviving entity, which keeps its own presentation.
  Partial collection leaves the remaining stack and its origin marker intact. Its updated count
  is sent through native metadata even if `Inventory.add` returns false after a positive gain.
- The optional take message goes to item trackers and the collector once each, including on
  partial gain. The accepted-pickup audio cue stays personal. Peers without the optional channel
  retain the native take message whenever vanilla emits it. The flight is a short client particle,
  scoped to the current world and imported media; it has no pickup, payout, collision or save logic.

## Ground scale

These are indexed, textured Novalis mesh bounds for both **NTSC-U v1.00** and **PAL v2.00**,
measured in place with the normal validated-disc readers. Both discs matched. The class-header
scale converts packed coordinates to retail units and is already included by `MobyClassReader`.
It is **not** an additional multiplier on the imported mesh.

| Class | Header scale | Indexed X × Y × Z (retail units; also Minecraft blocks) | Raw base Y |
|---|---:|---|---:|
| 511 Ammo crate | 0.041666668 | 1.000000000 × 1.000000000 × 1.000000000 | 0 |
| 1006 Blaster ammo | 0.025481286 | 0.643054068 × 0.611575723 × 0.643054068 | −0.000024884 |
| 226 Bomb Glove ammo | 0.029134477 | 0.726711750 × 0.699227452 × 0.686196566 | 0 |

Both use the retail-up basis `(x, z, −y)`. The supporting indexed vertices form a flat base
around the class origin; fitting moves that base to Minecraft Y=0 without shifting or rotating the
model horizontally. In particular, class 226 spans X=−0.38361344…+0.34309828; re-centering its
full bounds would shift its support. The take uses the same base/axes and each class's own
dimensions with a uniform animated multiplier. Inventory/GUI framing and ordinary dropped items
keep their existing transforms. No disc data is packaged.

## Verification handoff

`Rac1AmmoWorldPresentationTest` covers launch range, indexed contact and trajectory;
`RealDiscAmmoWorldPresentationTest` can be run with `-Dracmc.isoImage` once per supported
disc. The opt-in `racmc_ranged` GameTests cover native admission, slabs and first rest,
airborne/resting save data, support removal, native merges, delay/target/veto, partial and
full takes, creative zero gain, and optional versus vanilla packet delivery.

For T46: inspect full blocks, slabs and falling crates; check idle ground height and relative
scale with both imported pickups; watch pickup in third person and from a second modded client,
including partial pickup, crossing near a tracking boundary and collecting as the player
moves. Confirm the right collector remains the destination, the live remainder stays in place,
and media reload/world changes do not resume a stale take. Check an older save and a restarted
world containing resting and flying drops. Live rendering and real negotiated-client behavior
are separate from the headless checks.

[drop]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/crate_.rs#L833-L867
[take]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/pickup.rs#L328-L477
[break]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/crates_and_veldin_ship.c#L581-L619
[debris]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/mine_bomb_and_debris.c#L1978-L2058
[hud]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/weapon_hud_and_counters.c#L2269-L2333
