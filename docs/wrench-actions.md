# Wrench actions — consolidated implementation candidate

P32 now consolidates P27 core/server-local data (`996dc61`) and approved P28 actions
with gameplay, sound and effects; [integration.md](integration.md) is authoritative.
Prior bounded T14/owner acceptance is retained; exact merged-tree T18 remains required.

## Controls and availability

- Main-hand wrench, crouch + attack (default left click): comet throw over block/entity/miss.
  Both legs can deliver normal-strength5.1HP and contact ordinary RaC crates. Only the return
  leg can start ordinary bolt attraction. Enemy homing and multi-bounce ricochet remain excluded.
- Otherwise an airborne attack requests slam after four airborne MC ticks, with clearance0.1
  rising /0.57 descending, regardless of MISS/ENTITY/actual BLOCK target.
- On the ground, attack with a ready main-hand wrench to swing A. Fresh press edges
  during A and B can chain to the next swing, even on a miss. Holding attack does not
  repeat. C returns to idle. The same opener is used while standing or running.
  Attack on an ordinary block keeps native mining priority. Jumping, leaving the
  ground, crouching or changing the equipped wrench cancels the grounded sequence.
  Direct interactions with nonliving entities such as item frames keep native attack when idle.
- Normal swings use 5.1 raw HP, no crit or sweep. Independent starts still share the
  10-tick accepted-start gate and native charge/item cooldown eligibility. An admitted
  continuation bypasses that start gate and renews it for the next independent action;
  only the opener resets the native attack-strength ticker. Slam raw10.2HP and
  Comet retain their separate paths.
  Native mitigation/hurt immunity, attack protection hooks and PvP/team checks apply. Slam retains
  native reach/visibility checks; ranged throw uses bounded authoritative flight, not melee reach3.

The dynamic server-local provider is described in [wrench-server-data.md](wrench-server-data.md).
Integrated servers use the ordinary legitimate ISO configuration; dedicated servers need explicit
local configuration. Missing/loading/invalid data disables slam/Comet only. Grounded swings,
native fallback and mining work on an ISO-free server. Status/details stay in local logs;
assets/paths are never broadcast.
Client assets remain imported through the existing mandatory client gate.

Release/catch never transfers/spawns an inventory item. The detached wrench is a rendered attachment.
Death, held item/slot switch, respawn, dimension/disconnect/server-stop and invalid mode cancel state.
A bounded timeout prevents permanently hidden held meshes.

## Grounded A/B/C (#67)

The attack control is Minecraft's rebindable Attack/Destroy input (default left mouse button).
There is no new bind, setting or repeat rate. The client sends a single serial on a fresh
press when a compatible server is present. One accepted receipt per player per tick, with one
replaceable pending edge per A/B; C has no continuation buffer. The grounded phase is exclusive
with slam and Comet. An invalidation clears contact/buffer state instead of converting the
old press to another action. Native jumping, running, gravity, mining and camera controls
do not use authored attack motion or auto-aim.

| Swing | Body / held sequence; start indices | Nominal blend updates | Source active K | Server age at 60 substeps/s | Earliest continuation | Last recovery age |
|---|---|---:|---|---|---:|---:|
| A | 23 / 3; 0 / 0 | 5 / 5 | 17–23 | 7–19 inclusive | 25 → B | 35 |
| B | 24 / 4; 1 / 1 | 7 / 7 | 8–13 | 9–19 inclusive | 17 → C | 39 |
| C | 25 / 5; 2 / 2 | 7 / 7 | 12–16 | 27–35 inclusive | — | 45 |

K is the interpolated body header time divided by 16, not clip seconds or key index.
The source handoffs are A K26 and B K12; normalized at unit speed with nominal blend.
The server advances three updates per 20 TPS tick. It labels an edge with the first update
of its receipt tick (up to two updates of quantization), and uses a strict age check with a
14/10-update history at the earliest handoff, growing to at most 15 during recovery.
Transitions win before contacts on that substep, so early C skips the remaining B contact
samples. No contacts advance on the transition sample itself. This is a fixed 60 Hz
normalization for Minecraft; there is no PAL speed/aim-error adjustment or C-to-A queue.

