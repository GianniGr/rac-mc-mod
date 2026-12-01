# Devastator presentation

The base Devastator uses the locally verified Novalis profile from NTSC-U v1.00 or
PAL v2.00. The client imports on its asset worker through a media read lease,
publishes for that lease generation, and keeps the optional assets in memory.
Invalid or unavailable original presentation does not affect gameplay or commerce.

## Roles

| Presentation | Original source |
|---|---|
| Held launcher | Gadget class **157**, 23 joints, muzzle list **0 → 1 → 21**; take-out sequence **0**, held sequence **1** |
| Gadgetron/PDA monitor and weapon hologram | Class **157**, sequence **1**; separate monitor and weapon placements with **0x30** stride |
| World ammo pickup and Gadgetron ammo hologram | Class **204**, with independent inventory/world and shop placement; the ammo hologram table has **0x40** stride |
| Tracked live missile | Core class **153**, source **+X** nose, drawn at twice its class scale as at original spawn |
| Shop icon | Item **11**, unsigned HUD icon **60011**: frame **0** for weapon, **2** for ammo. The original ammo HUD uses **3**. |

## Held scale and muzzle

The two verified regional leases produced the same measurements, using indexed
vertices of the neutral hero and the held launcher poses:

| Measurement | NTSC-U v1.00 and PAL v2.00 |
|---|---|
| Hero class 0, sequence 0, sole-to-crown Y | −0.030035725 to 1.378160357; height **1.408196092** source units |
| Hero list 0, joint 56, neutral position | `(−0.011198, 0.524391, 0.313043)` |
| Class 157, held extents X/Y/Z | `0.731606 × 0.570952 × 1.218761` source units |
| Class 157, X/Y/Z at Minecraft third-person held scale | `0.480116 × 0.374687 × 0.799812` blocks at default player scale |
| Class 153, doubled mesh about native flight origin | X **−0.412657…+0.435554**; maximum radial extent **0.178539** blocks |

Neutral Steve is **1.875 blocks** sole-to-crown, giving **1.331491 blocks per
source unit**. This matches the Blaster's effective first-person scale:
its `.55` item transform is multiplied by `1.875 / 1.408195999 / .55` in the
hand pass. Devastator keeps that hand-camera conversion. It no longer backs
off to fit the full mesh inside a `.86` NDC inset as in `d27c813`. The lip is
at `(±.38, −.47)` before hand bob; the closest fit allows the grip to crop at
the bottom/outside and keeps the rear clear of the near plane.

On both discs the visible indexed-triangle silhouette covers **3.34–6.55%**
of the neutral viewport (was **0.85–1.90%**) across both hands, vertical
FOV 60/70/90 and 4:3/16:9/21:9. The 70°/16:9 comparison is **1.23–1.28% →
4.77–5.12%** at lip depth **4.152 → 2.770** in hand-camera units. These are
CPU raster measurements after viewport crop, with the reticle clear.

Third person returns to the pre-`d27c813` carry scale: `.70` in the
native `.9375` player palm, or **.65625 blocks per source unit** at default
player scale. Its **.800-block** length is about **43%** of Steve's neutral
height (was **1.623 blocks**, about **87%**). It retains the player's attribute
scale, the corrected upright/bore basis, and the same rendered-lip capture.

The class-157 idle attachment (joint 21) is `(0.213378, 0.000053, 0.968142)`.
The joint's local +X points along the mesh's **+Z**. Indexed ring vertices
near that axis reach Z **1.07562…1.07563**, about **0.10748** ahead of the
joint. That positive-Z circular face is the muzzle. The visible lip follows
the posed joint and bore; the colored marking alone does not identify it.
Standing recoil sequence 54 at its first key maps the grip +X almost straight
up in the hero frame (Y component **0.99490**) and grip +Z nearly forward
(X component **0.99395**).

On `c334f68` the first-person hand transform turned the bore **+Z** into camera
**−Z** (forward), but put grip +X sideways instead of up. The old neutral
third-person crossbow carry bore still had an aim dot product of about **0.9506**
(about 18° off), so the front-facing third-person view could show the correct
end without the bore matching the shot. First person now carries the mesh
upright. Third person retains the exact rendered `ItemInHandLayer` palm from
either physical arm and takes the unmirrored bore basis from the resolved
head yaw/pitch. Both views apply the same authored take-out blend and local
recoil (Ratchet standing sequence **54** or moving sequence **73**), including
their effect on the lip.

The native missile center starts **0.33–0.77 blocks ahead of the eye plane**
along view aim, with no first-frame interpolation setback. Its doubled mesh
tail can still extend behind that plane on a steep upward shot. Body-forward
projection can also differ from eye-forward when head and body yaw disagree.
The source pivot and authoritative spawn therefore stay where tracking puts
them; neither the screenshot nor the tail extent establishes a server-origin
error.

