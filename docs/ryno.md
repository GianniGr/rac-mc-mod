# R.Y.N.O.

The base launcher is `racmc:ryno` (**R.Y.N.O.**, stack 1); a round of
`racmc:ryno_ammo` (**R.Y.N.O. Ammo**, stack 64) buys a seven-missile salvo.
Both are named Creative entries. In the original game the **Shifty Salesman**
on Rilgar (Blackwater City) sold item **23** for **150,000 bolts**, including
the original first fill of **25** rounds.

## Acquisition and ammo

The Rilgar visit covers the [hoverboard course](rilgar-race.md); Shifty is placed
using **Shifty Salesman Spawn Egg** from the Creative Spawn Eggs or RaC tab. Use
it on the top of a solid block with clear, dry space above it. The seller remains
in the world across sales and saves;
a Creative attack removes him. In Survival or Creative, use the seller with
your main hand and explicitly confirm his server quote. The complete sale costs
**150,000 bolts** and delivers **one launcher and 25 additional rounds** in
either mode. A launcher in your main inventory, hotbar or offhand blocks the
offer. Past purchases do not block another sale once you stop carrying a
launcher, including in worlds saved before this change. If either item won't
fit or the 25 rounds would exceed the 50-round cap, the sale is unavailable.

Quotes reserve nothing. They expire after up to 200 server game ticks or when
the conversation ends, and can be canceled before confirmation. The server
rechecks the same live seller, player and level, reach, line of sight,
balance revision and inventory fit before committing. Delivery and debit are
one server-thread transaction under normal play and save/restart; Minecraft's
separate player and world files do not provide crash-atomic saving.

Gadgetron and the PDA never sell the launcher or grant its original initial
fill. Both storefronts list the **ammo-only** refill when the player owns a
launcher in main inventory or offhand, including at zero ammo. The server checks
ownership when quoting and again when committing a purchase. The prices are **20/50** bolts per round
(Gadgetron/PDA), against a **50-round** inventory cap. The original pickup row
contains one round; this ammo is excluded from the ordinary RaC ammo-crate pool.

## Fire and contact

Press **Use Item** in the main hand. The server admits one pull when the
launcher is ready, at least **7 game ticks** after equipping. It reserves one
dedicated round offhand-first (Creative pays nothing) and commits only after
the first missile is accepted into the level. An empty press is silent. The
seven shots occupy ticks **0, 3, 6, 9, 12, 15, 18** relative to the accepted
pull, followed by **20 ticks** of recovery. The first shot is admitted on the
press tick in Minecraft. Release does not stop or repeat a paid salvo. An
equipment-stack, selected-slot, game-mode or world change, death, or disconnect
ends its unlaunched remainder; the original blocked weapon swapping during the
salvo. Rejected first admission refunds the one reserved round. A later
rejection consumes only that already-paid salvo slot.

- The original searches from the barrel in an **80-unit** horizontal range
  with **97.3°** independent yaw and elevation limits. It uses a distance
  and angle score, a 20-count lock and a green marker. Its seven shots take
  barrel lists **1–7** in order. When the reserved target budget is exhausted,
  the later **100-unit** search can wrap around and excludes previously assigned
  targets, with a limited prior-target retry when no new target is found.
  Minecraft searches living, visible, damage-eligible mobs in loaded space,
  with line of sight from the launcher. It maps target-record health to a
  per-salvo budget using Minecraft HP. Player targets are never automatically
  acquired; physical player contacts still require PvP and team permission.
- Each class-**457** missile grows from quarter scale, accelerates toward
  **20 units/s**, begins steering after five source counts, and uses an
  accelerating center line, intercept steering and a bounded wobble.
  Minecraft runs three canonical 60 Hz simulation steps per server tick. A
  missile keeps only the target assigned at launch; loss switches it to
  unguided flight. Expiry at **250 counts**, leaving loaded/ticking space or
  the **200-block** horizontal owner limit, or losing the exact owner removes
  it quietly. The transient entity is not saved. A barrel obstruction is
  instead a paid immediate contact at the obstruction, subject to the same
  native projectile-impact hook.
- The original beam explosion has **zero damage radius**. The protected
  direct hit uses native projectile damage, from the original **3 × 5 × 1.5 =
  22.5 HP** before Minecraft damage mitigation and hurt cooldown. Only the
  nearest eligible direct contact is used. A contacted grounded or falling
  RaC crate follows the shared owner and `BreakEvent` checks. A veto still
  stops the missile. An accepted red impact schedules the red crate's own fuse.
  R.Y.N.O. adds no splash damage or terrain destruction.

