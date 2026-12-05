# Original RaC1 sound pipeline

The client imports SFX from its own verified NTSC-U v1.00 or PAL v2.00 disc.
The dedicated server needs neither a disc, an audio cache nor audio hardware.
It sends only fixed semantic IDs, a dimension/position and a random seed. No audio, bank
indices, source paths or proprietary bytes are sent to other players.

## Supported events

Shared definitions in `Rac1AudioEvent` choose a curated **Novalis (level 1)**
reference profile, not a Minecraft dimension:

| Event | Original class / local slot |
|---|---|
| Wooden crate break | 500 / 0 (506 explicitly borrows 500) |
| Health crate break | 501 / 0 |
| Ammo crate break | 511 / 0 |
| TNT blast or manual break | 505 / 0 |
| TNT countdown beep | 505 / 1 |
| Bolt attraction begins | 13, 14, 15, 16 / 0 |
| Nanotech cluster first-arrival consume | 501 / 1 |
| Blaster accepted firing session (sustained) | 168 / 1, sequence4 |

These associations follow R07's verified PAL call sites and measured PAL/NTSC
maps. NTSC gameplay machine code was not independently traced for those earlier
bindings. No vendor or wrench audio is bound. R11 additionally verified Blaster
sequence4's sustained local1 association on both discs; ordinary impact is still
UNBOUND/silent. Gold local4 is ricochet-only, not an ordinary hit binding.
Bolt collection is **not** an extra ding. Denominations use the existing
bolt visual class mapping (1/5/20/50).

The nanotech addition is separately corroborated by R10's **both NTSC and PAL**
arrival call sites. It resolves level1 cue175/grain452 through the same shared
catalog, never the501/local0 break or13/local0 bolt cue. One locked cluster emits
once at first arrival (including full-during-flight consumption), not once per
orb, release or attraction. See [nanotech.md](nanotech.md) for gameplay/scaling.

Server emission follows successful exactly-once destruction, not generic block
removal/falling transfer. TNT self-consumption uses that same destruction hook,
so detonation does not emit a second break sound. Cancelled detonation is silent.
Beep thresholds are crossed once at remaining MC ticks 59, 39, 19 and 4,
approximating the original 60 Hz thresholds 177,117,57,13. Unloaded time is not
replayed. Chain fuses shorter than those thresholds produce no historical beeps.

## Import and cache

`Rac1LevelData.soundBank` uses the existing read-only disc interface. The sound
map is resolved in **class-table order** using each definition's local index;
bank cue IDs are not global sound IDs. The shared catalog path through the
outer-v3/SBlk-v1 reader accepts only a single opcode-1 tone. Other cue programs
fail explicitly; the importer does not pick a first waveform as a fallback.

The independent Java PS-ADPCM decoder reads low nibble first, uses five public
predictor pairs, rounded prediction and signed16 saturation, and stops at the
first end flag within a waveform's bounded span. Loop flags/start/end are
preserved. It does not copy or depend on a GPL decoder.

`sound/sound-<verified-source-SHA1>-v3.racs` under the configured cache root is a
**separate RACS sidecar**, schema/converter3, adding168/local1 (v2 added501/local1). Old v1/v2 are retained
but no longer satisfies the complete catalog. It does not change RACM, its
reserved section IDs, or its asset gate. Its identity includes the whole verified
source hash and converter version; each clip also retains bank/ADPCM SHA-256,
resolved cue, class definition, cue/grain metadata and loop markers. Runtime bank
handles are zeroed. Lossless signed16 mono PCM is checksummed with the metadata.
Reads validate counts, byte lengths, rates, hashes and duplicate IDs; writes
stage, re-read and atomically replace. Failed stages are retained for diagnosis.
A future rate/decoder/profile change must increment the converter version.

Import, decode, hash and cache I/O run on a worker, never render/audio threads.
An immutable complete catalog is published only for the current import generation.
Missing/corrupt audio is rebuilt from verified local media when possible, otherwise
logged once for that import and silent; it does not block gameplay or download assets.
The existing client visual/media gate is unchanged.

## Playback and fidelity limits

This is a bounded PCM prototype, **not an exact PS2 mixer**:

