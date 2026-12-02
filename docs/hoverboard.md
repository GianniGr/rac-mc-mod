# RaC1 hoverboard

The hoverboard is a native one-seat, server-driven vehicle. In Creative, take
the **Hoverboard** from the RaC tab and right-click the top of a dry support
block with clear space above it. Right-click the board to ride it, or crouch
and right-click an empty placed board to return one item to a free inventory
slot. If your inventory is full, the board stays in the world. Summoned boards
can also be ridden but can't be picked up. A board needs a 0.78-block-wide
footprint and 1.98 blocks of headroom for a standard player; scaled players use
their actual standing dimensions. The race creates its own transient boards,
which can't be picked up or saved.

| Remappable Minecraft binding | Hoverboard action |
|---|---|
| Left / Right (A / D) | Steer relative to board heading. Both together are neutral. |
| Forward (W) | Accelerate a standalone board. Released race boards accelerate with a fresh active input sample. |
| Back (S) | Brake without reversing. |
| Jump (Space) | Press to jump; holding extends an ordinary jump. |
| Sprint (Left Ctrl) | Spend the short standalone boost reserve. Race pickups drive timed boost automatically. |
| Sneak (Left Shift) | Dismount from a free-ride board onto a checked loaded stand. Race boards ignore Sneak during countdown, laps and recovery. |

No motion input is consumed when a menu is open or the window loses focus.
Missing input expires after five server ticks. A fresh released key is required
to arm jump or free-ride dismount. A first-person rider gets the rear third-person chase
view by default; it follows the board's turn while preserving mouse look.
Changing perspective manually gives camera control back to the player. When the
automatically selected perspective is still active, dismount restores
first-person. These controls never steer the board using the camera yaw.

## Race integration

`com.github.giannigr.racmc.hoverboard.Rac1Hoverboard` provides
`spawnForEvent(rider, feet, yaw, listener)`, `tryMount`, `tryDismount`,
`setReleased`, `recover`, `grantPickupBoost`, `scrubSpeed`, `mountSession`,
`isMountedBy`, and `isBoardGrounded`. Feet are at the support plane; Minecraft
yaw zero points south (+Z). Mount checks reach, native line of sight, loaded
collision and standing clearance. Recovery requires a checked loaded, dry,
supported destination in the rider's current world.

The listener is called once per released board tick after board and rider motion.
Each ordered movement piece has exact world endpoints and a `[0,1]` within-tick
fraction (distributed by distance inside each of three equal physics substeps).
The final endpoint is the board's actual post-position. A stationary sample has
no pieces; mount/recover/retirement never create a crossing. Mount identity
survives recovery, but countdown, release and recovery use fresh input epochs.
The event owns which pickup actually triggered, its cooldown, and where race
recovery returns the rider. The board owns boost duration/state and its cue.
Every C2S frame describes held keys only. It is checked against the sender's
actual first-passenger seat, current epoch, and strictly increasing sequence.
Vanilla movement packets have no controlling-passenger authority.

## Source and native fit

R43 verified both retail revisions in place. The reference is
[ReRAC `ae1e343` hero hoverboard][hero] and [class 439 update][moby], paired with
R43's `course-race-freeze.md`, `board-motion.md`, and `board-media.md`. The
course scale is 0.75 blocks per source unit, using a common ISO-free 20-Hz
server clock and three 60-Hz physics substeps per tick. The base and boosted
speed targets are 11.25 and 19.5 blocks/s, with 170°/s ground and 100°/s air
steering caps. A three-second (60-tick) event pickup follows NTSC nominal
duration. The original raw timer is 180 updates for both discs (3.0s NTSC,
3.6s PAL at their nominal rates). Course geometry uses ordinary Minecraft
voxel shapes. A recent supported rise is the native ramp proxy; wall contact
scrubs speed, and the event decides recovery. Digital steering, explicit
board/exit interaction, collision step/snap, temporary chase view and the
Minecraft player stance are adaptations.

The client uses L05 class 439, texture 72 and the original neutral and jump
sequences (ordinary 6, ramp 5). A verified local lease resolves sound slots 0,
1 and 2 as the ground hum, pickup one-shot and boost loop, respectively. All
three resolve identically on both discs. Audio stops when the board is no longer
active/tracked. If original art is unavailable, an authored deck remains
visible; unavailable original cues are silent. No disc data is included in the
mod. The original rig is used for the board; the player's Minecraft skin,
armor and held items remain native.

The board and its native fallback are drawn 25% larger, including the Creative
item. The deck still meets the rider at the same height. A tighter native
stance fits boots on the enlarged deck, and the renderer limits bank and
selects the neutral pose close to support to keep the underside clear.
Placement, collision and movement retain their original dimensions.

## Focused verification

`gradlew.bat test --tests "*HoverboardInputTest" --tests "*RealDiscHoverboardTest"`
uses `RACMC_P118_NTSC` and `RACMC_P118_PAL` only for optional in-place media
checks. `--tests "*HoverboardVisualFitTest"` uses the same optional inputs to
measure the deck, native and imported rider fit, and culling without opening
a client. The isolated native tests use the opt-in
`src/test/fixtures/hoverboard/hoverboard.init.gradle` and a fresh absolute
`-PhoverboardGameTestDirectory` with `runGameTestServer`. They exercise native
seating, tracker pairing, race Shift lock and explicit cancellation, Creative
placement and reclaim, stale input and native vehicle packet rejection,
wall/headroom shapes, ramp/jump/boost, ordered sweep reporting, and loaded
recovery. Interactive rider fit, chase view,
remaps and audible operation are separate verification.

[hero]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/hoverboard.rs
[moby]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/units/hoverboard.rs
