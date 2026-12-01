# Morph-o-Ray

Hold **Use Item** with `racmc:morph_o_ray` in the main hand. The weapon has no
ammo or refill. In RaC1, “Search the destroyed city” on Oltanis grants item 21
for free from world actor 1354, whose interaction gives the item and starts
scene 6. The mod has no Oltanis counterpart. The named weapon is available in
Creative; there is no Gadgetron kiosk/PDA offer, price, generated pickup or
unlock.

## Beam and conversion

- The original uses a short-range acquisition within 2.5 units and 60° of
  facing, then a 10° cone out to 8 units. The server uses an eight-block beam,
  aims from a handed muzzle, takes a direct intersection first, and retains
  an assisted lock only while its sight and range are valid. Terrain, falling
  RaC crates and intervening living entities can stop the ray. Both the eye
  and muzzle must have clear sight to an assisted contact. Crates and terrain
  are unchanged. The beam spends no inventory and restores normal walking
  input during native use.
- RaC1 uses creature target records with a current-health meter and drains
  three units per second; its weak records can morph in one sample. The mod
  admits ordinary, unprotected vanilla zombies, husks, creepers, spiders,
  cave spiders, silverfish and endermites. The last two morph in one accepted
  sample. Others use `ceil(current HP / 0.75)` admitted ticks, capped at 60.
  Players, tame and friendly mobs, bosses, unsupported types, and named,
  equipped, allied, invulnerable, persistent, leashed, mounted or
  script-marked mobs are excluded.
- The server checks the original draw gate after a main-hand equip
  transition (12 ticks from key time 6). It charges only while the same
  player, item stack, slot, dimension and target remain valid. A lost contact
  or target switch resets progress. Release, missed use ticks, death,
  holster, logout and dimension change end the pull. A denied conversion
  can retry after ten ticks of server time.
- The replacement is a persistent native chicken type. A serialized
  conversion posts `LivingConversionEvent.Pre` for that type; the native
  addition observes `EntityJoinLevelEvent`. The server verifies both sides
  and contact again before discarding the source and posting
  `LivingConversionEvent.Post`. A veto, wall, callback-invalidated pull or
  dimension change rolls back the staged chicken. The staged chicken cannot
  travel or be added a second time during the attempt. The source does not
  die or drop loot through conversion. The replacement uses the native
  chicken loot table when later killed. A conversion is deferred when
  twenty converted chickens are already loaded within sixteen blocks; the
  limit does not despawn earlier replacements.
- The replacement keeps native adult chicken dimensions, attributes,
  movement, collisions, leash, tracking and save data. It cannot be fed
  for breeding or lay eggs. It has no spawn egg or natural spawn rule.

## Original local media

Full-image-validated NTSC-U v1.00 and PAL v2.00 agree on item 21, holding
class 1, hero arm sequences 56/57/62, held class **185**, and chicken class
**270**. Class 185 has 23 joints, 2,001 regular triangles and five
sequences; class 270 has 43 joints, 524 triangles and four sequences. Creative
and hotbar display HUD **60021 frame 3**, the transparent active weapon
emblem. Models, emblem, effects and audio are loaded lazily from a verified
client media lease and held in memory. The native chicken renderer is used
while media is unavailable, and for native special rendering such as leashes,
name tags, outlines and death.

In the original grip, local `+X` is up and `+Z` is forward. From joint list
`0 → 1 → 22`, the idle source emitter is near
`(.149935, −.039866, .445677)`. The visible beam starts on the same axis just
ahead of the indexed center plate at `Z=.673660`. First person frames the
emitter at normalized screen coordinates `(±.43, −.42)` before native bob and
look lag. The model stays upright and the third-person model seats its
measured rear grip in the current palm with a separate `.62` world scale.
The early visual strip follows the rendered bore and blends to the accepted
line only after checking the join for collision. Its endpoint remains
server-owned. The original tube, helix core/glow, pulse and muzzle art come
from Novalis FX slots **13/14/16/8/11**. Source particle definitions
**5/53/78** provide the conversion flash, tip sparkle and travel sparkle.

Held class slot 0 plays cue **128**: intro grain 383, key-off at 30 native
240 Hz grain ticks, then repeating grain 385. The host fades the last 4 ms
of the intro before the original steady grain and preserves its repeat window
`[56, 11900)` relative to that grain. This approximates the original SPU2
key-off rather than reproducing its envelope exactly. The client keeps a
bounded spatial voice while it receives valid beam snapshots. Chicken slot 1
(cue **154**) and the white flash belong to an accepted conversion. The draw
uses class 185 slots 1/2/3 (cues **129/130/131**), at sequence-0 key16
crossings **8/34/64**. Client draw cues are local. Only the server’s S2C
`racmc:morph_o_ray_action` is needed for beam, stop and conversion
presentation. Native tracking handles the chicken.

## Checks and integration

Wire `MorphORayItem(Properties)` and `MorphORayChicken::createType` in the
common registries, both names in the language table, and the item in the
Creative weapon row. The chicken attributes self-register. Connect
`MorphORayAction::register` on the mod bus, and use
`MorphORayAction.installClient(MorphORayClient::accept)`,
`MorphORayClient::registerEntityRenderer`, and
`MorphORayClient::registerItemExtensions` in the client registration. No
common cache, network intent, mixin or catalog addition is needed.

`gradlew.bat --offline --no-daemon --no-configuration-cache test --tests *MorphORay*`
covers the payload and presentation geometry. To include both retail checks,
set `RACMC_P85_NTSC` and `RACMC_P85_PAL` from admitted local pointers in the
test process. The suite validates both full images, compares the source rows
and held geometry, and exercises both physical hands at 60°, 70°, and 90°
across 4:3, 16:9, and 21:9.

With the registration wiring in place, run the opt-in native probes via:

```powershell
.\gradlew.bat --offline --no-daemon --no-configuration-cache `
  --init-script src/test/fixtures/morph-o-ray/morph-o-ray.init.gradle `
  "-Pp85NativeDirectory=$freshPrivateDirectory" runGameTestServer
```

The native probes use a fresh synthetic world and server-side player
fixtures. They cover normal use, release, simultaneous/reentrant admission,
conversion and spawn veto then retry, collisions and protected entities,
dimension changes, native chicken persistence, pen collision, breeding,
eggs and loot. The fixture does not establish a real client handshake or GPU
appearance. T44 should compare both player skins and hands while aiming in
first and third person, including near-wall joins, and verify audio release,
reload and idle fallback on the integrated candidate.

[OpenRAC search, update and beam][pal-beam] · [OpenRAC replacement][pal-chicken] ·
[ReRAC ray and draw][ntsc-beam] · [ReRAC replacement][ntsc-chicken] ·
[ReRAC Oltanis pickup][oltanis]

[pal-beam]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/walloper_and_beam_effects.c#L1293-L1623
[pal-chicken]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/morphoray_chicken_and_drones.c#L576-L677
[ntsc-beam]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/morph_ray.rs
[ntsc-chicken]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/chicken.rs
[oltanis]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/oltanis_story.rs#L200-L242
