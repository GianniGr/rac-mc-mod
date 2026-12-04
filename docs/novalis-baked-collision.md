# RaC1 baked collision import (#87 / P140)

The common-side entry point is `Rac1StaticCollision.load(lease, levelId, profile)`.
For Novalis use `NovalisLevel.SOURCE_LEVEL_ID` and `NovalisLevel.EXTERIOR_COLLISION`.
Call it on a loader thread with a current `Rac1MediaLease` from a manager that has
verified a supported local ISO. The importer checks the lease and retail identity
before opening level sections, and checks the lease again before returning. The
caller owns the lease and must still check its selection when publishing results
from an asynchronous job. Missing or invalid media cannot produce a mesh.
Production uses it through the [Novalis world collision profile](#original-collision-in-new-worlds).

The immutable result has a `TriangleMesh`, a full surface type byte per solid
triangle ID, a separate `waterFaces()` list, optional solid bounds, and a
`geometrySha256()`. The digest covers the transformed, typed solid and water
triangles in deterministic tree order after split, filter and deduplication. It
includes the role byte, full surface type and nine big-endian IEEE-754 doubles in
winding order for each triangle (zero signs normalized), with the ASCII prefix
`rac1-static-collision-v1` and a NUL. The digest is independent of the ISO path
and revision; it also captures ordering relevant to equal-contact triangle IDs.
It identifies this static mesh input, with no assertion about chunk ownership,
the movement implementation, water volumes or native object state.

## What is imported

- Read the requested TOC slot and verify the level header ID. Read the core index
  and the bounded packed core WAD; the collision is at core-index field `0x14`
  in **decompressed** core data. No GS RAM, draw mesh, textures, gameplay
  placements or renderer participate. The reusable profile has a positive
  uniform scale, source and world origins, an optional world-up turn, and an
  explicit solid surface filter. The format is not tied to Novalis.
- The original three-level Z/Y/X cell table has 4-unit cells. Vertex offsets are
  signed, with steps of 1/16 source unit in X/Y and 1/64 in Z. Split quads on
  corner 0–2 and make the conventional cross product point along the original
  front normal. Repeated cells are interpreted about their own cell centers.
  Exactly coincident, cyclically ordered triangles of the same type collapse
  across cells; reversed winding and different type bytes remain distinguishable.
  Exact zero-area splits are counted and dropped. No welding or hole filling.
- The retail world mesh is one-sided by default; the mod's `TriangleMesh` sweep
  and ray behavior is two-sided. Keeping winding does not turn a retail back
  face into a Minecraft one-way surface. Box overlap is surface penetration,
  not an inside/outside test or a depenetration policy.
- Novalis admits IDs **4, 8, 9, 10, 12 and 31** to two-sided static collision.
  `31` is the ordinary/default surface; the others are real faces with original
  query-specific rules, such as wall and ledge exclusions. This profile does
  not simulate those rules or reinterpret footstep bits as collision IDs.
  It excludes bit-7 faces from solids (original queries may elect to exclude
  them; none occur in L01). Low-five-bit ID **0** is always a water marker, including its
  original tag and winding, never a solid. Markers do not provide fill, depth,
  flow, or evidence that two submerged areas connect.
- Novalis uses the exterior mapping `(0.5, 65, 0.5) + .75 * (dx, dz, -dy)` about
  `(162.530319, 136.393478, 60)`, shared with the exterior art transform. The
  original L01 contains retail-position baked room faces; they remain at that
  position in the full exterior-scale result. This API does not move them
  into the standalone Gold Weapons room or build its [separate `.5` layout,
  cases and return pad](novalis-test-route.md#geometry-references).
- Baked faces can come from original terrain or static scenery, but their source
  object is not encoded per face. Hero-only groups (zero in L01; bounded and
  counted separately), placed or moving Moby collision, pads, cranks, doors,
  bridges, lifts, game-specific triggers and decorative art are not additional
  baked coverage. In particular a baked hit under a bridge is not a deck.

Per import, input is capped at 1 MiB for the index, 64 MiB each for packed and
decoded core, and 8 MiB for the collision block. The reader bounds the container,
its sections, index boundaries, table references and leaf payloads before use.
Tree visits are capped at 2 million entries, 65,536 nonempty-cell references,
1 million split instances and 250,000 distinct typed triangles. L01 is the only
retail level admitted by a project profile and exercised here.

Format references: independent implementation using the existing disc/WAD
readers; [OpenRAC collision reader][open-collision]
([core boundaries][open-core]), [ReRAC collision format][re-format] and
[retail collision queries][re-queries]. No dependency or reference code is
packaged.

## Verification and P141 handoff

The headless JUnit fixture covers two synthetic level slots, independent
transforms, shared offsets, duplicates, quads and type/flag filtering, malformed
archive/tree/WAD and missing-media behavior. With the optional ISO environment
variables unset the retail tests skip; no tests require a world, client,
loosely extracted media or cache.

On Java 21, run from the project root (PowerShell):

```powershell
.\gradlew.bat --offline --no-configuration-cache test --tests '*Rac1StaticCollisionTest' assemble
# Opt in with only the local, verified ISO paths in RACMC_COLLISION_NTSC_ISO / RACMC_COLLISION_PAL_ISO.
.\gradlew.bat --offline --no-configuration-cache test --rerun --tests '*NovalisRetailCollisionTest'
```

The retail test checks the L01 counts and transformed floor, underside, wall,
bed and water witnesses. Output is bounded aggregate evidence; no geometry
or asset files are written. A JAR built with or without the optional test
contains the importer code and no baked collision payload.

Both revisions produced **73,857** solid triangles and **931** water markers
from **14,067** cells and **113,730** stored faces (including **68,601** quads).
Geometry SHA-256: `27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e`.
The solid AABB is X **−104.476…120.430**, Y **41.188…110.844**, Z
**−186.471…68.998** blocks. It bounds all included solid triangles; it is
not a playable footprint or a safe arrival area.

On each disc, all 13 floor/underside rays, four bed/water pairs and the
deliberate shaft miss met the witness checks. A standing box landed at the
arrival, and a box could descend through the bridge-area water marker before
meeting solid basin geometry. At the tight tunnel's test height, 32 of 81
crouched starts were clear. From those starts, 123 of 128 cardinal sweeps
met a steep face and five completed. This is a local clearance check,
with no walking or swim connectivity inference.

## Original collision in new worlds

Singleplayer uses the host instance's already verified ISO when creating a
world. Opening that integrated server to LAN, or hosting it through Essential,
uses the same collision source. A dedicated server remains ISO-free by default.
To opt a **new** dedicated save into original Novalis collision, create
`config/racmc/novalis-original-collision.path` with one literal path to the
server's own ISO, absolute or relative to that file's directory. The server
verifies it independently. Guests on an original-collision server need their
own verified ISO. Supported PAL and NTSC editions compare equal; configuration
sends only the collision profile and digest, before play starts.

The whole exterior in an existing unstamped save stays on native terrain.
That includes previously generated full and partial chunks, edits, and future
generation in that exterior. There is no in-place converter or mixed seam.
An original-collision world stores its activation record and writes matching
ownership to each generated chunk in the collision envelope. Copy or back up
the whole stopped world, including `racmc_novalis_collision`. If media is
missing or invalid, or the activation and existing chunks disagree, startup
refuses the world instead of changing its terrain mode.

Original mode replaces the dry static proxies and keeps native travel pad and
departure blocks, dock interfaces, water source blocks, and the supporting
shapes of the authored liquid basins. The generated runout, reservoirs,
caves, and rivers retain bounded native water; source water does not flow out
of these authored volumes. The placement-1 crater lift in original mode has a
1/16-block native cap and its first two deck positions are 1/4 block higher:
the legacy cap crosses the original upper bank. Its width and lower stop are
unchanged. The remaining seven piston routes and the separately mapped Gold
room retain their native mechanics.

The loaded crater ridge uses baked support, about .945 block below the
visible crossing at the documented witness. The bridge-area water remains
below an open gap, with no synthetic bridge deck. Tight tunnel point rays are
not proof that a standing or crouching player fits; the narrow observed
opening still blocks an embedded body. Original collision does not add
retail bridge, door, crank, or progression logic.

T63 still needs connected prediction and join/restart checks for singleplayer
hosting, LAN, Essential and dedicated, plus full district traversal, rendered
fit and comparable warm tick/ray/movement costs.

[open-collision]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/tools/extract/collision.py
[open-core]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/tools/extract/level.py
[re-format]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/formats/collision_rac1.md
[re-queries]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/collision_queries.md
