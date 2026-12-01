# Taunter

The base Taunter is `racmc:taunter`. Press **Use Item** in the main hand to
whistle; keep holding to cycle the six whistles. There is no ammo. The
Minecraft Gadgetron preview offer is a one-time weapon purchase for **2,500
bolts**, available at the Minecraft kiosk without an original planet unlock.
The original price with the Persuader is **1,250**. There is no Taunter entry in
the PDA or the ammo-crate pool.

## Whistle and contacts

The server captures the exact stack, selected slot, dimension and game mode.
It admits one sample on a valid main-hand press. The active whistle samples
every four source frames and emits a ring every ten, using the original 60 Hz
counts on the 20 Hz server clock. After a whistle finishes, a continuing hold
waits six ticks before the next whistle; rapid re-presses cannot start more
than one in ten ticks. Release ends further contact. Previously accepted
visual rings fade in half a second and a pressed whistle may play out to the
original half-second minimum. A stack/slot, mode or level change, death, sleep,
disconnect or missed native use tick cancels the pull.

Lure samples use the server player's yaw and a **55°** horizontal half-cone.
Minecraft applies a **30-block** three-dimensional distance bound to the
creature search and **12 blocks** to crate selection, with a solid-block
sight check. A valid monster uses its own native target and attack behavior;
the Taunter sets its target through the normal, cancellable target event.
Compatible monsters must be able to attack the user and follow within their
native range. Passive, neutral, allied, no-AI and boss entities are excluded.
Creative and spectator players cannot be made mob targets. Survival and
Adventure users can lure eligible mobs. There is no damage, player debuff,
forced movement or new global AI goal.

At most 16 monsters are sampled per pulse and at most 256 target leases are
retained per loaded world. The nearer playable lure wins when pulls overlap.
An accepted target can persist for up to 20 ticks after its last valid sample,
including on release while the original stack stays equipped. A changed
target is left alone. Loss of eligibility, holster or expiry returns a target
still owned by the taunt to its previous valid native target, or clears it
through the same native event. The original mine consumer is a separate
weapon interaction for which this feature supplies no Minecraft integration.

One visible, loaded RaC crate is selected per pulse. The retail classes are
500 (bolts), 501 (nanotech), 505 (explosive) and 511 (ammo). Ordinary crates,
both grounded and falling, use the protected shared reward transaction.
Class 505 goes through the normal short-fuse method used by a Blaster hit,
including the server's 2–5 tick fuse adaptation. A veto, stale crate, mode
restriction or failed protection recheck prevents the hit. Contact awards
nothing for a red crate and never detonates it directly. The existing fuse
and blast logic owns the later result. Vendors and unrelated terrain are
never contact candidates.

## Original source and local presentation

- [OpenRAC PAL lure and update][pal]: target cone, nearest lure, crate classes
  and hit flags at lines 1922–2150; ring producer at lines 2152–2217. The
  [pinned symbols][symbols] name the shared PAL functions.
- [ReRAC Novalis Taunter][ntsc]: item 14, class 175, sequence 3 whistle,
  repeat clock, horn joint list, FX slot 8, 20-unit/second ring and
  half-second life. [The class-505 receiver][crate] independently shows the
  short-fuse branch for the ordinary `0x10000` hit.
- Both admitted retail revisions resolve item 14 to class 175 and icon
  **60014**, with no ammo class or economy quantities. The first stock table
  entry is index 6. The Novalis vendor monitor row uses rotation
  `(0, −1.57, −2.9)`, offset `(−3, −1.75, −.19)` and row-Z extension `.11`.
  The above-pad actor uses post `(0, .4, 0)`, rotation `(0, −π/2)`, and zero
  after-rotation offset. These are source axes and context-specific
  transforms.
- The retail update contains both direct lure call sites at the pinned
  source functions: PAL Veldin update `0x2b8208` calls `0x2b7ec0`;
  NTSC Novalis update `0x2ccb78` calls `0x2cc830`.
