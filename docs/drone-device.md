# Drone Device

The base **Drone Device** is `racmc:drone_device`; one use spends one
`racmc:drone_device_ammo` round to fill the owner's vacant drone slots, up to
six. Use the device in the main hand. Creative spends no ammo. An empty
reserve, full swarm, blocked release, cooldown, or rejected deployment
creates no paid drones. Once released, the class-479 drones operate
independently of the held slot.

## Retail behavior and Minecraft rules

The pinned [PAL launcher and drone update][pal] and [NTSC behavior and
class trace][ntsc] agree: item 24's activation fills the missing slots for
one ammo, origin ahead and above Ratchet, six-way orbit near his feet,
single target assignment per update, view-independent flight after lock,
bounded contact, and fading on a creature hit or enemy strike. The
nearest eligible target goes to the nearest free drone. Retail searches
enemy classes 5/7/8 within 4/5.3/6 units with clear lines; world crates
are not receivers. The Drone Device has no throwing reticle or held fire
update. Original activation comes from equipping in Quick Select, selecting
in the Gadgets menu, or purchase.

Minecraft maps this to explicit main-hand Use; obtaining or merely
selecting the item doesn't spend a round. The server verifies the
hand, identity, inventory, spawn volume and every join before committing
one round from offhand first, then main inventory. The cooldown is 8
ticks. Each drone is transient, has a 30-second lifetime and short fade,
and is removed on owner invalidation, discontinuous travel or unsafe
world boundaries. The owner can replace vacant slots without resetting
surviving lifetimes. Lifetime and collision handling are Minecraft
adaptations; the retail update has no elapsed-life branch and its
camera-dependent stuck teleport is omitted.

Living candidates are hostile mobs or mobs attacking the owner within
4 blocks. An opposing player must have recently hurt the owner and
still pass server PvP, team, spectator and invulnerability checks.
Owned pets, allies and passive bystanders are not hostile receivers.
Within 6 blocks the guard can intercept
vanilla arrows, spectral arrows, fireballs, small fireballs, shulker
bullets and wither skulls actually travelling toward the owner from an
eligible attacker. The query admits at most 48 candidates; no more than
one new lock is assigned per owner tick. Terrain, falling blocks and
unloaded boundaries constrain both pursuit and swept contact. Projectile
intercepts sweep the drone and the incoming projectile in the same step. A drone
spends itself on one contact. After the native projectile impact event,
living receivers take at most **7.5 pre-mitigation HP** (`1 × 5 × 1.5`)
via vanilla attributed thrown damage; shield, invulnerability, PvP
and damage hooks retain their normal behavior. An allowed intercepted
projectile is removed without its impact action. The strike's visual
burst deals no area damage. As a Minecraft adaptation, one newly deployed
drone may intercept the explicitly aimed, visible RaC crate within the
same six-block guard envelope. It must physically contact the crate in
flight before protected removal or short-fuse arming.

## Original local media and economy

The supported NTSC-U v1.00 and PAL v2.00 Novalis data define retail
item 24, held class **483**, deployed class **479**, and ammo class
**1447**. The first authorized shop stock is Hoven (level 12).
The Minecraft shared preview kiosk exposes the usual stock row before
planet progression. Prices and amounts are retail:

| Purchase | Amount |
|---|---:|
| Drone Device, Gadgetron | 7,500 bolts; first fill 3 |
| Retail Persuader price | 5,000 bolts |
| Gadgetron refill, per round | 40 bolts |
| Owned-only PDA refill, per round | 100 bolts |
| Refill cap | 10 rounds |
| Ordinary ammo-crate pickup | 1 dedicated round per pickup |

Both named Creative entries use the imported item classes. The carried item
is a different class from the [Gadgetron monitor and weapon hologram][shop]:
both source vendor weapon contexts use **479**, and the source ammo
hologram uses **1447**. The placed Minecraft kiosk's existing shared
render path displays the monitor actor and does not add above-pad art.
Item 24's icon is **60024**, four 32×32 frames on both discs. The standalone item emblem comes from frame
**3** in the [equipped weapon HUD][hud]; shop and PDA keep the weapon and
ammo selection contexts (frames **0** and **2**). The ammunition item
renders the original class-1447 model in its first pose. The arms, HUD
emblem, meshes, texture and PCM are read from a verified local media lease
and decoded in memory.

