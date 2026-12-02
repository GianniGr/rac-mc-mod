# Swingshot presentation

The client uses its own verified media lease and does not transmit or persist any
imported bytes. It prepares one generation at a time. If an import is missing or
stale, the gadget and the two placed targets use their baked models. Missing hook
or cable art disables that visual; it never creates a world cable from an
estimated hand position. A missing audio program is silent.

## Retail references

R39 cross-checked the retail NTSC-U v1.00 and PAL v2.00 overlays and asset tables
against [ReRAC's Swingshot analysis](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/swingshot.rs)
and [target update](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/moby_update/classes/swing_target.rs).
OpenRAC's pinned [class definitions](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/include/enums/moby_class.h)
and [sound playback module](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/sound_playback.c)
are additional format context. Offsets below are relative to the decompressed
core. The gadget table points to a 15,690-byte compressed entry that decodes
to the reported 35,712-byte class:

| Asset | Level | NTSC-U offset | PAL offset | Span |
|---|---:|---:|---:|---:|
| 208 / `0xd0`, hand gadget | 1 | `0x16a5380` | `0x16a7040` | 15,690 compressed |
| 209 / `0xd1`, hook moby | 1 | `0xc109c0` | `0xc11dc0` | 12,672 |
| 758, pull target | 2 | `0xda0e40` | `0xda2240` | 5,696 |
| 803, swing target | 2 | `0xe7f780` | `0xe80b80` | 10,176 |

The standard high-detail converter loads the item sequences 0/1/3/4 and the
hook sequences 0/1/3/4/5/7. Item 12 uses [Ratchet attachment list 1](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/hero/items.rs),
which ends at right wrist joint 55. The d0 origin sits there and +Z leads
toward the palm. The held model follows Steve's or Alex's wrist in both
perspectives. Its measured oval collar is fitted to the native
square sleeve, with a mirrored fit for the left hand. First person
uses the native skin and sleeve cubes in that same attachment frame.

The cable starts on the item's evaluated joint-list 0 with the same wrist
fit used by the docked hook, and ends at the server-tracked hook, including
during normal retraction. Its camera-facing strip uses Novalis FX texture
`0xf` (64×64), a 0.1-block width,
segments at most 0.2 blocks long, and source wave damping. First person maps the
projected hand joint through the world projection at its rendered depth;
third person uses the joint from that observer's actual held-item draw. Both
paths suppress the cable on missing or obstructed geometry. Targets draw at the
exact shared placement anchor and scale; 758 samples its 9-key sequence and 803
turns toward the local viewer.

Creative, inventory and hotbar all use the same GUI rendering path. The
gadget is a native custom-rendered item: with verified art it displays its
unworn d0 mesh and docked hook fitted together, and otherwise it draws the
vanilla baked tripwire hook. The d1 hook's six untextured faces use a neutral
material. Pull and Swing target items use their original local meshes in
GUI slots when each role is ready; their native baked models remain the
fallback and the held-item appearance. The worker starts once the media
selection is verified, before the first slot draw whenever possible.

## Accepted audio edges

Class 208 resolves these three Novalis slots in class-table order on both discs:

| Accepted edge | Local slot | Cue / grain | Mono samples at 22,050 Hz |
|---|---:|---:|---:|
| Launch | 0 | 144 / 418 | 19,488 |
| Hook contact (pull or swing) | 1 | 145 / 419 | 7,924 |
| Pull movement starts | 2 | 146 / 420 | 14,056 |

The client accepts each edge once per session, within its receipt window, and
never backfills cues on late tracking or media recovery. The source does not
call a retract cue. Slots 3/4 are equip-sequence triggers and are not bound here.
The client hook sees the accepted tail of the native receiver, including RESET,
after its identity, order and motion checks. Rendering reads the latest native
snapshot; audio consumes individual accepted frames in packet order.
World changes, reset and media revocation retire active playback. PCM follows
the existing game's approximate mono gain/rate and attenuation, rather than a
PS2 mixer emulation.

Run `gradlew.bat test --tests "*Swingshot*Test"` for headless coverage. Setting
`RACMC_SWINGSHOT_NTSC_ISO` and `RACMC_SWINGSHOT_PAL_ISO` to authorized local
images adds whole-image admission, decode, pose/socket, GUI vertex submission
and revoke checks. These checks do not exercise live rendering, connected
observers or audio hardware.
