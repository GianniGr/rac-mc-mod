# Gold Bolt

**Gold Bolt** (`racmc:gold_bolt`) is a Creative-tab placeable block with a small
selection outline and no collision or drops. It requires no support and does
not move with pistons. Creative pick-block gives a placement stack with no
incarnation or ownership. This collectible is separate from the spendable
[bolt wallet](bolt-currency.md).

## Collection and saves

- The loaded block checks alive Survival, Adventure and Creative players in
  its server level; spectators cannot collect. From the block center to the
  player's feet, horizontal Euclidean distance and absolute vertical delta
  must each be at most **1.5 blocks**, inclusive. A second check clips from
  the player's eyes to the same center using collision shapes. Fluids and
  the collectible's outline do not obstruct; glass does. An unloaded chunk
  on the ray blocks the attempt without loading it.
- If the placer is initially inside that volume, only that player is gated
  until the server observes an exit, departure or death, or 100 game ticks
  (nominally five seconds) elapse. After expiry a placer still in range can
  collect. Other eligible profiles can collect on the placement tick's first
  check, and each eligible player can collect the same placement independently.
- Each placement has a server-generated UUID tied to its dimension and
  block position. Normal reload preserves it; replacement and vanilla
  `/clone` and structure placement generate new IDs. Attached instances do
  not adopt transferred custom identity data. Stored IDs found at a
  different anchor are reseeded; malformed saved identities are unavailable
  until the block is replaced.
- Overworld SavedData records ownership by player and incarnation across
  deaths, dimensions, logouts and normal saves/restarts. This is normal
  Minecraft persistence. World block tracking shares the incarnation ID.
  The login ownership snapshot and acquisition events go only to the
  collecting profile, and snapshots never trigger feedback. The block stays
  in the world and its idle art is hidden for players who already own it.

## Original art and local presentation

The client uses a current verified retail-media lease to import Novalis
class **1134**, including its local textures and sequences **0** and **1**.
Conversion and idle skinning run on a worker; converted Gold Bolt art stays
in memory. The pickup uses the existing sparse-channel joint evaluator, including
rest-pose values at missing keys, the `(x,z,-y)` basis and one application of
class scale. Idle uses the near-rest pose, a placement-derived phase for the
0.30-block bob at 90°/s, and source-axis spin at 120/40/20°/s. The idle bob is
centered on the Minecraft block so the selection outline remains useful.

On an accepted pickup, the collector alone sees a depth-tested local copy of
the bolt. Its fixed root aligns the first authored joint position to the
pickup center, with the original forward axis aimed from the collector to the
bolt at acquisition. The nominal converted timeline runs once to the last
authored pose (about **5.63 seconds**), skipping the synthetic wrap. The local
spark and **Gold Bolt Acquired** banner mark the end. Progress is committed
before presentation; movement, camera and hands stay under normal Minecraft
control. If the track is unavailable or another pickup overlaps it, the affected
acquisition uses the banner immediately. There is one track and one banner
slot, with no queue; simultaneous text acknowledgments can share that slot.
Context changes clear the local presentation. If the pickup chunk unloads or
the media becomes invalid during a track, the art is retired and the current
view uses text where applicable. When original art is unavailable, the idle
and stack visuals use Minecraft's gold nugget.

The staged audio imports class slot **0**'s verified **25-grain** opening and
all five Ratchet sequence 130 cues from the collector's own verified disc.
It plays as [one local dry mix](sound.md#gold-bolt-staged-pickup) at the age of
the accepted stage. Idle, snapshots and immediate acknowledgments are silent.
The first slice uses a native end spark and text in place of the PS2 effects
and HUD. It does not reconstruct the original orbit, avatar sequence, glow
rings, or cutaway, and the converted key timeline is not a measurement of
PS2 cutaway duration.
