# Ratchet & Clank: Getting Wood

A community-made Minecraft Java Edition mod project inspired by **Ratchet & Clank**.

## Project status

See the [0.4.1 liquid rendering changes](docs/original-liquid-art.md) and the [0.4.0-beta planet playtest notes](docs/0.4.0-beta.md).
The [earlier beta checklist](docs/beta-scope.md) covers the original arsenal candidate. The first milestone (M1) covers
the asset import pipeline and the first rendering of original assets. The local disc importer reads and
verifies a validated disc image, and the game keeps the disc image mandatory and asks for it in
the main menu. The assets of the first level are converted out of the image and kept in a local
cache, and the graphical user interface draws them with the renderer of the game: the static piece
of the scenery next to the animated hero holding his Blaster, with the original textures and the
original animation.

The integrated base arsenal contains 15 weapons. The RaC Creative tab groups them together,
followed by all 11 dedicated ammo items and the remaining gear, collectibles and blocks.
Inventory, Creative and hotbar slots draw the original 3D weapon and ammo models.
The client imports original weapon media from the verified local disc; gameplay is
server-authoritative. In-game checks of weapon fit, rendering, audio, storefront presentation
and connected multiplayer are still pending. See [`docs/development.md`](docs/development.md).

The crates of the game are blocks of the game as well: the wooden bolt crate, the crate of the
nanotech, the crate of the ammunition of Gadgetron and the red explosive crate can be placed in
the world and are in the tab of the creative mode of the mod. They keep the size and the
proportions they have in the game and fit into one block. Wooden and explosive crates emit
bolt currency when destroyed; explosive crates detonate and chain-arm nearby explosives.
Health crates now release eight-orb nanotech clusters healing one scaled original
HP (5 Minecraft HP/2.5 hearts per cluster); independent verification is pending.
An ordinary ammo crate drops one public stack of dedicated ammo. It can supply ten ammo types:
when the break is attributed to a player, it picks among their eligible owned weapons,
preferring ammo below its shop cap. With no eligible owned weapon or player attribution,
it drops Blaster Ammo. One in five rolls doubles the selected bundle in the same stack.
R.Y.N.O. ammo is excluded. See
[`docs/nanotech.md`](docs/nanotech.md) and [`docs/integration.md`](docs/integration.md)
for this combined candidate's verification limits and [`docs/bolt-currency.md`](docs/bolt-currency.md) for
original payout rules, cosmetic items, persistence policy and pending verification.
The [original bolt HUD](docs/hud-assets.md) is imported from the disc into the local cache too.

Gadgetron vendors (`racmc:gadgetron_vendor`) open a shop on interaction. They offer
weapon purchases when unowned and dedicated ammo refills when owned for the Blaster, Bomb
Glove, Devastator, Pyrocitor, Tesla Claw, Mine Glove, Glove of Doom, Decoy Glove,
Drone Device and Visibomb Gun. Walloper and Taunter are weapon-only offers.
Gadgetron and the PDA list R.Y.N.O. ammo only while the launcher is in the player's
inventory or offhand. Neither storefront sells the launcher. The handheld PDA
sells ammo only for eligible weapons the player owns.
Neither storefront offers the Suck Cannon, which uses captured creatures, or the Creative-only
Morph-o-Ray. Purchases require explicit confirmation.

