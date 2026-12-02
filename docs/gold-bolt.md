# Gold Bolt

**Gold Bolt** (`racmc:gold_bolt`) is a Creative-tab placeable block with a small
selection outline and no collision or drops. It requires no support and does
not move with pistons. Creative pick-block gives a placement stack with no
incarnation or ownership. This collectible is separate from the spendable
[bolt wallet](bolt-currency.md).

## Operator command

Use `/goldbolts <amount>` to grant yourself spendable Gold Bolts or
`/goldbolts <players> <amount>` to grant them to online players. For example,
`/goldbolts @a 4` grants four to each online player. Grants persist across
restarts and can pay for Novalis Gold Weapons; they do not increase the HUD's
collectible count or play the pickup sequence.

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
  check. Only the first server-accepted player receives credit. The server
  removes the block for everyone, including its selection outline.
- Each placement has a server-generated UUID tied to its dimension and
  block position. Normal reload preserves it; replacement and vanilla
  `/clone` and structure placement generate new IDs. Attached instances do
  not adopt transferred custom identity data. Stored IDs found at a
  different anchor are reseeded; malformed saved identities are unavailable
  until the block is replaced.
- Overworld SavedData records each player's pickups across deaths, dimensions,
  logouts, and normal saves and restarts. Counts from the earlier preview are
  preserved; any incarnation already collected there is globally consumed and
  removed when its chunk loads. Native chunk and ledger saves are separate
  writes.
- The Gold Bolt v2 network protocol is incompatible with the earlier #65
  preview. Update both client and server; existing saves can still migrate.
- Pickup feedback and absolute count snapshots go only to the relevant player.
  Snapshots are silent. Once synced, the Gold Bolt count appears below that
  player's ordinary bolt balance wherever the balance is visible.
- A stable on-foot collector can enter a **133-server-tick** ceremony. The
  server holds the collector at the accepted position, locks movement, combat
  and block placement, and protects the player from ordinary damage. Looking
  around remains possible. From the first unlocked tick, movement, combat
  and block placement work normally. For **20 server ticks** after the full
  stage, that profile cannot consume another Gold Bolt. While the collector
  is staged or recovering, other eligible players can collect a nearby
  placement, or it stays available for a later pickup. An otherwise eligible
  pickup in an unsuitable stance or movement state still grants immediate
  credit without a ceremony.

## Original art and local presentation

The client uses a current verified retail-media lease to import Novalis
class **1134**, including its local textures and sequences **0** and **1**.
Conversion and idle skinning run on a worker; converted Gold Bolt art stays
in memory. The pickup uses the existing sparse-channel joint evaluator, including
rest-pose values at missing keys, the `(x,z,-y)` basis and one application of
class scale. Idle uses the near-rest pose, a placement-derived phase for the
0.30-block bob at 90°/s, and source-axis spin at 120/40/20°/s. The idle bob is
centered on the Minecraft block so the selection outline remains useful.

On a staged pickup, the collector alone sees the depth-tested detached bolt and
a Steve pose adapted from Novalis Ratchet sequence **0x82**. The first bolt key
is anchored at the placement's idle bob, with the authored forward axis facing
from the collector to the placement. Through the gather and lift, Steve's
right palm and the measured source spacing guide the bolt's path. The opening
and release keep the separate authored bolt motion.

The pose uses both source shoulders, elbows, wrists and palms, plus the pelvis,
spine, neck and legs. It fits those landmarks to rigid classic and slim parts,
with bounded stance offsets and planted sole heights. Native sleeves, pants
and armor follow the model; hand items ease out and back in. In first person
the arms use the same world pose, where visible from the player's current
view. A visible ceremony temporarily switches first person to front-facing
third person and leaves an existing third-person perspective unchanged.
Manually changing perspective opts out; first person is restored only if the
ceremony still owns the switch.

The hero track ends at **5.60 seconds** and the bolt at about **5.63 seconds**,
skipping both synthetic wraps. A native spark and **Gold Bolt Acquired**
banner mark the finish within the server's 133-tick stage. A late start seeks
to the current age and the pose eases in from the native model; it does not
replay the opening. The detached scene survives native removal of its source
placement. If original art is unavailable, the owner immediately gets the
native acknowledgement and idle/stack rendering can use Minecraft's gold
nugget. There is one track and no queue. Context changes, an unloaded pickup
chunk or media invalidation retire the local effect.

The staged audio imports class slot **0**'s verified **25-grain** opening and
all five Ratchet sequence 130 cues from the collector's verified disc. It plays
as [one local dry mix](sound.md#gold-bolt-staged-pickup) from the accepted scene
age. Idle, snapshots and immediate acknowledgments are silent. The native
spark and text stand in for the PS2 effects and HUD. The converted key times
are not a measurement of the retail cutaway duration.
