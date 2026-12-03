# Rilgar hoverboard race

Park a travel ship in the Overworld and press **M** to open the Galactic Map.
Select **Rilgar** (original destination 5) and choose **Blast Off**. The ship
stays at its Overworld parking spot; the flight lands on foot at the city's
waterfront landing. Follow the quay to the race plaza taxi. Rilgar uses
the verified neutral flight presentation followed by original Level 05 scenery
from the client's verified local disc when it is ready.

To fly home, stand at the marked waterfront landing and use
`/racmc_rilgar return` on dry ground. The old exit near the starting grid also
works for ship visitors, including players who saved there in earlier versions.
The return goes to the exact saved Overworld ship berth, including after a
restart. Stand still while it prepares. If the berth is blocked, clear it
and try again. No operator permission is needed to return from a ship visit.

| Command | Who can use it | Effect |
|---|---|---|
| `/racmc_rilgar enter` | Operator, standing safely in the Overworld | Travels to the waterfront ship landing and remembers that player's exact dry Overworld stance. |
| `/racmc_rilgar enter course` | Operator, standing safely in the Overworld | Test shortcut to the race-course entry, with the same Overworld return. |
| `/racmc_rilgar start` | Player at the course start | Mounts the event board and reserves the course for that rider. |
| `/racmc_rilgar retry` | Player back at the course start | Starts a new attempt with a fresh board, countdown and result. |
| `/racmc_rilgar cancel` | Active racer | Ends the attempt and dismounts at a checked loaded place. |
| `/racmc_rilgar leave` | Operator, on foot on safe course ground | Returns to the saved Overworld stance. An obstructed or occupied return can be retried after it clears. |
| `/racmc_rilgar return` | Ship visitor, on foot at the marked landing or the old course exit | Prepares the saved ship berth and returns there if it is clear. |

Travel checks the current player and destination again before committing.
Its tickets are temporary requests for the exact destination's
standing collision neighborhood (at most four chunks); arrival, denial, timeout, dimension
change and disconnect all release them. The race itself follows ordinary chunk loading.

The waterfront, upper plaza, lower roads and sewer use native Minecraft terrain.
The upper docks and rooftops are separate from the roads and water below.
Fixed ladders and ledges provide a route from the plaza into the sewer.
Old saves keep the existing dimension and track. An old chunk's city features are
added once if their authored cells are empty and clear. A temporary occupant
delays installation until the cells clear. A conflicting saved block leaves
that chunk's features untouched, so an edited area may have gaps in the routes.

The board is parked for a server-owned three-second countdown. After **GO**, pass the
line in the correct direction to begin the first lap. The HUD shows lap, running place,
time, checkpoint and wrong-way feedback, then finishing place and time. A lap requires
all the directional gates in course order. Side passes, passes above the gate, reversals
and skipped gates do not advance it. The server checks only collision-resolved movement
from the currently mounted event board. Recovery, dismount, teleporting and another
board cannot supply a gate crossing.

The course admits one racer at a time; a second player can visit and wait. Dismount,
disconnect, death, dimension change and server stop retire the attempt and its
transient board. Terrain outside the route and fluid falls trigger recovery to a
checked, already-loaded course position. A board can park while waiting for clear
recovery; those teleports do not earn progress. The race clock continues during native
recovery. There is no campaign dependency or reward in this standalone event.

## Retail facts and Minecraft fitting

R43 verified both whole retail discs. L05 path 34 wraps at 399→0, with three complete
wraps needed for a finish. Path 35 is the retail recovery reference. The native course
uses independently fitted finite gates, support checks and local safe recovery rather
than exporting either retail path.

The four class-717 racers start in lane roles 98/100/102/99. Their native routes use
the verified launch poses, the surveyed launch spans and individually offset rails
fitted to the shared course. The simulation adapts the verified launch boost, pace
targets, acceleration and player-relative pacing to 20 Hz. It is not a replay of
recorded retail lap times or branch decisions. Racers use the same gate and finish
rules as the rider. A closer rival can slow the player board on a same-time physical
pass; exact finish ties share place. The retail field is four racers plus the player.

The 15 pads and seven hoops use native yaw-aligned volumes at the measured sites.
The common server-side pickup duration is 60 ticks (the nominal NTSC value), and
the board owns application and audio. Rival boost follows its separately verified
shorter duration and cooldown. The native countdown and the exclusive simultaneous
access rule are Minecraft decisions. The class-717 rider art and class-439 board art
are loaded only on the client from its verified local disc. The dedicated race
server can mount, run and finish the entire event without disc media.

## Headless verification

Use Java 21. In the native course and hoverboard composition, run the core gate,
rank, pickup and rival pace checks:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests '*RaceRulesTest'
```

In the composition with the native Rilgar course and hoverboard, use a fresh isolated
GameTest directory:

```powershell
.\gradlew.bat --offline --no-configuration-cache --max-workers=2 `
  -I src/test/fixtures/rilgar-course.init.gradle `
  -I src/test/fixtures/integration.init.gradle `
  -I src/test/fixtures/rilgar-race/rilgar-race.init.gradle `
  "-PrilgarEvidenceDir=<private course fixture directory>" -PrilgarRunId=p119race `
  "-PintegrationDirectory=<private scratch directory>" -PintegrationNamespace=p119race `
  -Pp119NativeRace=true runGameTestServer
```

The neutral fixture covers ordered three-lap completion, rival contact, pickup,
falls, invalid sweeps and exclusive admission/retry. The composed fixture adds
the actual operator commands, native board input and countdown, blocked return
retry, and a bounded replay of every production gate for the player and four
simulated rivals. An additional end-to-end fixture finishes three laps using
only accepted mount-scoped input, the real hoverboard and generated course
collision. It observes the resolved samples to steer and uses temporary
entity-ticking tickets for the isolated GameTest rider. The gate replay and
native control drive are separate checks. GUI fit, rendering, audio and real
multiplayer synchronization require independent connected checks.

The opt-in `src/test/fixtures/novalis-travel.init.gradle` fixture exercises
the Galactic Map route with synthetic player connections. Run `rilgarCheck`
then `rilgarRead` in the same private `-PnovalisTravelDirectory` to check a
cold landing, competing arrivals, restart and return to the saved berth.
The `rilgarLegacyRead` and `rilgarUpgradeRead` stages use an isolated beta
save prepared with a legacy grid visitor, pre-generated void at the city
landing and edits in the old city and course chunks. Run `rilgarOccupiedRead`
against a separate copy of the pre-upgrade save to check that an occupied
landing can unload, reload and become ready after the occupant moves.