## Accepted audio and effects

An optional clientbound payload carries accepted equip identity and tick, world
position, and missile identity and direction when applicable. Equip and dry cues
go to the owner; launches and contact blasts go to nearby observers. The
client rejects wrong-world, stale, and duplicate edges. Native entity tracking
supplies ongoing flight, including for a new observer, after the synchronized
acceptance flag confirms commit. Quiet removal ends emission without a blast
or stop cue.

| Accepted edge | Novalis source | Decoded samples |
|---|---|---:|
| Equip first, server age **+1 tick** | 157/2 → cue **95** | 10,192 |
| Equip second, server age **+6 ticks** | 157/3 → cue **96** | 13,328 |
| Eligible empty attempt | 157/1 → cue **94** | 8,708 |
| Committed launch | 157/0 → cue **93** | 16,912 |
| Accepted physical blast | 153/0 → cue **91** | 36,400 |

Both discs resolve these class slots through the L01 remap and the verified
`DAW` bank. The importer checks definition, cue, grain, note/fine, ADPCM span
digests and nonlooping PCM. No cue IDs or media cross the network. The five
clips share the existing client streaming budget. Equip start and unequip are
silent. Sequence 0 carries key-sixteenth triggers **8** and **136** and a
half-key rate on both discs. The NTSC source advance crosses them on advances
**2** and **18**; the server's +1/+6-tick presentation adapts those times at
20 TPS. Gameplay readiness remains a distinct +8-tick gate. Exact PAL retail
update ordering has not been traced.

The world presentation uses the imported smoke and spark references for muzzle
and flight (types **44**, **23** and **21**), accepted blast streaks, rings and
puffs (types **15**, **11** and **8**), and original flash shell class **112**.
The brief launch join requires both an accepted `LAUNCH` and its accepted,
live tracked missile. First person lifts the hand-pass lip and bore into
world space at native launch depth with the actual hand/world projections,
bob, look lag and item transform. Initial apparent missile scale follows that
projection and eases to the original doubled mesh. Third person and nearby
observers use the actual posed lip from that frame's held draw and retain the
doubled scale. At zero native travel the rocket tail touches the lip; its
visible center, heading and exhaust ease to unmodified native tracking within
six ticks and the bounded measured launch segment. If the socket is hidden or
the connecting path is blocked, presentation falls back to native tracking.
A launch-frame mesh whose bounds intersect solid blocks is suppressed along
with its trail sample, including when falling back. Close launch particles use
world depth and their motion stops at a blocking segment.
The large muzzle smoke remains third-person only. Audio and blast cues retain
their accepted locations.

Block blast streaks use the accepted contact plane, and every blast starts at
the accepted contact point. The existing effect renderer supplies projection, filtering and
blend states. Ring and puff colors come from verified overlay rows: the original
Devastator rows on NTSC, with byte-identical shared effect rows on PAL. Local
RNG, particle limits, source-to-client time, and render distance are presentation
adaptations.

## What remains open

- Both discs measure a separate class-157 metal packet (84 vertices, 88 decoded
  corners, selector −2). The held and ordered shop draws currently use the
  supported normal pass; the environment-mapped metal pass is not submitted.
- Original dynamic lighting, secondary smoke/splitting, camera shake, class-122
  fireball and lock-marker composition are not implemented. Frame 3 of 60011
  is identified, without a new HUD binding in this slice.
- Live owner retest: compare both physical hands in first person with varied
  FOV/aspect, bob and recoil. In both third-person cameras and on a nearby
  client, check the lip and first missile/trail segment while stationary,
  moving, crouched and pitching steeply. Include a shot by a wall and an
  immediate block hit. Regional asset and transform checks are headless; they
  do not establish GPU appearance, perspective feel or peer timing.

## Sources

R23 measured the model, shop, icon, key and sound records independently on both
supported revisions. R24 traced action admission and the distinction between
contact and quiet removal. Format and behavior references:
[OpenRAC `84bd565ff5d079384f1b673ac8e39ea3e06c68b7`](https://github.com/OpenRAC/rac1-decomp/tree/84bd565ff5d079384f1b673ac8e39ea3e06c68b7)
(`visibomb_and_pyrocitor.c`, `mine_bomb_and_debris.c`, `vendor_menu.c`) and
[ReRAC `ae1e3432a0d5e21bd08d3872d3b04afef98be666`](https://github.com/re-rac/rerac/tree/ae1e3432a0d5e21bd08d3872d3b04afef98be666)
(`hero/devastator.rs`, `hero/items.rs`, `moby_update/classes/devastator_missile.rs`,
`rc-formats/src/moby_anim.rs`, `menus/vendor.rs`). The Java implementation uses
format and behavior facts; all original media stays on the player's disc.