The server latches the player's actual yaw at the beginning of each swing and interpolates
server-observed positions over its three updates. Independently authored Steve-relative
hand-to-head segments and a small 0.24-block tip sphere find candidates; neither clip curves
nor client coordinates participate. Each sweep checks five segment fractions and their
nearest voxel collider/receiver. Narrowphase, front bound, loaded chunks, eye obstruction,
native reach, PvP/team restrictions and cancellable hooks gate contact. Overfull local
queries (>64 living candidates) skip that sample. There are at most 24 receiver and
16 crate attempts per swing. Allowed attempts are claimed before protection/hurt/harvest
callbacks and are never retried in that swing, including native immunity; new swings can
attempt again without clearing immunity. Standard player-attack `hurt` retains native armor,
shields, damage events and native hurt knockback. No vanilla swing hit, sprint hit bonus
or second damage pipeline is added.

Grounded crate contact uses the same native harvest transaction and lifecycle guard as
slam/throw. Position, collider, current state/block entity, main-hand stack and permissions
are rechecked before native removal, including after a `BreakEvent` that changes the tool.
Protected/other blocks cannot be harvested by the sweep. Explosive contact uses `HELD`
short-fuse semantics; it does not remove, pay out or detonate a crate on contact.

`wrench-ground-1` is optional and separate from `wrench-actions-3`. The 8-byte
`racmc:wrench_ground_press` contains only the connection press serial shared with other intents.
`racmc:wrench_ground_state` carries dimension, actor UUID/entity ID, server tick, action ID,
step/normalized age, outgoing age, both yaws and main-arm side. It goes to the owner and
capable observers tracking that chunk within 64 blocks, at most once per actor tick,
plus the terminal state instead of an idle heartbeat. The client checks actor, world,
order, age and the observed item/hand; state is drawable for at most five ticks without a
fresh view. Late observers present the received age. A peer without both optional channels
keeps native normal attacks and the old slam/Comet behavior.

The client uses locally validated existing imports for body and held tracks independently.
Steve receives a hip-root transform shared by the body and its layers, with projected arms
and a wrist correction about the native grip. Native leg motion, mirrored hands, default/slim
rigs and the player's skin/wear layers are retained. In first person the sleeves extend
from near-camera shoulders into the view and the wrench stays seated in the main palm.
The pose eases from and to the ordinary held grip. A held offhand item draws natively
in place of the support arm.
Missing optional body data uses distinct authored A/B/C poses, and missing child data uses
the held mesh. No new cache format, animation exports or server visual samples are needed.

The ISO-free fixture can run in a private `GameTestServer` (no network listener):

```powershell
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/integration.init.gradle `
  -I src/test/fixtures/wrench-ground.init.gradle "-PintegrationDirectory=$privateFixture" `
  -PintegrationNamespace=racmc_wrench_ground runGameTestServer
```

Independent checks still include true client/server negotiation and tracking, input under
latency, equipment/respawn/dimension/reload, first- and third-person viewports and grip,
skin/sleeves/armor and offhand, and live sounds with media present or unavailable.

## Original source clock and rigid Steve projection

`WrenchOriginalSampler` is installed at server start and reads provider availability dynamically,
including after asynchronous import completes. `WrenchOriginalClock` keeps original key index,
header key-time/16 and converted pose seconds distinct. No render-FPS clock or baked trajectory.

- Slam body43 / child10 start at each original index4, with one source speed and body11/child13
  original-update blends. Initial upward approach7.7units/s is reduced above original height
  thresholds1.8 and2.25. After update14, descent130units/s² is capped at−37units/s.
- Body speed0.33 before descent; an airborne landing estimate retimes toward source key26,
  with an authored bounded speed range0.5..3 and near-ground minimum0.75. Ground recovery
  uses speed2 before key26, then1. Native gravity, collision, fallDistance and fall damage remain.
- Throw body26 loops original indices6..21; release crosses source key-time33; catch tail starts
  at index26. Child1 -> detached6 -> near-catch1. Fixed60Hz flight substeps reproduce outward23units/s,
  the deceleration/return accumulator, moving-hand catch, early wall return, ground-clearance
  approach and24.434608rad/s local source-Z (converted local-Y) spin.
