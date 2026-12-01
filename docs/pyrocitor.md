# Pyrocitor

The base weapon is `racmc:pyrocitor` (single item). Its dedicated fuel is
`racmc:pyrocitor_ammo` (stack 64). Gadgetron/PDA, inventory grants, caps and
crate pickup routing are shared arsenal contracts: first fill 120, carry cap
240, and 20 per pickup. A stack already in inventory is counted by item identity,
including offhand once.

## Held fire and contact

The native Use binding carries main-hand intent. The server captures the exact
weapon stack, selected slot, world and mode. It admits a sample immediately on a
valid press, then once per held tick. Fuel is reserved offhand-first and
committed before contact or presentation. One round buys one window at the
original 10/60-second rate: Minecraft charges on accepted held ticks
`0, 4, 7, 10, 14, 17, …`. Creative pays no fuel. The last prepaid window may
finish; an unpaid window ends the session and plays the empty cue once.
An initially empty held press also clicks once and needs a new pull after
release. A blocked nozzle rejects the first sample, or ends the active pull,
without charging for the rejected sample. A missed use tick, release, stack or
slot change, death, logout or world change ends its session. The client restores
normal walking input only while native main-hand Pyrocitor use is active, with
the Blaster's existing sprint conditions.

As a Minecraft adaptation, the original short, wall-limited contact is a
six-block stream from the server muzzle with a narrow swept contact region.
Eye-to-nozzle collision rejects admission.
The first solid surface limits the sweep, and a second collision check to each
target point prevents the stream's width from reaching around a wall. It renders
short of the wall. A directly contacted ordinary registered crate, grounded or
falling, uses the shared protected reward path, including `BreakEvent`. The
same accepted contact starts or shortens the normal short red-crate fuse.
Each sample captures its contacts before callbacks. Delivery checks that the
same pull is still current and that each original target remains valid and
visible. A callback that ends the pull stops further contacts and suppresses
that sample's presentation; the committed fuel charge stands.
Contact leaves generic terrain and vanilla TNT alone. Living contact uses
attributed native fire damage, with the
original base value **1 × 5 × 1.5 = 7.5 HP** applied once before vanilla defenses,
hurt cooldown and damage events. The owner is excluded; other players must
pass the server PvP and team checks. As a Minecraft adaptation, an accepted
hit that applies damage (including absorbed damage) sets eligible surviving
targets alight for at least 40 ticks (two seconds), preserving longer fire.
The exact pull and contact must still be valid after the hurt callbacks.
Fire-immune, fire-resistant, protected and denied targets do not ignite.
The original source includes moving flame spheres; Minecraft applies them as
paid contact samples and leaves only a brief visual tail on release.

## Source evidence and presentation

Reference profile: Novalis, checked by full-image validation against NTSC-U
v1.00 and PAL v2.00. The [OpenRAC PAL update][openrac] and [ReRAC Novalis
update][rerac] corroborate held fire, periodic fuel use, nozzle joint list 0,
wall clipping, type-12 flame, the empty cue and the loop handle lifetime.
The class, overlay, boot, HUD and bank records below agree on both discs:

- Item **16**, weapon **176**, ammo **214**, icon **60016** (five 32×32 frames,
  starting at frame table index 57). Kiosk uses frames 0/2 for weapon/ammo and
  the ammo HUD uses frame 3. Novalis first stocks the original item; original
  weapon prices are 2,500/1,250 and refill prices are 1/5 in kiosk/PDA.
- The weapon is a 22-joint gadget; idle sequence 1, nozzle chain `0 → 17`.
  The normal high-LOD mesh has 1,317 vertices/1,472 triangles with one 128×128
  texture. The independent ammo class has 234 vertices/300 triangles and one
  64×64 texture. The held pilot is original class **179**. The flame uses
  particle definition **12** entries 0–7 (textures **12–19**) plus definition
  **24** entry 0 (texture **32**) for its additive puff. No vanilla flame
  substitutes for those textures. The handheld model uses the normal mesh;
   its two source metal packets and retail pilot texture scrolling are outside
   this renderer.
- For kiosk art, item 16's monitor (stride `0x30`) draws class 176 at rotation
  `(0, −1.57, −3)`, offset `(−3.4, −2.15, −0.15)` and weapon-row Z adjustment
  `0.12`. The independent above-pad weapon actor (stride `0x30`) uses post
  `(0, 0.4, 0)`, rotation `(0, −π/2)`, offset `(−0.3, 0, 0.05)`. The ammo actor
  (stride `0x40`, class field `+0x20` = **214**) uses rotation `(0, 0)` and
  offset `(0, 0, −0.2)`. These are original source axes.

