# Base arsenal crate contact

Baseline: #68 `74c84df32579c2b58881fa3fdb6587b5db8bcffb`, tree
`03ee7654f4f279eac6b04f1e285433c5ebb7d226`. This matrix addresses the four
registered crate classes: bolt (500), nanotech (501), ammo (511) and explosive
(505). “Ordinary” means all of 500, 501 and 511. Grounded and falling use the
same reward incarnation. Class 502 and unregistered blocks are outside this scope.

| Weapon | #68 ordinary ground / falling | #68 red ground / falling | Intended delivery and red behavior |
|---|---|---|---|
| Blaster | Direct / direct | Short / short | Preserve arrow collision and existing short fuse. |
| Bomb Glove | Impact/wave / impact/wave | Owned full / owned full | Preserve the paid bomb's visible impact/wave and its attributed full fuse. |
| Devastator | Direct / direct | Impact / impact | Preserve direct missile and the accepted 1-tick idle / short long-fuse rule. |
| Pyrocitor | Flame / flame | Solid obstruction / no mutation | Existing paid flame contact; short fuse. No new fire or splash. |
| Tesla Claw | Beam / beam | Obstruction / obstruction | First accepted paid beam contact; short fuse. |
| Mine Glove | Impact/wave / impact/wave | Short / short | Preserve the existing accepted mine fuse policy and wave geometry. |
| Glove of Doom | Agent's blast / agent's blast | No mutation / no mutation | Existing Doom Agent blast, short fuse, and the same contact/range/line checks. |
| Decoy Glove | No mutation / no mutation | No mutation / no mutation | **Minecraft adaptation:** one direct swept contact of the paid thrown decoy, short fuse. The base decoy has no damaging burst; no Gold behavior. |
| Drone Device | No mutation / no mutation | No mutation / no mutation | **Minecraft adaptation:** one drone may intercept the explicitly aimed crate from a paid deployment, short fuse on physical contact. No automatic crate sweeps, splash, or changes to hostile targeting. |
| Suck Cannon | Fired creature / fired creature | Obstruction / obstruction | Direct launched creature only; impact fuse. Vacuum remains capture-only. |
| Visibomb Gun | Missile blast / missile blast | No mutation / no mutation | Existing missile blast candidate envelope, impact fuse. |
| R.Y.N.O. | Missile / missile | Obstruction / obstruction | Direct launch/flight collision, impact fuse. No splash. |
| Walloper | Punch / punch | Impact / impact | Preserve punch volume, line and existing 1-tick idle / short long-fuse rule. |
| Taunter | Pulse / pulse | Short / short | Already implemented: preserve one selected visible crate per pulse and its short fuse. |
| Morph-o-Ray | Obstruction / obstruction | Obstruction / obstruction | **Minecraft adaptation:** three consecutive admitted samples on the same visible crate stopping the held beam; short fuse. Crates cannot be converted into chickens. |

“Short” is the existing 2–5 loaded tick hit adaptation. “Impact” loads one
tick if idle and shortens a still-long fuse. A terminal, already-short or
Bomb Glove-owned fuse retains its existing state. Arming pays nothing; the
existing fuse/blast lifecycle alone owns red crate consumption, effects and
rewards. An attributed fuse rechecks its owner's permission at detonation;
its normal crate-only chain also checks each candidate. The Bomb Glove keeps
its distinct attributed full fuse and self-only crate detonation. The receiver
mask is evidence for admitted original hits, not
permission to create extra hit geometry.

## Evidence and integration

- [OpenRAC PAL crate receiver and Drone Device](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/morphoray_chicken_and_drones.c#L2683-L2719):
  the drone delivers its `0x10000` record only to living-category targets; the
  same file's `update_crate` uses mask `0x1830000` and gives idle class 505 one
  update for `0x20000`, otherwise a randomized 5–15 source updates.
  [ReRAC's receiver](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/crate_.rs#L418-L480)
  independently documents the short/impact distinction.
- [ReRAC weapon receiver audit](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/hero_gameplay.md#142-who-reacts-to-what):
  Pyrocitor `0x10000`, Tesla `0x210000`, fired creature `0x430000`, missile
  family `0x830000`. The Visibomb section identifies both its swept line and
  its real blast query. The Doom section distinguishes its `0x10000` blast
  hitting crates from its ordinary agent targeting. Existing Minecraft
  contact volumes are retained.
- [Decoy source](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/decoy.rs)
  emits an area hit only for the Gold decoy. [Morph source](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/morph_ray.rs)
  accumulates receiver conversion contact without an ordinary damage hit.
- Prior P76–P85 evidence: the tracked weapon guides link their pinned PAL
  updates and ReRAC ports, and the #68 coordination record lists the prior
  exact media/native runs. R32/P56 established the independently checked
  Devastator fuse. #66/P88/P89 established one public native ammo stack,
  launch/rest/take motion, and single break presentation; the existing reward
  service remains their entry point. This server-only work needs no fresh
  retail media read.

Capture `RangedCrateHits.Contact` before any
projectile/receiver callback can replace the selected crate; then call
`contact.commit(owner, fuse, current)` after the paid action is admitted.
`current` is rechecked after `BreakEvent`; it must include the same
weapon/actor, sampled geometry and occlusion where callbacks can change
them. A stale snapshot cannot be replaced with a fresh query during the
same delivery. No native item loot is generated by this adapter.