- NeoForge 21.1.265's patched `SoundInstance.getStream` is used with
  `AudioStream`; direct instance resolution supplies a streaming `Sound`.
  Thus no OGG encoder, fake OGG bytes, sentinel resource, OpenAL calls or
  external codec are needed. Compilation verifies the pinned signatures.
- User resource packs may define an ordinary OGG-backed semantic event to
  override the imported clip. Otherwise only the custom PCM path is used.
  Sounds obey Minecraft's BLOCKS/master volume and linear 32-block attenuation.
- Rate derivation v1 is `44100 * 2^((60-center-fine/128)/12)` for nonnegative
  center-note encoding; center72/fine0 gives22050. Negative/SPU2 note encoding
  is refused. This formula is an approximation, not hardware-quantized tuning.
  PAL timing does not rescale the audio rate.
- Gain v1 multiplies near-volume/1024, cue-volume/127 and tone-volume/127,
  clamped to0..1. It never normalizes PCM. The divisor and clamping are a
  conservative presentation policy, not verified PS2 mixer gain.
- Pitch bend, far-volume curve/flags, ADSR, reverb, pan, interpolation and voice
  priority are retained as metadata but are not emulated. Runtime pitch stays1.
  Accurate pitch-bend conversion and gain/rate fidelity require follow-up.
- Only the verified Blaster session enables looping: play its intro once, then
  repeat imported samples28..9912. Class168 uses the gadget blob and class-table
  sound remap, not a zero moby pointer or global cue101 binding. Existing cues
  remain one-shots. Semantic resource-pack overrides are still supported; the
  imported path does not invent a subtitle.
- `RangedFireSignal` contains emitter/session UUIDs, monotonic server revision,
  accepted tick, active/stop, dimension and position; no media data. Every accepted
  shot refreshes the same loop, not a new stream. Rejection/end/slot/death/world/
  logout stop it; a three-tick accepted-shot lease also bounds stale/lost transport.
  Near observers can start on the next accepted shot (not original sample-phase
  synchronization). Reload/media loss clears streams/gates. Client item-use packet
  ordering does not authorize a shot or restart an intro.
- Four total tracked sounds (at most two sustained loops) share vanilla's scarce streaming pool.
  Bolt events are coalesced to one per client game tick. Under pressure only
  audio is dropped, never currency. Native streaming-pool pressure/performance
  requires client acceptance testing.
- Resource reload, world/dimension switch, disconnect and loss of verified media
  stop tracked sounds and close PCM streams. Finished/rejected sounds are
  pruned; stream close is idempotent, including an infinite-loop stream. Reads
  are bounded to1MiB and never decode on the audio thread. Old import completions cannot publish after
  source invalidation. Removing an on-disk sidecar does not invalidate PCM already
  resident in memory; restart/reimport clears that generation.

## Gold Bolt staged pickup

The collector's staged scene can start one local, centered mono stream. Gold
Bolt idle, ownership snapshots and immediate acknowledgments are silent. The
separate audio importer uses the current verified disc lease and Novalis class
**1134 / slot 0** (cue **269**, grains **555–579**). Both supported editions
have the same guarded shape. The importer validates the cue headers, each of
the 25 grain types and delays, the control operands, tone and class sound
metadata, and the bounded identities of the decoded waves. It also checks
Ratchet sequence **130**'s trigger words and the rate through the last trigger.
Unknown layout, an unavailable source, a stale generation, or a busy worker
leaves the stage silent. Gold uses neither the shared RACS cache nor the art
loader's buffers.

| Source | Starts at 240 Hz (200 samples per tick at 48 kHz) |
|---|---|
| Gold opening A | 0 |
| Gold repeated B | 560–1020, every 20 ticks (24 starts) |
| Gold rising C | 1040, 1075, 1110, 1145 |
| Gold bend sweep A | 1180–1315, every 15 ticks (10 starts) |
| Gold closing D | 1315, on the same tick as the final sweep start |
| Ratchet slots 26, 30, 63, 42, 49 | 280, 304, 528, 696, 864 |