- Actual attachment lists/bind matrices/evaluator palettes calibrate torso, shoulders and hands.
  Steve's rigid arms project source direction/roll; there is no invented elbow ID, stretching,
  replacement Ratchet geometry or advanced moveset.
- The common socket includes native pivot/RzRyRx, slim correction before rotation, item-in-hand
  transform and actual mirrored left/right display rotation. World anchors include player scale,
  native0.9375 model scale and crouch render offset.
- One hip-anchored root transforms all native Steve parts and armor/cape layers together.
  Arms are projected locally; source wrist rotation adjusts the accessory about the real grip.
  Independent source torso translation is not applied to flat native torso/arm siblings.
- Three original60Hz poses, including interpolated actor position/facing, are sampled per MC tick.
  Authoritative attack yaw, not potentially stale native body yaw, controls contacts and drawing.

These are explicit anatomical/20TPS adaptations, not pixel-identical original execution. Whole-action
slam target/block dedup is the MC safety adaptation, not original receiver re-hit timing. No original
aim assistance, pickup/lunge kit, audio or impact-FX pipeline is inferred.

## Contact, crate ownership and networking

Five interpolated hand-to-head segments stop at their first entity/terrain contact; precise tip0.47
and descending-body0.4 sphere-vs-AABB tests can contact multiple targets. Broadphase boxes collect
candidates only. Ground landing is not a radial blast or extra damage pulse.
Original active wrench contacts remain eligible through landing/recovery; landing alone grants no hit.

Thrown enemy contacts use sampled radius0.4 spheres at posed attachment-list1, falling back to list0
only when list1 reports no candidates. All eligible candidates in the selected sphere are considered;
this is not a damaging swept capsule. Server-owned identities1/2 alternate on accepted throw start
and persist across OUT/BACK. The per-owner/receiver gate lasts37 original60Hz updates (~0.617s),
not37 MC ticks and not once per leg. Same-sample messages coalesce; accepted native held damage
can change the recorded identity. Native hurt immunity is never cleared to force a hit.
Outward surface contact starts half-speed return without snapping to impact or reflecting.
The final catch update can query once; subsequent in-hand idle updates cannot damage.

Ordinary crate contacts use P27's positive policy and the native harvest path. Loaded position,
border/build height, reach/visibility, game mode, interaction/spawn permission, left-click protection
and native BreakEvent must permit it. State/block-entity/held identity is captured before entity
callbacks and rechecked after the pre-hook and again at the removal seam after BreakEvent.
Native `destroyBlock` reaches the ONE `Rac1WrenchCrateHits` adapter through `onDestroyedByPlayer`;
there is no parallel removal/reward path. One action cannot harvest the same position again through
ray/tip/body overlap. Vendor/protected and explosive blocks cannot enter this ordinary-crate path.
Explosives remain non-removable but now dispatch the P25 short-fuse integration. Vanilla/unknown blocks
are not action-destroyed. Thrown ordinary-crate contact is an exact radius0.4 swept sphere between
posed head samples, with authoritative flight reach and once-per-block-entity-lifecycle dispatch.
Throw does not impose a blanket world-LOS gate on return contacts. P32 installs the same real
short-fuse handler for held/slam/thrown contacts: 5–15 source updates round up to 2–5 MC ticks,
shorten-only and no payout until actual detonation. Return attraction never generates a reward.

Protocol `wrench-actions-3` uses a10-byte C2S serial/intent/default-or-slim flag. The flag selects
one of two fixed native rigs, not a client pose/target. The server owns clocks/collision/damage.
S2C carries phase, authoritative facing yaw, separate body/child time/blend, held visibility and world attachment
position/spin/release orientation, never original joint/clip/texture arrays or ISO/operator details.

## Returning wrench and ordinary bolts (#11)

The NTSC-U and PAL RaC1 return helpers summarized in the R08 comet-bolts addendum use a
strict 3D radius `< 2.7` around the wrench's own position. The scan belongs to an update that
**entered** the return branch: sample after ground-height correction and before displacement
toward the hand. Neither the outbound update that turns the wrench around nor a subsequent
in-hand update scans; a real return update that ends in a catch still scans once.

