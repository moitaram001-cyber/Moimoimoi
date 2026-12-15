# Changelog

## 3.3.0 — Smart Blueprint Cyan
- Added blueprint quarter-turn rotation (0°, 90°, 180°, 270°) around the origin.
- Added independent X/Z mirroring before rotation.
- Added world X/Y/Z origin offsets for moving the blueprint without editing its JSON.
- Preview and placement share one coordinate transform, preventing visual/build position drift.
- Existing placement confirmation, retry, safety, and ghost preview behavior retained.

## 3.2.0 — Ghost Placement Cyan
- Added cyan schematic hologram preview with current, blocked, and completed position colors.
- Added preview-only mode, preview render cap, and completed-position visibility setting.

## 3.3.1
See README "3.3.1 — Bug-fix release".

## 3.4.0
- Schematic Builder: movement mode (WALK).

## 3.5.0
- Removed all settings; modules are plain ON/OFF with built-in defaults. Sample blueprint auto-created.

## 3.5.1
- Easy Place: continuous while enabled; chat diagnostics.

## 3.6.0
- Auto-refill from backpack (`InventoryRefill`).

## 3.7.0
- LitematicReader + auto-load newest .litematic from schematics/.

## 3.8.0
- Orientation-aware placement (state search + server-side rotation), palette/JSON properties.

## 3.9.0
- schematic-easy-place module (blueprint-aware look-to-place).

## 3.9.0 — Build verification
- Prepared the project at the repository root for Minecraft 1.21.11, Fabric Loader 0.18.1 and Java 21.
- Resolved the verified Meteor 1.21.11 snapshot build and made Gradle repository resolution compatible with Fabric Loom.
- `./gradlew clean build --stacktrace` and JUnit test tasks pass locally.
- GitHub Actions run 49528290465 passed.
- Verified `Shinnono-1.21.11.jar`: valid ZIP, `fabric.mod.json` entrypoint `vn.shinnono.Shinnono`, and no bundled `meteordevelopment/meteorclient` classes.
- Not tested in real Minecraft.

## 4.0.0 — Blueprint Aura and Easy Place Interaction
- Added ON/OFF `schematic-aura` module using shared `BlueprintSession` loading and orientation search.
- Aura places bottom-up, waits for server confirmation, skips unsupported positions and stops on completion or missing materials.
- Easy Place now searches vanilla placement orientations for directional/redstone blocks and sends server-side rotation before the use packet.
- Easy Place sends normal 1.21.11 shift input packets around placements against GUI blocks, then restores prior input state.
- Litematica hologram assist skipped: Litematica/MaLiLib metadata returned 404 from the Masa Maven, with no 1.21.11 matching version available.
- Not tested in real Minecraft.
