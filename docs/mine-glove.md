# Mine Glove

Use the **Mine Glove** (`racmc:mine_glove`) in the main hand to lob one
mine. The sixth native use tick releases it; letting go before then cancels
the throw. Holding Use does not repeat. Survival and Adventure consume one
`racmc:mine_glove_ammo`, offhand first. Creative needs no ammo. The server
owns the aim, ammunition, deployment, movement, contact and damage. An
obstructed cast tries a shorter eye-side socket; if that is also blocked
there is no throw, and a refused entity insertion refunds the reservation.

## Retail gameplay and Minecraft fit

- Both releases use base item **17**, glove class **190**, mine class **74**
  and pickup class **225**. The intended lob uses a 45° vertical component,
  original gravity `9.8` and up to six blocks of aimed reach. Minecraft uses
  the server eye's aim in either view and the Bomb Glove's mirrored world
  palm as the preferred release origin. The soft upward-floor bounce loses
  energy; a mine arms when it settles. A hard wall or valid direct contact
  detonates, and a mine still out when its arming clock expires after two
  seconds detonates in place. Water entry leads to a separate non-damaging
  water burst.
- A landed mine waits while it has support. An admitted target within
  1.5 blocks detonates it; otherwise it can seek the nearest visible eligible
  creature within about four blocks and two blocks of height. It accelerates
  toward four blocks/second. It can go back to flight if the support or
  target goes away. A seek lasts at most ten seconds; an owner close to a
  resting mine pushes it aside without taking damage. Each owner has up to
  eight deployed mines in a dimension; the oldest retires harmlessly. The
  roster and pending states are saved without forcing chunks. A mine cannot
  deliver gameplay damage when its owner is unavailable.
- The dry blast uses a two-block radius and native damage events. Three
  retail damage units map to 22.5 HP before native mitigation. The direct
  contact and area hit are deduplicated; terrain occlusion, owner exclusion
  and native PvP/team admission apply. Grounded and falling RaC crates use
  the appropriate protected `RangedCrateHits` paths, including `BreakEvent`.
  Red RaC crates use their existing ranged-contact fuse rules. The mine never
  creates a vanilla terrain explosion.
- This is the base Glove. The original targets, moving platform inheritance,
  Taunter interaction, Gold branch and Ratchet bone animation have no matching
  Mine Glove gameplay in this integration. The Minecraft clock is 20 Hz;
  cast and armed poses, launch wall fallback, per-owner cap, and line-of-sight
  protections are adapters.

## Gadgetron, PDA and ammo crates

Both validated boot tables first stock item 17 on **Rilgar** (level 5).
Gadgetron charges **7,500** bolts (**5,000** with the Persuader in the retail
game), fills to **25**, and sells individual mines for **5**. The owned-only
PDA refill is **15** per mine. Both purchase surfaces cap at **50** including
offhand. In Minecraft this is a labeled **Gadgetron preview availability**
offer until Rilgar progression exists; there is no Persuader detector.
Ordinary ammo crates can pick class 225 for an owner after the original
owned-ammo candidate check, including the below-cap preference, and a Mine
Glove pickup supplies **5**. The existing Minecraft ordinary-crate policy
spawns one pickup and only shop refills enforce the inventory cap.

## Local presentation and fit

Retail HUD code calls `GetIconFrame(itemIcon, 3)` for the active weapon,
separately from the panel and digits. Class 190's item definition points to
**60017**; the active weapon emblem is its transparent frame 3. Both
discs decode 333 clear, 109 partially transparent, and 582 opaque pixels,
ARGB SHA-256 `1612c822c4c0f0bfb43b1425b5072fba292b5893546e3e5e7b3be2c1076479b3`.
Inventory, Creative and hotbar slots draw the class-190 glove and class-225
ammo as 3D models. Gadgetron retains frame 0 for the weapon and frame 2 for
ammo. Both discs give the shop the same class 190 sequence-1 pose and
class 225 mesh.
The source monitor rotation is `(0, 0, 2.8)`, offset `(.3, −.1, −.02)`
with row-Z adjustment `.05`. The weapon hologram's Y rotation is π/6
with offset `(1, −.05, .2)`; the rigid ammo hologram has zero rotation and
offset `(0, 0, −.2)`.