## Original local media

The Novalis profile was checked in place on fully verified NTSC-U v1.00 and
PAL v2.00. The launcher is class **454**, 11 joints, one texture and 1,676 normal
triangles. Take-out is sequence **0** and the ready pose is sequence **1**.
The ammo prop in both the item and vendor rows is class **1438** (one authored
joint/key, two textures, 190 triangles); the actor row has source offset
`(0, 0, −.2)`. Class **457** uses its single posed key and 184 triangles, with
its nose along **+X**. Original assets are loaded through the client's current
verified media lease and held in memory.

HUD strip **60023** has four 32×32 frames, beginning at table index **62**.
The table pairs palette/image pages `5/34`, `6/116`, `7/35`, `8/117`. Frame
**0** is the original framed base weapon tile, **2** the ammo tile, and **3**
the standalone active HUD emblem. Both storefront rows use frame **2**.
Creative, inventory and hotbar use the posed class **454** launcher and
one-joint class **1438** ammo models. Frame **1** is an additional framed image; no separate gold
frame exists. The active emblem has **378** transparent and **105** partially
transparent pixels in both releases.

| Class slot | Novalis cue | Accepted presentation |
|---|---:|---|
| 454/0 | 157 | Take-out key16 **8**, Minecraft +1 tick |
| 454/1 | 158 | Take-out key16 **64**, Minecraft +3 ticks |
| 457/1 | 160 | Each accepted missile launch |
| 457/0 | 159 | Physical impact; one randomized bend and three tone layers starting at 0/20/50 counts at 240 Hz |

Flight uses type-4 smoke (particle texture **0**). Impact submits source
type-15 streak imagery (texture **7**), spark pairs, type-8 puffs (stored
frames **1–10**) and flash shell **112**. Acquired locks use FX slot **35**.
Sprite sizes, travel, batching and near-camera composition are Minecraft
adaptations; the PS2 shake, dynamic lighting, debris actor and secondary
streak splitting are outside this renderer. The original state-3 red
first-person marker is unreachable in base retail play; the mod keeps the
ordinary Minecraft reticle. The optional `ryno_event_v1` channel is
clientbound and carries accepted presentation edges only, with native
tracking for ongoing missiles and late observers.

## Dedicated Shifty sale fixture

The opt-in GameTest fixture uses the registered placement item, native actor,
server commerce payload dispatcher, vanilla inventory and normal world/player
saves. It needs no RaC disc or media cache. The test connection declares its
channels on an embedded transport; it does not negotiate a live client.

Use separate fresh private paths `$writer` and `$reader`. Put
`server-ip=127.0.0.1` and a distinct unused `server-port` in each
`runtime/server.properties`. For an offline run, copy this project's generated
`build/moddev/minecraft_assets.properties` to each private
`build/moddev/minecraft_assets.properties` before launching:

```powershell
$fixture = 'src/test/fixtures'
$scripts = @('--init-script', "$fixture/integration.init.gradle",
             '--init-script', "$fixture/shop/shop.init.gradle",
             '--init-script', "$fixture/shifty/shifty.init.gradle")
.\gradlew.bat --offline --no-daemon --no-configuration-cache -x downloadAssets @scripts "-PintegrationDirectory=$writer" -PintegrationNamespace=p104shifty -PshiftyStage=write runGameTestServer
# Require all six GameTests, P104 SHIFTY RESTART write PASS, and P104 SHIFTY LEGACY MARKER WRITTEN after normal shutdown.
Copy-Item -LiteralPath "$writer/runtime/world" -Destination "$reader/runtime/world" -Recurse
.\gradlew.bat --offline --no-daemon --no-configuration-cache -x downloadAssets @scripts "-PintegrationDirectory=$reader" -PintegrationNamespace=p104shifty -PshiftyStage=read runGameTestServer
# Require all six GameTests and P104 SHIFTY RESTART read PASS.
```

The writer saves a buyer who has set aside the launcher, then adds a legacy
`shiftyPurchase` flag to that synthetic world after shutdown. The reader checks
the saved seller and buyer's balance, ammo and account revision, rejects the
old token, and verifies a fresh purchase. Other cases cover both Creative tabs,
native Creative use and debit, live launcher ownership, replay and rebuy,
independent buyers, shared pose, full-bundle capacity and cap, cancellation,
lost reach or line of sight, and expiry.

## Held fit and socket alignment