On the server, the accepted throw's player-post-tick batch dispatches these sampled positions
once in 60 Hz substep order, before damage/crate contact for each corresponding substep.
The bolt scan uses loaded, bounded authoritative positions, not the head damage sphere, a
swept path or terrain line of sight. It tests existing admitted ordinary bolt entities and
tries ascending runtime entity ID (Minecraft's substitute for retail run-list order), stopping
after one successful start **per substep**, not per 20 TPS tick. Falling, settling and idle bolts
are eligible; already attracting, removed or unadmitted bolts are skipped. Ground swings and
normal player proximity are unchanged. Ammo, gold bolts, XP and other items are not included.

Wrench substeps are batched, not interleaved with bolt entity substeps. A scan sees the current
bolt positions when the player post-tick callback runs; ordinary pickup or another player's
throw can win first according to server entity tick order. Crate rewards follow their existing
ledger admission path (level post-tick emission), so a new payout is not necessarily visible to
later wrench substeps in the same batch. Each successful start persists the owner UUID and
motion in the existing ledger and plays its existing attraction cue. The bolt homes independently
to the player's moving mid-body, not the wrench or catch point; only the existing arrival path
credits the exact denomination, once. Target loss/recovery and save/load retain the existing
bolt policy; cancelling the throw does not pay or reset a bolt already in flight.

This uses the existing [Minecraft bolt motion](bolt-motion.md): idle rest-normal launch,
retained falling/settling velocity, and the current straight body-homing drag/speed ramp.
Original randomized path bends, below-ground steering, hero-motion compensation, full tumble
and original cue throttling are not added; no original code/assets were reused. The asset-free
headless fixtures check the scan and ledger without enabling managed wrench actions; real
throw/catch, multiplayer and live lifecycle checks remain independent verification.

## Actual drawing paths and verification boundary

`WrenchActionClient.presentation(player, partialTick)` interpolates accepted snapshots without
advancing events. The player-model setupAnim-tail Mixin applies projected local arms after native
animation; a living-render Mixin applies the shared root before body and all layers. Scoped native
head/hat/body/arm/leg/wear transforms and scales are restored; native matrix push/pop resets the root.
The item renderer uses that scoped actor, not the local player's state for GUI icons.

First person actually draws skin arms/sleeves and the imported held wrench instead of the native
helper that zeros arm xRot. A viewmodel-only offset does not affect server contacts. A world pass
draws the detached original mesh using captured release orientation plus local spin. GUI/ground/
fixed retain the core held model.

Focused checks include a separate JDK+existing-JOML-only process: real NTSC ISO validation/shared
cache -> original clock -> all left/right/default/slim rigs -> slam/throw motion/contact/catch.
This is not in-game rendering/gameplay acceptance. T14 still verifies exact-tree client/dedicated
startup, missing-data fallback, real input/network/permissions/combat/crate behavior, observers/
late join/equip/death/dimension changes, actual arm/body/armor/grip/proxy visuals, reload and regions.
No full-suite, Minecraft-runtime or owner acceptance result is inferred from headless tests.

## Correction measurements and remaining acceptance

Real NTSC data/native model tests reproduced a baseline torso-only waist separation of0.52718
blocks; shared-root seam separation is0, with maximum added native waist/neck error~1.04e-7.
Rendered grip/head versus authority differs by at most~1.96e-6 blocks over tested keys/rigs/yaws.
Normal-jump native-zombie AABB cases at yaw0/90 each have two contact samples, both in the
landing window. Side/height/edge/corner noncontact checks retain the original small radii.
These are headless geometry measurements, not live mob damage, armor, plugin or visual acceptance.

Source sequence10 genuinely deforms: peak grip/head distance1.81484 blocks and mesh span2.25316,
versus held grip/head~0.43. No duplicate class-scale multiplication was found. The action-only
deformation parameter remains **1.0**, explicitly owner-accepted as a known limitation; proposed0.4 (~0.98 peak
grip/head) is not applied. Do not attribute all previous misses to the handle size.
T14/owner must still accept actual anatomy/grip/layers, combat/protection/native hurt, crate
transactions and multiplayer on the exact corrected commit.