The Gold program starts 40 voices from four distinct original wave regions.
The five character cues use class 0's Novalis remaps; slot 63 starts after its
validated zero-delay random-bend grain. The scoped schedule preserves the last
wait of the first Gold loop and updates already sounding Gold voices at the
same bend grains as the source, including while their waveforms overlap.
The [US staged branch](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/versions/us/overlays/shared/gold_bolts_and_teleporters/func_L01_00309078.c#L50-L131)
and [PAL staged branch](https://github.com/OpenRAC/rac1-decomp/blob/84bd565ff5d079384f1b673ac8e39ea3e06c68b7/src/overlays/shared/gold_bolts_and_teleporters.c#L1280-L1376)
identify the opening call; [989snd format and timing analysis](https://github.com/re-rac/rerac/blob/ae1e3432a0d5e21bd08d3872d3b04afef98be666/docs/plan/audio.md)
provides the reference for grain timing, tuning and voice parameters.

The worker renders a finite dry mix using the original ADPCM, signed-note/fine
tuning and class/cue/tone gain inputs, authored attack/decay/sustain rates, and
seeded bend draws. The render is capped at 12 concurrent voices and 319,200
samples (133 Minecraft ticks at 20 Hz). A voice ends at its non-repeating
sample's end; the mix ends when the last voice finishes. The mixer uses linear
interpolation and fixed headroom on the sum; the game plays it at its local
BLOCKS/master volume. It does not reproduce the PS2 IOP random sequence, SPU2
Gaussian interpolation and reverb, per-core/group mix and voice competition,
camera-relative pan, occlusion, or Doppler. These source timings and offline
measurements do not establish audible PS2 equivalence.

On the main thread the scene owner supplies an accepted token and its trusted
receipt age. The stream seeks past elapsed PCM when it attaches, including
worker delay, and never starts the cue again on recovery. A matching scene stop
ends playback; focus/pause, world or actor loss, reload, and revocation of the
verified media generation also retire audio. Expiry is bounded locally at
133 ticks' nominal elapsed time even if server ticks or device buffering drift.
Audio does not extend the stage or gameplay. Original opening samples can be
skipped for a late notification or slow import. No audio or bank data is sent
or written to disk.

## Focused verification

`gradlew.bat test --tests "com.github.giannigr.racmc.games.rac1.audio.*" --tests
"com.github.giannigr.racmc.presentation.client.sound.*"` runs synthetic parser/map/decoder,
cache, threshold, packet-boundary and stream checks without playback.

`RealSoundDiscTest` is opt-in with the existing `-Dracmc.isoImage=<path>`.
It validates the real disc read-only, verifies R07 ADPCM hashes/sample lengths
and per-level cue remapping, and prints PCM hashes only. No proprietary fixture
or PCM output belongs in Git. Hash agreement does not establish envelope,
tuning, audible fidelity, runtime lifecycle or network acceptance.

`Rac1GoldBoltCueTest` and `Rac1GoldBoltAudioTest` cover the sample schedule,
bounds, envelope, seeking and stale generations without audio hardware.
`RealGoldBoltCueDiscTest` is an opt-in verified-media check: set
`RACMC_GOLD_NTSC_PROPERTIES` to the local Java media properties file and
`RACMC_GOLD_PAL_POINTER` to the permitted first-line PAL image report.
The test fully verifies each selected image in place and checks the seeded
dry mix's length, onset, overlap, digest and one-tone reader parity.

Independent exact-tree T verification and owner-authorized auditory/network
acceptance are still required. Do not auto-launch a client or play sounds on
the owner's computer to run these automated checks.

T20's bounded real two-client subset on77eb592 observed one tracked firing loop and
zero after release/depletion/reload, with one again after postreload firing. It did
not establish hardware sample identity, subjective hearing or every stop condition.
Corrective pass1 does not change audio binding/playback; this baseline evidence is
not a substitute for its remaining exact-tree/live acceptance.

Corrective pass2 fixes T20's confirmed dead-owner firing admission rather than merely
muting its sound. Invalid owners stop use/burst and their own accepted session; a stale
old player object cannot stop a replacement object's new session. Cue binding, original
samples and client playback are unchanged. Independent new-head death/lifecycle retest
and owner auditory acceptance remain required.

Final corrective pass3 changes only Blaster left-hand presentation/source-frame
metadata and its tests. It retains the verified dead-owner/session fix and original
audio binding/playback. Numeric fitting success does not establish owner audio or
natural-grip approval; remaining gates are escalated after this third corrective pass.
