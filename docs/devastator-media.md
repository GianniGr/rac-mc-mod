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

The class-157 idle muzzle is at approximately `(0.213378, 0.000053, 0.968142)`
in imported Y-up axes with bore along **+Z**. First person uses this socket to
fit both physical hands in camera space. Third person uses Minecraft's native
arm socket and two-handed hold when the off hand is free. An accepted launch
or owner-observed dry attempt can blend from take-out into the held pose. The local item-only
recoil uses Ratchet's authored standing sequence **54** or the moving layer's
single authored key **73**, retargeted through the original hand attachment
(list 0, joint 56). It does not replace the Minecraft player skeleton. The fit,
movement selection and blend are Minecraft adaptations. They do not determine the
missile spawn point, path or collision.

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
The trail samples only positions between tracked entity frames. Block blast
streaks use the accepted contact plane, and every blast starts at the accepted
contact point. The existing effect renderer supplies projection, filtering and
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
- Live first-/third-person fit, GPU appearance, audible playback and two-client
  event delivery need the project's independent and owner checks. CPU pose and
  original-media tests do not establish those outcomes.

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