The original right-hand glove copies Ratchet's hand joints. The Mine Glove
uses list 0 (`0 → 1 → 2`) and the held mine's own X-axis half-turn; class 190's
converted neutral joint is `(0.018774, 0.000010, 0.169936)`, with about 19.1°
rotation about +X. The converted source offset `(0, −0.02, 0.09)` puts
the loaded prop at `(0.018774, −0.048335, 0.248438)`. The unposed normal mesh
is 826 triangles, measuring approximately `0.378 × 0.246 × 0.590` units.
The original hides the held mine in its first-person view; Minecraft still
shows the glove and the ground landing preview. The standard/slim world
wearable scale is `.75`/`.63` along the arm, centered for the two vanilla
palm widths with independent depth. The visible skin and sleeve end at the
existing fitted opening on either physical hand. The hand-camera
uses a separate `1.10` scale and model-specific off-center fit, mirrored for
either physical hand. A CPU raster of indexed geometry on both discs spans
**4.73–20.83%** visible viewport coverage over 60°/70°/90°, 4:3/16:9/21:9,
and idle, equip, windup, release and recovery samples, with the reticle clear.
Camera bob, look lag and native rendering still need a live check.

The visible early flight converges onto the accepted mine position over the
first four client ticks. It uses the lifted hand-camera origin or the
rendered world palm. If the hand is hidden or the join would pass through
terrain or a registered falling crate, or the server admits the shorter
obstruction fallback, the renderer uses native tracking.
It does not move the damage, collision or sound origin.

Local-only, in-memory imports supply class 190/74/225 textures, the equipped
emblem, retail throw voice (class 0 slot 26, cue **42**), dry click (190/0,
cue **137**), acquire and moving seek loop (74/0–1, cues **85–86**, repeat
samples `[28, 19404)`), detonation (74/2, cue **87**) and pickup (213/0,
cue **149**). The accepted effects use original dry type-16 textures
**30/31/29**, air type-8 puffs and type-11 sparks, water type-34/35 and
sparks, plus original reticle FX
slots **17/18**. Minecraft adapts the effect geometry, counts and timing;
retail dynamic lights and screen shake are not submitted. Missing media
leaves native gameplay available and provides no placeholder original art.

Pinned sources:

- [OpenRAC Mine Glove update](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/trespasser_and_throwing_gloves.c#L763)
  and [retail equipped HUD](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/weapon_hud_and_counters.c#L2282-L2323).
- [ReRAC release and aim](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/gloves.rs#L486-L535),
  [landed and seeking mine](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/mine.rs#L1-L57),
  [Gadgetron / PDA](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/vendor.rs#L178-L195),
  and [ordinary ammo selection](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/pickup.rs#L253-L299).

## Verification

The optional both-disc fixtures take the private
`RACMC_MINE_NTSC_PROPERTIES` and `RACMC_MINE_PAL_POINTER` environment
variables. Run `gradlew.bat --offline test --tests *MineGlove*Test` with
the two registered pointers available in place. The fixture logs source
measurements, never ISO paths or asset bytes. `RealDiscMineGloveShopTest`
requires shared offer registration.

For the ISO-free native seam, use a fresh registered private runtime:
`gradlew.bat --offline --no-configuration-cache --no-build-cache --project-cache-dir <private-gradle-cache> -I src/test/fixtures/shop/shop.init.gradle -I src/test/fixtures/mine-glove/mine-glove.init.gradle -PmineGloveTestDirectory=<private-directory> runGameTestServer`.
To keep NeoForm's `downloadAssets` task offline, stage the already-generated
`minecraft_assets.properties` descriptor at `build/moddev/` under the fixture
directory and add `-x downloadAssets`.
Assert the `p76mine` test count and outcomes; the Gradle process can exit
zero without a native test run. The native fixture declares a synthetic
connection's channels, so it does not prove a two-client login handshake.
With the P76 shared overlay, offline Corretto 21 ran **20 focused JUnit
checks** (including both regional presentation and shop checks) and **4
native GameTests**: cast/payment, landing and seeking, protected crate
reward, and Gadgetron/PDA stock.
T44 still needs the integrated-tree run, two-client tracking and visual/audio
checks of both hands, skin shapes, cast obstruction, and previews.
