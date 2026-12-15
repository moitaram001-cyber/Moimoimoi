# Shinnono VIP 3.9.0 audit

## Implemented
- Easy Place: ON/OFF module with face placement, block selection, validation, retry back-off and chat diagnostics.
- Schematic Builder: ON/OFF module with JSON/Litematic loading, hologram colors, movement, confirmation-aware placement and orientation handling.
- Schematic Easy Place: ON/OFF look-to-place mode using the same blueprint and orientation logic; no movement or auto placement elsewhere.
- Litematic Reader: multiple regions, signed dimensions, bit-packed block states, 100,000-block limit and unit tests.
- Placement Timer and inventory refill support.

## Build verification
- Local `./gradlew clean build --stacktrace`: successful.
- PlacementTimerTest and LitematicReaderTest executed by Gradle test task.
- GitHub Actions run 49528290465: successful.
- Downloaded artifact: `Shinnono-1.21.11.jar` passed `unzip -t`.
- Fabric metadata contains entrypoint `vn.shinnono.Shinnono`.
- JAR contains no `meteordevelopment/meteorclient` classes.

## 4.0.0 features
- `schematic-aura` is registered and uses shared blueprint loading, transform and orientation search.
- Easy Place uses vanilla orientation search and sends `ServerboundPlayerInputPacket` sneak state for GUI blocks.

## Limitations
- Litematica hologram assist skipped because Masa Maven metadata for Litematica and MaLiLib returned 404; no verified 1.21.11 compileOnly coordinates.
- Not tested in real Minecraft.
