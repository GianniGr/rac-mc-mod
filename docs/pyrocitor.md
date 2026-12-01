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

Minecraft maps the original short, wall-limited contact to a four-block stream
with a narrow swept contact region. Eye-to-nozzle collision rejects admission.
The first solid surface limits the sweep, and a second collision check to each
target point prevents the stream's width from reaching around a wall. It renders
short of the wall. A directly contacted ordinary registered crate, grounded or
falling, uses the shared protected reward path, including `BreakEvent`.
Each sample captures its contacts before callbacks. Delivery checks that the
same pull is still current and that each original target remains valid and
visible. A callback that ends the pull stops further contacts and suppresses
that sample's presentation; the committed fuel charge stands.
Contact never arms an explosive crate, alters generic terrain, or ignites
blocks or entities. Living contact uses attributed native fire damage, with the
original base value **1 × 5 × 1.5 = 7.5 HP** applied once before vanilla defenses,
hurt cooldown and damage events. The owner is excluded; other players must
pass the server PvP and team checks. The original source includes moving flame
spheres; Minecraft applies them as paid contact samples and leaves only a brief
visual tail on release.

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
  this renderer. Minecraft's hand fit and flame interpolation are local
  presentation adaptations.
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

## Headless checks

`PyrocitorGameplayTest` covers the shipping constructor signature, wrong
ammo rejection, shared fuel timing, contact geometry and the accepted-action
codec. `PyrocitorPresentationTest` covers loop refresh/dedup, late observation,
timeout, retry, STOP ordering, reload fence and the repeated equip slot. The
optional `RealDiscPyrocitorTest` uses `RACMC_P66_IMAGE` and
`RACMC_P66_REVISION` to verify one exact release, import the shipping product,
check source placement/economy/HUD/equip records, and read the original PCM
intro and loop seam in memory. Rendering, audible playback, actual native item
use, protected world contacts, and two-client playback require an integrated
world with shared registration and independent runtime verification.

[openrac]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/visibomb_and_pyrocitor.c#L2354-L2537
[rerac]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/pyrocitor.rs
