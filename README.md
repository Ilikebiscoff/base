# BaseHunter (Fabric, Minecraft 26.1.2)

Client-side mod that searches for player bases by itself: scan, freecam pass over anything suspicious, `/rtp`, repeat.
When a base is confirmed it saves the coordinates and logs out.

## Install
Put the jar in `mods/` with Fabric Loader 0.19.5+ and Fabric API for 26.1.2 (Java 25).

## Keys (Controls > BaseHunter)
- **Right Ctrl** - start / stop the search
- **Right Shift** - menu
- **End** - with a menu open, print its item names to chat (for `rtpClicks`)

## The loop
1. Starts 5 seconds after joining a server (`Start on join`). Never by itself in singleplayer.
2. Scans every loaded chunk. Each of the 30 checks that passes adds points to a spot.
3. At `Suspect at` points (5) the freecam flies around it while it is scanned again.
4. At `Confirm at` points (10) it is a base: alert, saved to `config/basehunter-finds.txt`, log out.
   Otherwise it is dismissed and the search goes on with `/rtp`.

A base in `basehunter-finds.txt` never triggers again.

## Checks
In `Check.java`; toggle them in the menu. Three kinds of evidence count:
- blocks world generation never places (`unnatural_blocks.txt`, made by `tools/unnatural_blocks.py`)
- every redstone component except ores, and armour stands
- chest clusters, light, growth and tunnels

Redstone and armour stands also generate, so next to a village, mineshaft, trial chamber or similar they add no points.
Blocks left behind by PvP (obsidian, ender chests, respawn anchors...) are ignored.

*Unnatural light* follows light underground to a source that never generates there; *hidden light* finds no source at
all, so the server is hiding the block. The growth checks look for areas where nearly everything is fully grown, which
only happens where a chunk has been loaded for a long time.

## ESP
Pink: unnatural blocks. Red: redstone. White: armour stands. Yellow: underground light. Orange: chests in a suspected
base. The nearest `maxEspBlocks` (400) are drawn.

## Learning
Everything the search does on a real server is written to `config/basehunter-learning/`, only on this computer:
- `improve.md` - what to work on: stuck `/rtp` menus (with the item names they really have), missed bases, false alarms,
  finds nobody has judged yet, and how each check is doing
- `log.jsonl` - the raw data; the learned points come from it, so deleting it forgets everything
- `screenshots/` - the last 100 spots and `/rtp` problems (they show whatever was on screen, chat included)

Answer with *Real base* / *False alarm* on the logout screen, or *Real base here* / *Not a base here* in the menu, also
for a base it missed. Two answers against a check take a point off it, two for it add one (at most +2).

A round of improving: play, read `improve.md` with its screenshots, change `Check.java`, `Tag.java` or the config, run
the tests, push. Installed copies update themselves.

## Config
`config/basehunter.json`, reloaded when the menu opens. For a server's teleport menu set `rtpCommand` and `rtpClicks`
(item names to click, in order; empty if there is no menu).

## Development
    ./gradlew build                 # jar in build/libs
    ./gradlew runClientGameTest     # real client: every check, then the full loop on a local server

`BASEHUNTER_TEST=checks` or `=loop` runs one half. `=terrain` and `=structures` print what natural terrain and generated
structures score, for tuning.
