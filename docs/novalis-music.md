# Novalis music

The exterior dimension `racmc:novalis` plays music from the player's own verified
NTSC-U v1.00 or PAL v2.00 disc. The **Music** and **Master** sliders control it.
Minecraft's situational music yields when an original stream has secured a
native channel, before it can start playing. A rejected channel leaves the
default track in place. The handoff releases the exact previous channel even
when its stream attachment is pending. When returning control, it retires the
original before Minecraft selects its next song. If a slider mutes the
handed-back default, the handoff clears only that selection so native music
can resume on unmute. Once Minecraft replaces it normally, the handoff ends.
Other sound categories keep their usual behavior. The Gold Weapons room and other
dimensions use the normal music selection. The server requires no audio or ISO.

## What plays

| Class-6 sound row | Outside on local X ≤ 0 | Outside on local X > 0 |
|---|---|---|
| 45 | Exterior 0 → 1, stinger 8 | Waterworks 4 → 5, stinger 7 |
| 46–48 | Exterior 0 → 1, stinger 8 | Cave 2 → 3, stinger 6 |

Confirmed playable exterior entry starts track 0 once, then repeats track 1 in
the same stream. Ship travel music waits for the existing arrival reveal to
finish. A regional destination's
start and following loop likewise join without a buffer gap. The volume uses the
player's feet in the original full inverse basis, after the `NovalisLevel`
transform. On confirmed exit, the stinger plays once; the outgoing program
fades over its first quarter, and the next start begins in its last quarter.
Only the latest request waits during the seven-second change interval.

These are Minecraft lifecycle adaptations:

- The first outside sample chooses the side. After an exit, the player must
  move past a 0.05 local-unit margin to re-arm and filter boundary jitter. A
  step over four blocks clears arms and pending changes; an active main stream
  can continue. Very short position corrections can resemble normal movement.
- A reconnect or return from the Gold Weapons room starts a fresh exterior
  intro and loop, with no stinger or inferred zone. This restart adapts the
  separate Minecraft Gold dimension: the retail pads stay within Level 01
  and neither pad changes its music.
- Mute or audio-device reset cancels pending changes and resumes the last
  selected program when available; a same-disc resource reload resumes its
  body. A disc change during a visit starts from the exterior body. Volumes
  must be observed again after each reset. A transition that has started keeps
  its cue and destination together while later exits replace one pending pair.
- The fade and next-program commands run on the client tick, with native audio
  buffering and Minecraft pause. A rejected stinger does not cut the playing
  program. This follows the documented track timing without emulating the SPU2
  mixer, stream callback latency, underwater mixing, or original story scenes.

## Local media and verification

The client follows the Level 01 table, not the global music pointer. It reads
only the nine guarded VAG extents and its edition's gameplay WAD for class 6.
The loader uses the shared fully verified read lease, checks the selection
generation on publication and sound attachment, and rechecks source identity
on its worker every five seconds while available in the exterior. It holds
one prepared score in memory (35,795,984 PCM bytes), with no on-disk audio,
resource-pack substitute, or network transport. Malformed or unavailable
original music leaves the default selection available.

`OriginalMusicHandoff` and `OriginalMusicSound` own the client sound-engine
handoff. Novalis owns the verified score, transformed boxes and route state.

Original semantics: [OpenRAC class-6 update][open-box],
[ReRAC music state machine][re-music], and the R40 both-disc survey pinned to
`0a581ce7da85647c24d2159a4499bb5db68ab09e`.

On Java 21, the focused headless suite is:

```powershell
.\gradlew.bat --offline --max-workers=2 test --tests 'com.github.giannigr.racmc.presentation.audio.level.*' --tests '*Rac1PcmStreamTest' --tests '*PsAdpcmTest' --tests '*Rac1MediaLeaseTest' assemble
```

Set `RACMC_NOVALIS_MUSIC_NTSC` and `RACMC_NOVALIS_MUSIC_PAL` privately to the
permitted ISO paths to enable the two retail tests. They verify the full
images in place, match R40's sample counts, onsets and PCM hashes, and check
both exits of all four volumes in Minecraft coordinates. They write no
original audio or disc configuration. Headless results do not establish that
the four crossings are reachable by ordinary play, native-device audibility,
perceived fade timing, or audible default-music hand-back. Those remain live
acceptance checks.

[open-box]: https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/music_box_voices.c#L176-L202
[re-music]: https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/crates/rc-game/src/audio/music.rs
