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
| Native traversal and departure | Native collision and interactions remain in effect. Covered support states in `(-30, 58, -34)` through `(10, 71, 8)` show fallback quads until original art draws, and recover when art retires. Uncovered supports and the vanilla departure marker at `(-3, 64, 1)` keep their native appearance. |

The skyline comes from the same world-space terrain and city meshes as the streets, including TIE
placements `615` (class `854`), `443` (`847`) and `865` (`866`). It uses their native
visibility bits; there is no separate skyline mesh. Nearer skyline examples `834` and
`830` (both class `861`) are in the landing's native camera mask and within the
8-chunk viewport; `830` is also in the plaza's camera mask. The separate camera-relative
sky and class `994` sea grid are deferred; this slice has no water overlay strips.

Original scenery can extend beyond the authored native route. Drawing a surface does
not make it walkable. Dedicated servers do not read player discs or run this renderer.

## Headless checks

Set `RACMC_KERWAN_LEVEL_NTSC` and `RACMC_KERWAN_LEVEL_PAL` only to authorized verified
in-place retail images. With Java 21, run:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests '*KerwanLevelRetailRenderTest' --tests '*NovalisLevelTeardownTest'
```

The retail test checks the actual Kerwan preparation path and camera selection without
starting Minecraft or allocating GPU resources. Visual fit and live client rendering
still need an in-game check.
