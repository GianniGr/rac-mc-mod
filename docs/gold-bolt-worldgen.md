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

These are roll rates. A winner places at most one bolt, conditional on a safe
site. Both sources require free space, headroom and stable support, and respect
structure supplies and pod blocks.

### Structure search and ordinary exploration

The start records a deterministic order of up to **48 piece chunks** within
vanilla's eight-chunk reference radius, considering up to **1,024 pieces**.
Rank uses usable piece footprint and height; villages favor rigid building
pieces. The site still has to be in an actual post-decoration piece, at
least two blocks inside its candidate chunk. An
enclosed village room also needs a building floor, so grass under an overlapping
structure footprint does not outrank a house.

A candidate is checked after it and its eight neighboring chunks are already
FULL and any queued supplies have been placed. The mod takes no chunk tickets
for this. It looks for a continuous dry route from exposed natural ground,
through actual supported steps and doorways. A piece boundary or doorway by
itself does not prove access. Each scan uses at most **12,288 piece-cell
checks**, with a walking search limited to **8,192 expanded cells** and
**64 steps** from exposed ground.

An enclosed room wins after every higher-ranked candidate has reported. A
reachable porch or open-air site can win only after **all** candidates have
reported and no room was confirmed. A truncated piece/chunk search or exhausted
cell budget suppresses fallback. The route limit also suppresses fallback
when a legal step would reach an unvisited cell. A dead end at the limit
does not suppress fallback, and a room already reached within the limit
can still win. Ordinary exploration can complete the reports in different
orders without keeping the whole structure loaded
together. The same candidate reports select the same site regardless of
arrival order. If needed chunks never become available, the decision can stay
pending; there is no timeout that substitutes an outdoor bolt.

Only new Overworld starts and fresh candidate chunks create offers. Old
chunks can supply walking terrain, but cannot receive a placement. Waiting
offers and supply reservations are held in their candidate chunks. Evaluated
reports survive normal saves, unload and restart; a loaded offer reactivates
the search. If the chosen site's neighborhood unloads, placement waits for it
to be available again. The site is checked again and the start's one attempt
is saved as spent before any block write. If the site has become unsafe,
the decision ends without another attempt. The destination consumes its offer
in the same chunk save as the placement. An interrupted write can lose a bolt,
but collection, removal and restart do not respawn it.

### Cave search

The cave search is unchanged: it follows a dry walking route from a sky
opening in the same chunk, with up to 4,096 expanded cells and at most 48
blocks below each column's top. The site itself has to be covered, away from
daylight and on natural ground (`racmc:natural_gold_bolt_cave_floor`).
Sealed pockets, water or lava routes, and openings that require reading
another chunk can be skipped. The cave decision is consumed in the same
chunk and is never rerun on an already decorated chunk.

## Verification

The usual Gradle `test` task covers the draws, placement ordering, bounds,
reservations, terrain eligibility and pending-record codec. The opt-in native
fixture uses a disposable seed-0 Overworld and no network listener or disc
image. It tests an open and blocked chunk seam and a folded route with a
walkable, blocked, or already visited frontier at the 64-step limit.
`write` checks the plains village that previously chose outdoors despite a
reachable house, a cave placement, and a suppressed overlapping cave roll.
`read` checks the same save after removal and replays a stale target offer
against the spent start.
`early` and `resume` start with the better room's chunk
unloaded, then restart with partial reports and load in reverse rank order.
`legacy` tests a pre-feature protochunk control in a separate world.

With the project's Gradle dependencies cached, run from the mod root using
three new absolute scratch paths:

```powershell
$fixture = @('--offline', '--no-configuration-cache', '-x', 'downloadAssets',
    '-I', 'src/test/fixtures/natural-gold-bolts.init.gradle', 'runGameTestServer')
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$fresh" -PnaturalGoldStage=write
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$fresh" -PnaturalGoldStage=read
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$arrival" -PnaturalGoldStage=early
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$arrival" -PnaturalGoldStage=resume
.\gradlew.bat @fixture "-PnaturalGoldDirectory=$legacy" -PnaturalGoldStage=legacy
```