| Class 176 slot | Cue / grain | Event |
|---|---|---|
| 0 | 116 / 371 | Empty press and depletion; no loop |
| 1 | 117 / 372 | Held fire (`flags=4`); intro then repeat samples `[6692, 25928)` |
| 2 | 118 / 373 | Equip sequence 0, key16 `8` |
| 3 | 119 / 374 | Equip sequence 0, two crossings at key16 `208` and `224` |

Draw audio is personal and follows a server-observed main-hand item transition.
The two slot-3 crossings reach distinct Minecraft ticks (4 and 5 after the first
cue); swapping away cancels remaining draws. Initial login, respawn and
world observations seed silently. The loop is positioned at the accepted muzzle.
Tracking clients, including the shooter, can start a voice from a current sample;
refreshes never stack or replay a voice that is playing. STOP closes the matching
voice, and three ticks of accepted-sample lifetime bound lost STOP packets.
After loss, only a fresh accepted sample can retry. A later pull has a new
session. World, resource or media changes stop voices and clear pending graphics.
Decode runs on a bounded worker under the local verified media lease and neither
audio nor graphic data are sent by the server.

## Held fit and visible flame

The class-176 idle mesh has a forward `+Z` bore. Ratchet's Pyrocitor stance
(`ratchet_sequence_51`, grip joint 56) maps local `+X` upright and local `+Z`
forward. In the converted idle mesh, nozzle joint 17 is at
`(.196024, .000010, 1.120049)`; indexed barrel-face vertices reach `Z=1.221313`.
Keep the class-179 pilot at the joint and start the active stream at the barrel
face, `0.101264` source units farther along the bore.

The hand-camera fit places the lip at normalized screen coordinates
`(±.41, −.44)` before vanilla bob and look lag. It fits the rear housing
against the lower corner for each physical arm using the current hand
projection. The third-person fit seats the grip at the animated palm,
restores the measured grip roll, and points along the player's interpolated
aim. Its native standing length is about `0.804` blocks. With an empty or
fuel-only offhand the player uses a two-arm hold; other offhand items keep
their own pose.

The world pass lifts the first-person lip and bore using the hand and world
projections, or uses the nozzle captured from the third-person item draw.
The jet runs straight from the rendered lip to the accepted endpoint when the
bore is aligned and both the muzzle-to-lip and lip-to-end paths are open.
Otherwise it draws the accepted line directly. Client collision can shorten
that line and suppress any card that intersects a solid. Card widths stay
within the paid near and far planes, including on an angled lip-to-end line.
Each shooter displays only the latest accepted sample; its fade keeps the
last usable socket once the sample stops tracking the pose.
Overlapping depth-tested cards use the original eight flame textures and
additive glow, covering an open six-block span on its first visible frame.
Texture motion is paced from the original `16/3` units per second; a
seven-tick visual lifetime bounds the fade. Reach and contacts come from the
server, and missing art produces no substitute jet.

## Headless checks

`PyrocitorGameplayTest` covers the shipping constructor signature, wrong
ammo rejection, shared fuel timing, six-block contact and wire bounds, damage
acceptance, and the post-hurt ignition guards. `PyrocitorPresentationTest`
covers loop refresh/dedup, late observation,
timeout, retry, STOP ordering, reload fence and the repeated equip slot. The
optional `RealDiscPyrocitorTest` uses `RACMC_P66_IMAGE` and
`RACMC_P66_REVISION` to verify one exact release, import the shipping product,
check source placement/economy/HUD/equip records, and read the original PCM
intro and loop seam in memory. `PyrocitorJetTest` checks straight coverage,
fractional timing, wall and card limits and muzzle projection;
`RealDiscPyrocitorViewTest` checks the measured
source geometry and textures on that same release. It projects indexed
triangles for both hands at 60°, 70° and 90° across 4:3, 16:9 and 21:9: the
held mesh occupies 4.35–7.06% of the viewport and leaves the aim center open.
It also checks the standing third-person wrist on both player models and
verifies that both perspectives draw straight from the posed lip to the end of
the open paid span.
Live framing, texture blending and occlusion, audible playback, actual native
item use, protected world contacts, and two-client playback require independent
runtime verification in an integrated world.

[openrac]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L2354-L2537
[rerac]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/pyrocitor.rs
