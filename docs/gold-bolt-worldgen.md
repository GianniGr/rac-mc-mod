# Natural Gold Bolts

The Overworld can generate a visible, collectable `racmc:gold_bolt` block.
Generation is a Minecraft adaptation. It uses no original game media and
adds no loot-table rewards or shop stock. Natural blocks use the [same
collection and save rules](gold-bolt.md#collection-and-saves) as other Gold
Bolts, with no player placer or placement grace period.

| Source | Chance at generation | Where the bolt can appear |
| --- | ---: | --- |
| Eligible non-village structure | 5% per start | In a piece of that start |
| Eligible village | 1% per start | Inside a village building when a safe room is available |
| Eligible cave | 1 in 128 per chunk | On a natural floor in a covered, dry cave |

Structures use the `racmc:structure_supplies` and
`racmc:structure_supplies_villages` structure tags. The first includes all
vanilla Overworld structure families; the second identifies the five vanilla
villages. With structure generation disabled, only the cave source is
available. Cave chunks cannot have a valid start or vanilla structure
reference. Each roll uses the world seed and chunk coordinates; a structure
roll also uses the structure ID. The rolls use their own random stream.

These are roll rates. A winner places at most one bolt and only if a safe site
exists in its search area. A failed search is final. In particular:

- A structure start selects one destination chunk from its piece footprints.
  Villages favor larger, rigid building pieces. Placement checks actual
  decorated piece bounds in that chunk, prioritizing roofed interior space
  with a dry approach. Enclosed rooms rank ahead of roofed open spaces such
  as porches. A site may instead be outdoors if the search finds no usable
  roofed site and the outdoor site is still reachable and inside a piece.
  Local entry signals are walkable open ground, a usable wooden doorway, or
  a walkable corridor continuing across the edge of a piece's chunk.
- The cave search follows a bounded dry walking route from an opening to the
  sky in the same chunk. The position itself must be covered, away from
  daylight, and on natural ground (`racmc:natural_gold_bolt_cave_floor`).
  Sealed pockets, wet routes and openings that would require reading another
  chunk can be skipped. Both sources require free space, headroom and stable
  support; they respect existing structure supplies and pod blocks.

Only new Overworld generation creates work. A structure start or unfinished
chunk from before this feature cannot create a placement; a decorated chunk
is never searched again.
After decoration, the destination's pending decision is consumed on the server
thread through the structure-supplies queue. The pending record and the block
are saved in the destination chunk. Collection, removal and ordinary restart
do not rerun the decision. No neighboring chunks are requested for a site
search.

## Verification

The usual Gradle `test` task covers the draws, placement ordering, bounds,
reservations, terrain eligibility and pending-record codec. The opt-in native
fixture uses a disposable seed-0 Overworld and no network listener or disc
image. Its `write` stage checks a routed indoor village placement, a cave
placement and an overlapping cave roll that must be skipped. Its `read` stage
reopens the same save after removal and checks the retained placement. Its
`legacy` stage uses a separate world with a pre-feature protochunk control.

With the project's Gradle dependencies cached, run from the mod root using
two new absolute scratch paths:

```powershell
$fixture = @('--offline', '--no-configuration-cache', '-x', 'downloadAssets',
    '-I', 'src/test/fixtures/natural-gold-bolts.init.gradle', 'runGameTestServer')
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$fresh" -PnaturalGoldStage=write
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$fresh" -PnaturalGoldStage=read
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$legacy" -PnaturalGoldStage=legacy
```
