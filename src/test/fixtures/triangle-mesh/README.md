# Triangle mesh collision proof (#87)

These are opt-in NeoForge 1.21.1 fixtures on independently authored synthetic
geometry in the overworld. No Novalis level enables the shared mesh lookup.
The fixtures do not read a disc, a retail export, or an import cache.

## Reproduce

Use Java 21 and a fresh absolute `$case` directory outside all worktrees. Run
from the repository root in PowerShell:

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache test --tests 'com.github.giannigr.racmc.collision.*Test' assemble

$case = Join-Path $env:LOCALAPPDATA 'Temp\opencode\triangle-mesh-repro'
New-Item -ItemType Directory -Path $case -ErrorAction Stop
New-Item -ItemType Directory -Path "$case\runtime", "$case\dedicated"
@('server-ip=127.0.0.1', 'server-port=0', 'enable-rcon=false', 'enable-query=false') |
    Set-Content -Encoding ascii "$case\runtime\server.properties"
@('server-ip=127.0.0.1', 'server-port=0', 'online-mode=false', 'enable-rcon=false',
  'enable-query=false', 'view-distance=4', 'simulation-distance=4',
  'generate-structures=false', 'level-type=minecraft:flat',
  'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1}],"biome":"minecraft:plains"}') |
    Set-Content -Encoding ascii "$case\dedicated\server.properties"

$fixture = @('--no-daemon', '--no-configuration-cache',
    '--project-cache-dir', "$case\gradle-project-cache",
    '--init-script', 'src/test/fixtures/integration.init.gradle',
    '--init-script', 'src/test/fixtures/triangle-mesh.init.gradle',
    "-PintegrationDirectory=$case", '-PintegrationNamespace=racmc_triangle_mesh')
.\gradlew.bat @fixture runGameTestServer
.\gradlew.bat @fixture runServer
```

Look for `All 6 required tests passed` in the GameTest log. The second launch is
a regular no-GUI dedicated server. It reruns the same four cases from a server
tick, writes `dedicated/triangle-mesh-dedicated-passed.txt`, logs
`P137 TRIANGLE MESH DEDICATED PASS`, then stops. To run the production-hook
case on a regular dedicated server, use a fresh `$case` and append
`--init-script src/test/fixtures/triangle-movement.init.gradle` to `$fixture`
before `runServer`. Look for `P138 TRIANGLE MOVEMENT DEDICATED PASS` and
`dedicated/triangle-movement-dedicated-passed.txt`. Each route uses its own
disposable world. `TriangleClientMovementTest` invokes transformed
`LocalPlayer.move` without starting a client. The headless camera fixture uses
the production mixin on `Camera.getMaxZoom` with the following isolated test
configuration. NeoForge JUnit only selects server mixins during discovery; this
fixture enables the camera mixin and removes the camera's dist marker in its
private dev artifact. Its camera method and all production artifacts are unchanged.

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache --project-cache-dir "$case\camera-cache" `
    --init-script src/test/fixtures/triangle-camera.init.gradle "-PtriangleCameraDirectory=$case\camera" `
    test --tests 'com.github.giannigr.racmc.collision.TriangleClientCameraTest'
```
The separate Gradle project cache keeps fixture task history and output
cleanup isolated from ordinary builds in the same checkout.

The `P137 LOOKUP` line in `build/test-results/test/TEST-com.github.giannigr.racmc.collision.TriangleMeshTest.xml`
records 192 deterministic neighborhoods on 32,768 generated triangles. The
test compares each set of candidates with a full triangle-bounds scan, reports
the largest node and triangle-bounds test counts, and records the median of
nine timed passes after five warm-up passes. Index and linear timings measure
candidate lookup; a separate indexed workload measures one sweep, one ray,
and one overlap per sampled location. A query covering the whole mesh still
checks every triangle bound. The fixture measures a single-threaded,
regularly spaced synthetic mesh, not Novalis-sized coverage, dense clustered
geometry, allocation/GC behavior, or a server tick budget.

## Common API handoff

`com.github.giannigr.racmc.collision.TriangleMesh` is immutable. Construct it from
independently authored static `List<TriangleMesh.Triangle>` in Minecraft block
coordinates after any translation/rotation/scale. The input index is the
triangle ID. Faces are two-sided; finite, nondegenerate input is required.

Movement and ray callers share `LevelTriangleMeshes.get(Level)`. It returns an
`Optional<TriangleMesh>` for the exact loaded level instance; callers should keep
their ordinary behavior when empty and query again for each operation. The common
authored geometry provider must call `register(Level, TriangleMesh)` once per
logical side during level setup. Level unload clears the binding. No production
level, including Novalis, currently registers geometry.

