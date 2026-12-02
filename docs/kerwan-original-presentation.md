# Kerwan original presentation

The client uses the verified Level 03 art from the selected retail disc in `racmc:kerwan`.
The shared exterior renderer keeps one scene for the exact attached client level and media
generation. Original art is loaded on the asset worker, uploaded in bounded batches on the
render thread, and released when the visit, disc selection, or client resources change.

The landing maps source `(263.9819641113281, 102.09247589111328, 54.5)` to Minecraft
`(0.5, 65, 0.5)` with `0.75 × (dx, dz, -dy)`. This is the same transform as native
traversal. Original terrain and static city models use the source placement, visibility
and draw-distance data, within the client's camera frustum and render distance.

| First-slice coverage | Treatment |
|---|---|
| Level terrain and static city architecture | The 1,006 terrain fragments and 5,105 placed TIE meshes include the surrounding skyline. They use verified source textures and material passes. |
| Static props | Authored TIE placements, 985 shrub placements, and four at-rest class `1827` lightposts: `990`, `994`, `1019`, and `1020`. The class update, collision, farther lightposts, and class `817` statue placement `922` are outside the presentation slice. |
| Trains, traffic, actors, interactive transit and story objects | Outside this slice. These placements receive neither scenery meshes nor simulation. |
| Native traversal and departure | Native collision and interactions remain in effect. Covered support states in `(-30, 58, -34)` through `(10, 71, 8)` show fallback quads until original art draws, and recover when art retires. The vanilla departure marker at `(-3, 64, 1)` is coplanar with the original pavement on both discs. Its one-tile terrain cutout applies only while the matching chiseled block is present and loaded. |

The skyline comes from the same world-space terrain and city meshes as the streets, including TIE
placements `615` (class `854`), `443` (`847`) and `865` (`866`). It uses their native
visibility bits; there is no separate skyline mesh. Nearer skyline examples `834` and
`830` (both class `861`) are in the landing's native camera mask and within the
8-chunk viewport; `830` is also in the plaza's camera mask. The separate camera-relative
sky and class `994` sea grid are deferred; this slice has no water overlay strips.

Original scenery can extend beyond the authored native route. Drawing a surface does
not make it walkable. Dedicated servers do not read player discs or run this renderer.

## Original soundtrack

Kerwan uses the corrected shared original-music player and the Minecraft **Music**
and **Master** sliders. A confirmed local visit prepares the score under the arrival
screen and starts when that screen clears. Slot `0` plays once, followed by the
repeating slot `1` at 44,100 Hz mono on both disc revisions. The verified Level 03
main loop needs its own 6 MiB / 393,216-frame allocation bound; the existing
Level 01 reader keeps its previous bound.

The two original directional music boxes request `(track 0, cue 8)` or
`(track 2, cue 6)` after a sampled inside-to-outside crossing. The west threshold
in the first route changes to track `2` going west and back to `0` going east;
the other box is beyond the playable slice. A fresh visit and a position jump do
not synthesize a crossing. Slots `4`, `5`, and `7` belong to the unimplemented
train sequence and are not loaded by the walking score.

Leaving the exact world or replacing the player retires its score and voices before
default selection or another planet's score. Disc-generation changes and sound
reload use the same retirement and retry rules as Novalis. In T54's corrected
handoff fixture, late original callbacks were retired safely. A pending stock
vanilla JOrbis decode could still read 8,192 bytes without explicitly closing on
vanilla's late-attachment disposal path; vanilla's own mute and disposal are outside
this soundtrack binding.

## Headless checks

Set `RACMC_KERWAN_LEVEL_NTSC`, `RACMC_KERWAN_LEVEL_PAL`, `RACMC_KERWAN_MUSIC_NTSC`,
and `RACMC_KERWAN_MUSIC_PAL` only to authorized verified in-place retail images.
With Java 21, run:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests '*KerwanLevelRetailRenderTest' --tests '*NovalisLevelTeardownTest' --tests '*KerwanMusic*Test'
```

The retail checks exercise actual Kerwan preparation and viewport selection, all nine
music digests and onsets, the playing intro/loop join, and the two directional music
boxes. Visual fit, live client rendering, and audible transitions still need an
in-game check.