The [Shifty Salesman](docs/ryno.md#acquisition-and-ammo) is a persistent NPC placed with his
Creative spawn egg. In Survival and Creative, his confirmed offer costs 150,000 bolts for
one R.Y.N.O. and 25 rounds when the buyer is not carrying a launcher.

## RaC Settings

Open **Mods → Ratchet & Clank: Getting Wood → Config** to reach **RaC Settings**.
Under **Camera & Accessibility**, **Reduced Camera Motion** levels crank camera roll and
stops the Visibomb camera's static from scrolling. It is off by default. Under **HUD**,
**Show Bolt HUD** is on by default. Turning it off hides the pickup and Tab displays and
the brief display after leaving the shop or PDA. Balances still appear inside the shop and PDA.

**Save** applies the camera and HUD choices immediately and keeps them across restarts in
`config/racmc/racmc-cutscenes.properties` in your Minecraft instance, alongside the cutscene
preferences. **Reset Defaults** changes the current section's draft; **Cancel** or **Esc**
discards unsaved edits across all sections.

## Vision

Build a Minecraft experience featuring Ratchet & Clank-inspired gameplay, with a focus on importing
original game assets from a player's legally obtained game disc image rather than distributing
those assets in the mod.

Longer-term goals include enemies, planetary exploration, and travel between planets
in the Solana Galaxy.

## Technical stack

The platform is fixed for the 1.21.1 line:

| Component | Choice |
| --- | --- |
| Minecraft | Java Edition **1.21.1** |
| Mod loader | **NeoForge 21.1.x** (LGPL-2.1) |
| Java | **21** (toolchain enforced by Gradle) |
| Build system | **Gradle** 8.14.5 via the committed Gradle wrapper, with ModDevGradle 2.0.148 |
| IDE | IntelliJ IDEA (Eclipse also works) |

Mod identifier: `racmc`. Java base package: `com.github.giannigr.racmc`.

## Importing your own disc

The mod reads the assets of a Ratchet & Clank disc image that the player owns. The image is never
uploaded, never redistributed and never written to; it is only read.

Two disc revisions are supported:

| Revision | Product code | Video mode |
| --- | --- | --- |
| PAL v2.00 | `SCES_509.16` | PAL (Europe) |
| NTSC-U v1.00 | `SCUS_971.99` | NTSC (North America) |

Every other revision - the PAL v1.00 release, the Japanese release and the demo discs - is refused
with a clear message, and so is a file that is not an ISO 9660 disc image or that uses a container
format such as CHD.

An image is only accepted when it is the unmodified retail disc: the size and the digest of the
whole image have to match the values of the Redump record of the disc, and so do the size and the
digest of its boot executable. A copy that was changed anywhere is refused.

**A disc image is mandatory.** The game cannot be entered before a verified disc image is
configured: the world list, the screen that creates a world and the server list stay closed, and
the game asks for the image in the main menu. The image is remembered by its path, so it is only
asked for once; the file is verified again on every start of the game, and the game asks again when
the file is missing or was changed.

Open **Disc image** in the lower left corner of the main menu, or use the setup screen
shown on first launch. Type or paste the **absolute path** to your local ISO, then
press **Enter** or choose **Check image**. Windows **Copy as path** quotes are accepted.
**Pick disc image** is optional: if the system file chooser is unavailable or fails,
the in-game field remains usable. Cancelling the chooser does not change your selection.
Either input method sends a selected file for the same background verification.
The screen of the disc image keeps its report - the path of the image, the outcome of the check and
the state of the cache - in a panel under its buttons; a report that does not fit into the panel is
scrolled with the mouse wheel instead of being cut off, so that every line of it can be read.

The importer was checked against retail disc images of both supported revisions, with the
permission of the project owner; the images themselves are not part of this repository and are
never redistributed with it.

## Where the converted assets are kept

The assets that the mod converts out of the disc image are kept in a local cache file of the mod.
The file holds converted assets only - never a part of the disc image - and it is never part of
this repository.

The standard place is `config/racmc/cache` of the Minecraft instance, next to the other
configuration of the mod. It is a normal directory of the instance and never a file inside the mod
jar. The mod creates it when the game starts if it does not exist yet.

To keep the cache somewhere else, edit `config/racmc/racmc-cache.properties` and set the key
`directory`. The mod writes that file with instructions the first time the game starts, so the
setting can always be found:

| Value | Meaning |
| --- | --- |
| blank, or no file | the standard place `config/racmc/cache` of the instance |
| an absolute path, for example `D:\Games\racmc-cache` | that directory |
| a relative path, for example `cache` or `..\shared-cache` | resolved against `config/racmc` of the instance, never against the working directory the game was started from |

The file is read when the game starts, so **start the game again after a change**. Write the path
exactly as it is: the file is read line by line and needs no escaping for backslashes or spaces.
When the key `directory` is written more than once, the first value is the one that is used and
the later ones are ignored, so the file always names one directory. The value is normalized before
it is used. A value that cannot be used - a path that the system does
not accept, a value that names a file, or a directory that cannot be created or written to - is
reported in the log and in the game with the file and the key to change; the cache then fails with
that message and the game stays closed instead of falling back to another directory.

Changing the setting never moves and never deletes a cache that was written before: the old cache
stays where it is and comes back when the old value is set again.

## Building and running

A Java 21 JDK is required; the Gradle wrapper downloads the pinned Gradle distribution itself.

```bash
./gradlew build          # compile the mod and run the test suite (Windows: .\gradlew.bat build)
./gradlew test           # run the JUnit test suite only
./gradlew runClient      # launch the development client
./gradlew runServer      # launch the development dedicated server
```

The ModDevGradle development `runServer` task does not require the Minecraft EULA: the verified
development launch started, ran and shut down again without a `run/eula.txt` file. That applies to
this development task only; a standalone Minecraft dedicated server distribution is a different
case and still requires the EULA to be accepted before it starts. The development run directories
are ignored by Git.

See [`docs/development.md`](docs/development.md) for the full task list, the project layout,
the description of the disc importer and the details of every verified command.

### Commerce restart fixture (development only)

Run this only in a coordinated headless test slot, with fresh private writer and reader
directories outside all worktrees. Never use an existing Minecraft world. The two opt-in
init scripts add the Gadgetron/PDA/Bomb commerce GameTests, set the `p35shop` namespace,
and isolate each stage's build and runtime. The synthetic login declares registered
channels but does not perform a real client handshake.

1. Set `$writer` and `$reader` to separate absolute private directory paths. Create their
   `runtime` directories and configure each one's `server.properties` with
   `server-ip=127.0.0.1` and a distinct, unused `server-port`. If the test runner
   requires EULA acceptance, do so only in these private runtimes and only if you agree.
2. Run the writer and wait for normal shutdown. Require all 13 GameTests to pass,
   `R19 NATIVE CLAIM WRITE PASS`, and the fixture's player save under
   `$writer\runtime\world\playerdata\f30c0828-6775-4113-93a1-2b380e08f766.dat`.
3. Copy the entire saved `$writer\runtime\world` directory to
   `$reader\runtime\world` (which must not already exist). Preserve the writer.
   Run the reader in a fresh process and require all 13 tests to pass and
   `R19 NATIVE CLAIM READ PASS`. A process exit code alone is not a pass.

From the project root (PowerShell):

```powershell
$shop = 'src/test/fixtures/shop'
.\gradlew.bat --no-daemon --no-configuration-cache --init-script "$shop/shop.init.gradle" --init-script "$shop/r19-native.init.gradle" "-Pr19NativeDirectory=$writer" -Pr19NativeStage=write runGameTestServer
# Check writer results, then copy the saved world before starting the reader.
Copy-Item -LiteralPath "$writer/runtime/world" -Destination "$reader/runtime/world" -Recurse
.\gradlew.bat --no-daemon --no-configuration-cache --init-script "$shop/shop.init.gradle" --init-script "$shop/r19-native.init.gradle" "-Pr19NativeDirectory=$reader" -Pr19NativeStage=read runGameTestServer
```

## Workflow

Development coordination and AI worker procedures are maintained separately in [`GianniGr/gianni-multi-ai-workflows`](https://github.com/GianniGr/gianni-multi-ai-workflows), under `projects/rac-mc-mod/`. The setup PR is merged and workflow PR #18 moved the project workflow into that directory.

## Legal

This is an unofficial fan project and is not affiliated with or endorsed by Insomniac Games or Sony Interactive Entertainment. Original game assets are not included in this repository.

## License

The source code of this project is released under the [MIT licence](LICENSE).

The licence covers the source code only. It grants no rights to the original Ratchet & Clank
assets of Insomniac Games or Sony Interactive Entertainment; those assets are not part of this
repository and have to be imported by the player from a disc image of their own.