Class 479's type-55 ribbons attach to joint lists `0 → 4 → 5` and
`0 → 6 → 7`. Its native strike helper emits spark and puff programs; the
Minecraft world pass adapts these to bounded depth-tested cards with the
original type-11 and type-8 textures (particle-bank slots 0 and 1).
The ribbons use slot 40. Class-479 one-shot audio is slot
0/2/3 (cues 169/171/172, acquired target) and slot 1 (cue 170, strike).
There is no retail activation-loop or authored class-483 launch sound.
Each admitted cue streams once through the decoded end sample. EOF leaves any
queued audio to finish; world exit or a media/resource change releases it
immediately. A cue declined by the local sound engine does not retain a voice.
The transient cue packet carries only presentation facts, and the entity
tracker carries transforms. Beam-explosion screen shake, dynamic lighting
and its standalone fireball debris are outside this renderer.

## Grip and deployment view

The accepted #64 Pyrocitor/Tesla work and #61 Devastator (`468bab8`)
establish separate hand-camera and palm transforms. Class 483's
measured front/rear grip axis is `+X` in the imported coordinate frame
(`X = -.164632…+.612813`). The root seats in the palm; the held model
is `.452` blocks long on the default `.9375` player model, including
the `.62` world-palm multiplier. Hand-camera scale is `1.18`, solved
against the projection. The hand-camera release sits at normalized
`(±.43, -.47)` before camera bob, and a short native-hand-compatible
take-out and deployment motion preserve the center.

The original shared Hologuise model has no Drone Device muzzle; the
Minecraft release point is placed on its measured forward edge
`(.606, -.024, .163)`. First person lifts that point from the hand
projection into the world projection at the accepted release depth.
Third person joins from the animated rendered palm and supports both
physical hands and skin arm widths. The mesh converges to the tracked
position within six render ticks. Obstructed joins, hidden or stale
hands, and late tracking start at the accepted world position instead.
Neither view can change spawn or contact authority.

## Headless verification

`DroneGeometryTest` covers orbit spacing, bounded pursuit, swept
contact and the cue codec. `DroneFitTest` covers world palm and the
two camera projections; `RealDiscDroneTest` supplies both fully verified
retail models and checks the indexed held silhouette at 60°, 70°, and
90° for 4:3, 16:9 and 21:9 with both hands, equip and deployment
poses. Its opt-in private pointers are `RACMC_DRONE_NTSC_PROPERTIES`
and `RACMC_DRONE_PAL_POINTER`. The disc test also opens each imported cue
through `DroneVoice` and verifies the format, exact PCM length and bytes,
one-shot EOF and voice release.
On the integrated catalog, `RACMC_DRONE_TEST_WIRING=1` also enables
`RealDiscDroneShopTest` to decode both regional monitor and HUD bindings.

The native fixture runs with the integrated registry/economy wiring:

```powershell
.\gradlew.bat --offline --no-configuration-cache -I src/test/fixtures/drone.init.gradle -I src/test/fixtures/integration.init.gradle "-PintegrationDirectory=<isolated test directory>" -PintegrationNamespace=racmc_drone runGameTestServer
```

Independent integrated client checks should compare Creative and hotbar
emblem, the vendor monitor/PDA tiles, both handheld views and skin arms at
the FOV/aspect matrix, visible spread from the held socket in motion, and
two-client acquisition/interception/audio. The headless checks do not
establish GPU appearance or sound audibility.

[pal]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/morphoray_chicken_and_drones.c#L2283-L2780
[ntsc]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/drone.rs
[shop]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/menus/vendor.rs#L1067-L1121
[hud]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hud.rs#L1464-L1486