Ratchet's persistent standing sequence **81** seats the class at hand joint
**56**. In the converted pose the grip **+X** points up (`Y=.99736`) and the
barrels point forward on **+Z** (`X=.99652` in the hero pose). The nine barrel
chains are `0 → 1 → (2…10)`; the idle lip plane at `Z=.986015` agrees with
the indexed circular faces within `.0002` source units. Moving presentation
keeps this grip while the Minecraft arm and body supply their native motion.

The first-person fit uses a separate **1.331491** hand-camera scale, 15° of
inward yaw and the midpoint barrel at normalized screen coordinates
`(±.46, −.48)` before camera motion. The projected idle mesh covers
**4.38–6.65%** of the viewport across both physical hands at 60°, 70° and 90°
vertical FOV and 4:3, 16:9 and 21:9 aspect ratios. The sampled take-out and
idle meshes clear the reticle. Third person uses the rendered native palm,
with a `.70` relative scale (about **.852 blocks** in the bore direction at
default player scale), a diagonally angled carry, and the interpolated look
direction on accepted fire. Holding with empty or ammo offhand uses the
two-arm pose; other held equipment keeps its own arm. The CPU check covers
both physical arms and both wide and slim arm origins.

The short launch join uses the **specific barrel from the tracked missile's
accepted launch**. It lifts the first-person hand projection with current
bob, look lag and world projection, or uses that frame's third-person palm
matrix. The projected exhaust starts at the barrel lip, then converges to the
native projectile in at most five ticks. Occlusion, a hidden hand, a missing
or stale edge, or mismatched direction falls back to native tracking. A
missile mesh intersecting a solid shape or falling RaC crate is suppressed
with its trail sample. Neither the join nor the media changes the authoritative
launch origin, payment or hit.

## T44 verification

Use the integrated tree with the shared registration, ammo-only `RYNO_AMMO`
offer (wire **11**) and shop art wired. `RynoGameplayTest` covers the codec,
initial vs. salvo target score and flight math; `RynoViewTest` covers launch
join and obstruction fallbacks. `RealDiscRynoTest` uses the private
`RACMC_P82_NTSC_POINTER` and `RACMC_P82_PAL_POINTER` pointers and checks
retail economy, timing instructions, pose and socket geometry, media decode,
and both-perspective transform measurements. `RACMC_P82_COMMERCE=1` enables
the catalog, quote and shop-presentation tests; it also runs the exact regional
shop art adapter in the two disc tests. On Corretto 21, using previously
prepared NeoForge asset metadata:

```powershell
.\gradlew.bat --offline --no-daemon --no-configuration-cache -x downloadAssets test --tests '*Ryno*Test'
```

For `RynoRuntimeGameTests` combine `src/test/fixtures/integration.init.gradle`
and `src/test/fixtures/ryno/ryno.init.gradle`, using a fresh private
`-PintegrationDirectory`. Before running offline, use the existing
`build/moddev/minecraft_assets.properties` to seed that private directory's
`build/moddev/minecraft_assets.properties`. The fixture covers the seven timed admissions after
release, payment and first-join veto, cancellation by holster, direct mob
contact without splash, and immediate protected crate contact. Synthetic
server players do not negotiate a real peer.

```powershell
.\gradlew.bat --offline --no-daemon --no-configuration-cache -x downloadAssets --init-script src/test/fixtures/integration.init.gradle --init-script src/test/fixtures/ryno/ryno.init.gradle "-PintegrationDirectory=$private" -PintegrationNamespace=p82ryno runGameTestServer
```

T44 should confirm on the consolidated tree that the catalog, packet codecs,
registry identities, ammo-crate pool and preexisting offers still agree.
Live verification remains for view feel and occlusion (including moving,
crouching, steep aim, both third-person cameras and a nearby observer),
original cue playback and launch effects, and late tracking on a second
client.

## Sources

- [OpenRAC PAL target and update][pal], including the seven-shot comparison
  despite the nearby comment, and [missile spawn/flight][pal-flight].
- [ReRAC Novalis update][ntsc], [missile flight/contact][ntsc-flight], and
  [Rilgar acquisition][rilgar]. The regional Novalis launcher updates are at
  `0x2e4e60` (NTSC-U) and `0x2e6238` (PAL); the class-457 updates are at
  `0x2e5a48` and `0x2e6e20`. Both retail instruction streams confirm
  the 9/7/60 fire counts and 457/250/5 creation and flight records.

[pal]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/morphoray_chicken_and_drones.c#L1635-L1953
[pal-flight]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/morphoray_chicken_and_drones.c#L1966-L2254
[ntsc]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/ryno.rs
[ntsc-flight]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/ryno_missile.rs
[rilgar]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/rilgar_story.rs#L1-L13