| API | Contract |
| --- | --- |
| `nearby(AABB bounds)` | Broad phase: triangle IDs whose world AABBs meet the query, inclusive of contact; includes BVH node and triangle-bounds visit counts. The IDs are unordered. |
| `overlaps(AABB box)` | Strict surface penetration of a positive-volume box within tolerance. Touching is allowed; a box wholly inside a closed shell need not intersect any surface. |
| `sweep(AABB box, Vec3 displacement)` | First contact of the translating world AABB, with fraction of the full displacement and outward unit normal, or no contact. Starting overlap reports `embedded` separately. Resting contact, tangential motion, and movement away are allowed; movement into contact can hit at fraction zero. |
| `slide(AABB box, Vec3 displacement)` | Optional bounded mesh-only response: ordered safe displacement steps and contacts, with up to four sweeps. Unresolved remainder is dropped. An embedded start yields no steps; keep or recover to an independently validated anchor. Do not replace ordered steps with their summed endpoint displacement. |
| `clip(Vec3 from, Vec3 to)` | Nearest segment/surface hit with fraction, world point, triangle ID, and unit normal against the ray. Both endpoints count; zero-length and coplanar rays miss. |

Equal fractions choose the lower input triangle ID. Keep vanilla hits in their
original representation. The fixture compares distances from the same ray
origin, gives vanilla precedence within `1e-6` blocks, and uses the mesh hit
when it is strictly nearer or vanilla misses. It also checks a full block
volume touching the floor edge versus a volume crossing it. The fixture inserts
the seam block directly; it does not intercept `BlockItem.place`.

The original P137 proof feeds mesh steps into real `ServerPlayer.move(MoverType.SELF, ...)`
on standing player bounds and stops applying the remaining steps after vanilla
clips one. This proves ramp, shared edge, diagonal wall, low ceiling, stacked
floors, embedded-spawn rejection, and the straight placed-block seam. An
arbitrary mixed route can be changed by vanilla's axis order or step-up; checking
only the final box cannot detect tunneling along that changed path. For spawn
and recovery, validate the actual pose, vanilla/world availability, authored
walkable side, and support at a known-safe anchor rather than using a
surface-overlap result as an inside/outside classification.

## Opt-in movement and placement

- `Entity.move` resolves the native Y and ordered X/Z segments against voxels,
  entity shapes, the world border, and the mesh in the same path. Native step
  candidates reuse their original vertical start and sweep each alternate
  segment too. On walkable mesh slopes (up to 45 degrees), a grounded move can
  lift at contact within the native step budget; the lift and remaining motion
  each have their own collision check. Downhill following is limited by the
  horizontal travel and step budget. A mesh-only landing uses ordinary ground
  physics; an actual vanilla support keeps its native material effects.
- Both logical sides use the common move and pose checks. In an opted-in level,
  server player packets derive footing from local geometry. Near the mesh, the
  normal correction path rejects endpoints the composed movement did not
  reach, even within vanilla's normal movement tolerance. An uphill endpoint
  can also match a fully swept grounded path when a Y-first replay hits
  overhead. Falling onto a mesh uses native fall bookkeeping.
- `BlockItem.place` checks the actual collision shape pieces and any item
  state properties, including the second half of a door or bed. NeoForge's
  server placement event additionally validates the actual changed states in
  compound transactions. Touching a surface is allowed. Direct world edits,
  later independent block state changes, and fluids are outside item placement.
- A normal move starting embedded is held. Pose clearance prevents ordinary
  player pose expansion into a surface. Validating direct teleports, saved
  spawns, moving platforms and liquids is part of the world lifecycle handoff.

## Opt-in rays

`TriangleRays.clip(Level, ClipContext)` uses the same level binding. It returns
the vanilla block/fluid hit or miss, or a `TriangleRays.MeshHit` carrying the
world point, triangle ID, and normal. A block/fluid hit within `1e-6` blocks of
the mesh wins. An opted-in ray reads only available chunks for vanilla shapes.
Use `instanceof BlockHitResult` and a non-miss check before accessing block
identity. The native hit type enum has no separate mesh value; mesh hits never
go to block picking or vanilla block-impact callbacks.

The GameTest exercises native LOS and real arrow, snowball, small fireball,
Blaster, and Bomb ticks, including a piercing arrow, a nearer entity, a real
block impact, a fluid hit, ordinary picking/editing, and a remote unloaded chunk.

## Remaining production hooks

- **P140 — independently authored coverage:** supply and validate transforms,
  floors/walls/overhead topology, authored walkable side, actual route and
  server/client geometry parity. No fixture triangles describe Novalis.
- **P141 — world lifecycle:** compose with water and moving lifts, existing
  `PlatformMovePlayerMixin` carry/footing, and saved-player arrival/recovery
  through the real world lifecycle. Static mesh sweeps cannot stand in for
  moving or time-dependent surfaces.
- **T63 — independent acceptance:** verify the integrated package's geometry
  provenance, both-disc fit witnesses, missing or false solids (including
  intentionally non-solid art), connected prediction and movement authority,
  district routes/navigation and land/return, old/new saves and edits, and
  comparable warm tick, movement, ray and memory costs on the same route.
