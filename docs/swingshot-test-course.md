# Swingshot test course

The course is an optional Minecraft fixture for testing the Swingshot before Aridia or Kerwan.
It uses ordinary world blocks and two floating Versa-Targets: **Pull** (`racmc:swingshot_pull_target`,
RAC1 class 758) and **Swing** (`racmc:swingshot_swing_target`, class 803).

## Set up and play

1. In a disposable world, find a loaded area of open sky. As an operator (permission level 2),
   run `/racmc_swingshot_course install <x> <y> <z>`. The coordinates mark the start at feet height.
   The site needs clearance from offsets `(-10,-6,-4)` through `(39,10,9)` inclusive. Run the
   command from outside that space. The installer refuses a site with other blocks or entities,
   an unloaded chunk, or a world-border conflict. Rerunning at the same origin fills in missing
   course blocks while leaving intact placements in place.
2. Obtain the Swingshot in Creative and switch to Survival. Start at the center of the gray
   platform, `(x+0.5,y,z+0.5)`. Aim at the gold Pull target to the east and hold use through the
   pull. The cyan platform is the raised ledge.
3. Walk to the east edge of the cyan platform, aim at the first green Swing target, and hold use.
   Release on the forward rise. Aim at the next green target and use again in flight. Release
   toward the lime landing platform. The hay under the route softens a missed landing; the steps
   at its west end lead back to the start.
4. From the start, face south and try to attach to the Pull target behind the dark wall. The wall
   blocks the hook. An operator can remove a target during a second player's active use, e.g.
   `/setblock <x+29> <y+8> <z> minecraft:air` for the second Swing target (substitute the actual
   coordinates). The old attachment must end and must stay invalid if that target is replaced.

| Target | Block offset from start | Test case |
|---|---:|---|
| Pull | `(10,4,0)` | Reach the two-block-high ledge |
| Swing A | `(19,8,0)` | Release with forward momentum |
| Swing B | `(29,8,0)` | Reattach in flight and release toward the landing |
| Blocked Pull | `(0,3,8)` | Reject a pull through solid blocks |

Both target block items are in the RaC Creative tab. Place them against a block face; temporary
scaffolding can be removed afterward. Creative can break them normally. They have no collision or
drops, remain in place when unsupported, and use distinct native block and inventory models when
imported target media is unavailable. The saved target identity belongs to the individual
placement, so replacing a block in the same cell does not restore an old attachment.

## Behavior references and verification

The pinned [OpenRAC symbol map] and ReRAC's [target update] distinguish the same two target classes.
ReRAC's [real-level fixtures] use native Aridia/Kerwan placements, a clear collision ray from below,
and transitions through pull flight or a held swing followed by release. This course uses authored
Minecraft geometry to exercise those cases, plus a blocked lane and a removable target.
The course uses one Minecraft block per retail unit. The block center is the original Moby origin
for either target, so the attachment and the imported model share a pivot. The measured Kerwan
pull-to-swing centers are 11.116 units apart with a 3-unit rise; the measured Aridia swing pair is
12 units apart at equal height. The course uses 10-block start-to-pull horizontal spacing and a
10-block swing pair. Its landing heights and clearance are authored for Minecraft.

Focused Java 21 tests:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests 'com.github.giannigr.racmc.gameplay.swingshot.SwingshotTargetTest'
```

In an isolated headless slot, set `$privateDirectory` to a fresh absolute private path outside
Git. The existing integration init script generates the synthetic structure template there and
isolates the GameTest runtime. Run:

```powershell
$fixtures = 'src/test/fixtures'
.\gradlew.bat --offline --max-workers=2 --no-configuration-cache --init-script "$fixtures/integration.init.gradle" --init-script "$fixtures/swingshot-targets.init.gradle" "-PintegrationDirectory=$privateDirectory" -PintegrationNamespace=racmc_swingshot_targets runGameTestServer
```

The GameTests check native Creative placement and removal, collisionless target outlines, bounded
loaded-only queries, native chunk NBT reload, course installation, collision rays, and stale
identity rejection. Use the Survival route above to verify actual traversal and release timing on
the integrated Swingshot build.

[OpenRAC symbol map]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/config/names.tsv
[target update]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/swing_target.rs
[real-level fixtures]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/tests/hero/hero_swingshot_levels.rs
