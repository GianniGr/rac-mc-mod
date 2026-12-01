# Glove of Doom

Use the Glove of Doom in the main hand to cast a canister. It bounces, settles
and lets out four Agents of Doom, one at a time. Agents seek hostile creatures
and otherwise follow their owner. They detonate on contact, on qualifying damage,
in water or lava, when stuck, or after 60 seconds. A canister that hits fluid
pops and releases no agents.

## Original source and Minecraft behavior

Both validated retail releases identify base item **20**, wearable class **229**,
canister **230**, Agent **186**, ammo **223**, and HUD icon **60020**. In the
Novalis overlays, glove/canister/agent updates are at `0x2de948`/`0x2df958`/
`0x2d6e40` (PAL) and `0x2dd6c0`/`0x2de650`/`0x2d5c10` (NTSC-U).

- The [PAL glove and agent updates][pal] and [NTSC glove][glove],
  [canister][canister], and [agent][agent] describe the release, bounce, cap,
  stagger, search and blast. Both original launches are short (2.5/3.5 source
  units in neutral/aimed use); Minecraft uses the aimed look direction, class-229
  handed palm, and source gravity at 20 Hz. Like the Bomb Glove, cast commits at
  native use tick six, and a held button does not repeat the cast. Empty cast
  plays the original click; blocked or denied spawn does not spend ammo.
  One committed cast charges one dedicated round, offhand first. Creative
  casts for free. The cooldown is seven ticks (20 original counts rounded up).
- A resting canister's four release edges are 3, 6, 8 and 11 ticks after opening
  (eight original counts per agent). It retries at five-tick intervals if the
  cap is full or an agent cannot be admitted. Minecraft scopes the original
  eight-agent limit to each owner, with 64 agents per dimension, two active
  canisters per owner and sixteen per dimension. A canister cannot outlive ten
  seconds. Deployments are transient: no forced chunks, no save/reload transfer,
  and no remaining damage after an owner leaves, dies, changes dimension, goes
  spectator, or moves beyond 48 blocks.
- Vanilla navigation and short jumps replace the retail terrain walker and
  carrier scripts. The search stays within 40 blocks and favors closer agents'
  targets, with visible terrain and height costs. Player characters are excluded
  from autonomous acquisition. Class 186's authored forward is +X in the
  imported mesh. Walking, running and airborne poses face their displayed
  travel; a stationary Agent uses its interpolated native steering yaw.
  The one-block blast uses normal PvP and
  friendly-fire permissions and skips the owner, allied mobs and pets, and all
  Agents of Doom. The original 3 damage uses the existing arsenal conversion
  (22.5 HP before native mitigation), applied once per admitted blast.
- Grounded and falling ordinary RaC crates go through the shared protected
  reward path, including `BreakEvent`. Within the same loaded, visible blast
  radius, an accepted red crate contact starts or shortens its fuse. Vendors,
  vanilla TNT and other terrain are unaffected. The canister itself deploys
  the agents; it does not damage receivers or pay crate rewards.

## Stock and art

The original boot and kiosk rows agree: **7,500** bolts to buy, initial fill
**3**, cap **10**, pickup **1**; ammo costs **40** at Gadgetron and **100** in
the PDA. Gadgetron preview availability replaces planetary progression and the
catalog has no Persuader discount (the retail alternative is 5,000). The PDA
offers ammunition only for an owned glove. Ordinary ammo crates use the shared
owned-ammo picker; dedicated ammo can exceed the shop cap in inventory.

Inventory, Creative and hotbar slots draw the original glove and class-223
ammo models. HUD frame **3** is the retail transparent active emblem.
Gadgetron uses the framed weapon and refill tiles **0** and **2**; the PDA
uses the refill tile.
Retail media and decoding stay local and in memory. The original cue map is
glove slot 0 → **151** (dry), Ratchet slot 26 → **42** (release), Agent slot 0
→ **132** (blast). Model motion uses the imported glove equip and Agent
idle/run/leap/land sequences. The canister glow, pop, blast and landing
marker reuse original particle slots **0**, **1**, **7**, reticle FX **17/18**,
and burst/debris classes **1192/122**. Flash/puff geometry, blend, fading and
motion are adapted to Minecraft's depth-tested world rendering. The retail
dynamic light field, screen shake, surface material table and carrier motion are
not reproduced.

## Held fit and verification

The class-229 cuff-to-fingers axis is `+Z`, with `+Y` dorsal. The measured
idle span along `Z` is about `.515` source units. Joint list `0 → 1 → 2` with
the converted local offset places the carried canister at
`(.028774, −.093042, .285872)`. The camera fit positions the right/left wrist
near `(±.62, −.51)` NDC before vanilla bob, while world carry uses a `.94`
palm scale (about `.45` blocks long on a default `.9375` avatar). The
third-person socket follows the actual animated Steve/Alex arm. The visible
skin and sleeve end at the fitted cuff on the physical hand.
Minecraft shows the loaded canister in first person. A short visual blend
joins the visible screen release to the authoritative projectile path when the
join is clear, and uses the native location otherwise.

Headless checks cover both retail sources, hand projection across 60°/70°/90°
at 4:3, 16:9 and 21:9, both physical hands and both player skin shapes, staged
release cadence, contact geometry, limits, permit cleanup and catalog rows.
T44 still needs live cast/handoff, arm and sleeve clipping, cue and VFX
appearance, protected grounded/falling crate contact, native mob navigation,
and observer/PvP/owner lifecycle checks.

[pal]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/trespasser_and_throwing_gloves.c
[glove]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/gloves.rs
[canister]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/doom_canister.rs
[agent]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/doom_bot.rs
