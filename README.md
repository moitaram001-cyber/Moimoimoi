# Moimoimoi
---

# Shinnono VIP 3.1.0 — Placement Engine (Cyan)

Meteor Client addon for Minecraft **1.21.11** (Fabric), Java 21.

## Included

### Easy Place Pro
- Hold-to-place or continuous mode.
- Hotbar auto-switch with optional silent return.
- Optional face rotation (camera is not restored, because the server uses your rotation to orient directional blocks).
- Container protection (sneak to override).
- Reach, replaceability, build-height, survival-state and entity-obstruction checks.
- Duplicate suppression and retry back-off after rejected attempts.
- Optional pause while moving and ground-only placement.
- Optional session placement counter in debug log.
- Configurable tick delay and debug logging.

### Build Assist (expanded)
- Offhand-first block selection (main hand remains preferred; offhand is used before hotbar search when enabled).
- Optional same-block skip (off by default; it blocks slab merging) to avoid redundant placement attempts.
- Uses the selected hand consistently for placement-context validation, interaction and swing.

### Schematic Builder (upgraded in 3.1.0)
- Reads a bounded JSON block list (up to 10,000 entries; offsets limited to +/-128).
- Uses the player position plus two blocks forward as the build origin when activated.
- Sorts blocks bottom-up and waits when a support block is not ready yet.
- Chooses the nearest usable support face and enforces actual Minecraft interaction reach.
- Validates replaceability, build height, placement context, survival state, and entity obstruction before each attempt.
- Does not count a click as a completed block: it waits for the target world state to confirm the requested block.
- Retries rejected or unconfirmed placements with a configurable delay and attempt limit; optionally stops instead of skipping.
- Optional pause while moving, silent hotbar return, fast placement delay (0 = every tick), and stop-on-missing-material.
- Example blueprint: `examples/starter-platform.json`. Copy it to `config/shinnono/schematics/house.json` or change the module file setting.

**Format note:** this release supports Shinnono JSON blueprints, not WorldEdit `.schem` / `.litematic` files. Block-state properties, entities, rotations, and advanced multi-block placement are not imported.

### Cyan identity
The Meteor category accent is cyan (`0,220,255`) and the addon is labeled **Shinnono VIP**.

## Build

Requires JDK 21 and network access to the Gradle, Fabric and Meteor Maven repositories:

```bash
./gradlew clean build
```

Windows: `gradlew.bat clean build`

Expected remapped artifact: `build/libs/Shinnono-1.21.11.jar`.

Put the JAR in the Minecraft `mods/` folder alongside Fabric Loader and a compatible Meteor Client build.

## Schematic JSON format

Each entry contains integer offsets `x`, `y`, `z` and a registry block ID such as `minecraft:stone`. Coordinates are relative to the origin described above. Required blocks are taken from the backpack automatically. Start in a safe test area; unsupported targets or occupied positions may be skipped.

## Placement Engine 3.1.0 notes

The builder now uses confirmation-aware placement rather than advancing immediately when the client accepts a click. This reduces skipped blocks caused by rejected interactions or server corrections. It still uses ordinary Minecraft interactions; it does not bypass server reach, protection, anti-cheat, or placement rules.

## Verification notes

The source includes a pure Java placement timer test. A complete Minecraft/Meteor build and in-game test must be run in an environment that can download Gradle and resolve Fabric/Meteor dependencies. This source archive does not include those dependencies.


## 3.2.0 — Ghost Placement Cyan

- Added a cyan hologram preview for schematic positions.
- Current placement is highlighted in amber; blocked/occupied positions are red; completed positions are green.
- Added a per-frame preview render cap (32–2048, default 512) to reduce rendering cost on large schematics.
- Added preview-only mode and an option to hide completed positions.


## Smart Blueprint (3.3.0)
The Schematic Builder preview settings now include:
- `blueprint-rotation`: 0, 90, 180, or 270 degree quarter-turns around the blueprint origin.
- `mirror-x` / `mirror-z`: mirror local blueprint coordinates before rotation.
- `origin-offset-x`, `origin-offset-y`, `origin-offset-z`: move the blueprint in world coordinates.

The transformed coordinates are used by both ghost preview and block placement. Rotation/mirroring affects block positions; it does not rewrite directional properties inside block states (the JSON format currently stores block identifiers only).


## 3.3.1 — Bug-fix release
- Fixed Registry/Identifier API usage that would not compile on 1.21.11 (block lookup is now version-agnostic).
- Schematic Builder: gives up on a target after 200 ticks of being unable to place (was an infinite silent stall); skips container supports; resolves the file path against the game directory; errors in tick disable the module instead of crashing.
- Easy Place: removed `restore-rotation` (it reverted the camera before the server saw it and desynced directional blocks); `skip-same-block` default off.
- Still not compiled or tested in-game by the author of this fix; run CI.