- Original frame **0** is the base item tile: [Quick Select][quick] and the
  [weapon-offer strip][vendor] both use it in the base weapon context.
  The [ammo HUD][hud] queues its separate frame-3 emblem only when a held
  item has an ammo HUD. Taunter has only two opaque frames. Inventory,
  Creative and hotbar slots draw the original class-175 model in its idle
  pose. Frame 1 has no independently established standalone context for
  this item.
  The frame-0 ARGB SHA-256 on both images is
  `257868017c57d188e5238f19bfbe200ff61e19aa666e7a8ce297b2e7195e2f4d`.
- The held model is the original normal class-175 geometry (35 joints,
  1,788 triangles and one 128×128 texture). The converted horn is joint
  chain `0 → 1 → 3 → 4`, at `(.253125, .000010, .601908)` in idle.
  Source `−row 1` is converted `+Z`; `+X` is up in the sequence-51 grip.
  The first-person fit adapts to hand FOV/aspect, with the horn at
  `(±.43, −.42)` before native bob. Third person uses a `.88` scale at
  the actual animated palm, independent of the hand camera. During the
  whistle the imported sequence 3 animates the model and horn. Rings use
  the socket's origin and axis in the posed hand; first person maps the
  hand pixel into the world render projection. Ring speed, growth, fade
  and palette come from the original; solid terrain can hide the effect.
- Whistles are class slots 0–5, Novalis cues **108–113**. Slots 0–2 are
  original one-tone PCM. Slots 3–5 use the verified local waveforms and
  bounded host renders of their [989SND grain programs][grains], including
  the pitch LFO in 111/113 and the key-off/retrigger in 112. The host chooses
  center variance for randomized pitch/delay and approximates the release
  envelope; it does not simulate SPU2 reverb. The six whistle windows are
  12/23/19/24/32/22 server ticks.

The media reader opens a verified client disc lease on demand and holds the
products in memory. Server messages carry bounded presentation edges and
actor identity. Bad or unavailable media can suppress presentation and does
not affect the server's contact decisions.

## Consolidation and checks

- Register `TaunterItem(Properties)` as stack size 1, add the Creative item and
  `item.racmc.taunter` local name, and register `TaunterFrame::register`.
  The client registers `TaunterRendering::register` and installs
  `TaunterFrame.installClient(TaunterClient::accept)`. The held renderer uses
  existing Blaster hand-camera and player-render context accessors.
- Shared catalog wire ID **13** is reserved for `TAUNTER`. Stage a typed single
  item delivery and use the fresh commit check for price, owner, session,
  inventory capacity and already-owned state. Reject PDA access, ammo quotes
  and already-owned weapon purchases. The original weapon preview uses class
  175 and the above-pad and monitor records above; there is no ammo preview.
- `RealDiscTaunterTest` expects the two private pointer files in
  `RACMC_P84_NTSC_POINTER` and `RACMC_P84_PAL_POINTER` and validates both whole
  retail images in place. `TaunterViewTest` checks the projected indexed mesh
  for both hands and 60°/70°/90° at 4:3, 16:9 and 21:9, classic/slim palm
  orientation, and the world projection join; `TaunterPolicyTest` checks
  pulse, cone and wire bounds.
- For the opt-in dedicated tests, use `taunter.init.gradle` and
  `integration.init.gradle` with scope `racmc_taunter` and an isolated
  `integrationDirectory`. The native fixture drives the registered Taunter
  through the server's ordinary GameMode Use entry point.
- T44 still needs two-client playback and live first-/third-person rendering
  checks, including handedness, classic/slim, FOV/aspect, obstructed rings,
  Creative/hotbar matching and integrated commerce.

[pal]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L1922-L2217
[symbols]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/include/names/shared_levels.h
[ntsc]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/taunter.rs
[crate]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/crate_.rs#L418-L460
[quick]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/quick_select.rs#L648-L669
[vendor]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/vendor.rs#L906-L920
[hud]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hud.rs
[grains]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/audio/grain_vm.rs