## 3.4.0 — Movement mode
Schematic Builder has a new **Movement** group: `move-mode` (OFF / WALK) and `sprint`.
In WALK mode, when the next block is out of reach the builder faces it, holds forward, and jumps when blocked; it stops as soon as the block is in reach, on finish, on any open screen, on death, and on disable. It only presses normal movement keys (no velocity changes), so server movement rules still apply. Default is OFF. Walking into hazards (lava, cliffs) is not avoided — use in a safe area. Not compiled or tested in-game yet.

## 3.5.0 — One-click mode
All module settings were removed. Each module is just ON/OFF:
- **Easy Place:** turn on: places the held block (or switches to a hotbar/offhand block) at the face you look at.
- **Schematic Builder:** turn on: loads `config/shinnono/schematics/house.json` (a sample is created if missing), shows the cyan ghost preview, walks to each block, places it with confirmation, stops when finished or when a material is missing from the hotbar.

## 3.5.1
- Easy Place no longer requires holding right-click (works on touch launchers) and prints a chat hint (max every 2s) explaining why it cannot place.

## 3.6.0
- Both modules now pull blocks from the backpack (main inventory) into the hotbar automatically (empty hotbar slot preferred).

## 3.7.0 — Litematica files
Schematic Builder now builds directly from Litematica: it loads the **newest `.litematic`** in the game's `schematics/` folder (the Litematica default). If there is none, it falls back to the JSON file / sample.
- Reads all regions, up to 100,000 non-air blocks; builds bottom-up from the player position + 2 blocks forward (the schematic's minimum corner is the origin).
- Block-state properties (stair/door direction, etc.) are NOT applied; only the block type. Blocks from mods that are not installed are skipped.
- It reads the file, not Litematica's in-game placement, so it does not follow where you positioned the hologram in Litematica. Stand where you want the build to start.

## 3.8.0 — Correct block orientation
The builder now places blocks facing the way the blueprint says (stairs, slabs top/bottom, logs/pillars axis, furnaces, pistons, observers, signs/banners rotation, etc.).
- Reads block-state properties from `.litematic` palettes; JSON blueprints accept `"block": "minecraft:oak_stairs[facing=north,half=top]"` or a `"properties": {...}` object.
- For each block it simulates the game's own `getStateForPlacement` over support faces, upper/lower hit height and 12 look directions, picks the best match, sends that rotation to the server *before* the place packet (Meteor `Rotations`), then places. Your camera is not moved.
- Only placement-dependent properties are matched (facing, half, type, axis, rotation, face, orientation). Neighbour-dependent ones (stair corner shape, fence/wall connections, door hinge, chest side) are left to the game. Double slabs and blocks with no reachable orientation fall back to the closest match.
- Blocks already standing in the right spot count as done by block type only (a wrongly-rotated existing block is not replaced).
- Not compiled or tested in-game yet (relies on `Rotations.rotate(yaw, pitch, Runnable)`).

## 3.9.0 — Schematic Easy Place (look-to-place by blueprint)
New module **schematic-easy-place** (same ON/OFF-only style). It loads the same blueprint as Schematic Builder (newest `.litematic` in `schematics/`, else JSON), draws the cyan ghost within 12 blocks, and when you look at a face whose neighbouring position is part of the blueprint, it places the **right block with the right orientation** there (taking it from hotbar/backpack). Nothing is placed or walked automatically; looking elsewhere does nothing.
- The blueprint origin is fixed when you enable the module (your position + 2 blocks forward), as in Schematic Builder.
- It does not read Litematica's in-game hologram position (that would need Litematica's API as a dependency).

## 3.9.0 build status

- Java 21, Fabric Loader 0.18.1, Minecraft 1.21.11 and Mojang mappings.
- Local Gradle build and tests pass.
- GitHub Actions run: https://github.com/moitaram001-cyber/Moimoimoi/actions/runs/49528290465
- Verified artifact: `build/libs/Shinnono-1.21.11.jar` and downloaded Actions artifact `Shinnono-1.21.11.jar`.
- Added modules: `easy-place`, `schematic-builder`, `schematic-easy-place`.
- Not tested in real Minecraft.

## 4.0.0 status

- Added ON/OFF `schematic-aura`: shared blueprint loading, bottom-up in-range placement, confirmation waits and missing-material stop.
- Easy Place now uses vanilla orientation search and normal shift input packets for GUI blocks.
- `litematica-assist` is skipped because the Masa Maven metadata was unavailable for 1.21.11; no `fi/dy/masa` classes are referenced or bundled.
- Meteor remains pinned to `1.21.11-20260810.140237-86`.
- Not tested in real Minecraft.
