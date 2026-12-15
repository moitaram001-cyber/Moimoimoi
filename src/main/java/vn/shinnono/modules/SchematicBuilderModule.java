package vn.shinnono.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import vn.shinnono.Shinnono;
import vn.shinnono.core.LitematicReader;
import vn.shinnono.inventory.InventoryRefill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Builds a bounded JSON plan with server-validated, confirmed block placement. */
public class SchematicBuilderModule extends Module {
    private static final int MAX_BLOCKS = 10_000;
    private static final int MAX_OFFSET = 128;
    private static final int MAX_LITEMATIC_BLOCKS = 100_000;
    private static final int MAX_SKIP_PER_TICK = 256;
    /** Block-state properties that depend on how/where the block is placed (not on neighbours). */
    private static final String[] ORIENT_PROPS = {"facing", "half", "type", "axis", "rotation", "face", "orientation"};
    private static final float[] SEARCH_YAWS = {0f, 90f, 180f, -90f};
    private static final float[] SEARCH_PITCHES = {0f, 90f, -90f};
    private static final int CONFIRM_TICKS = 8;
    private static final int STALL_LIMIT = 200;
    private static final Color PREVIEW_SIDE = new Color(0, 210, 255, 35);
    private static final Color PREVIEW_LINE = new Color(0, 225, 255, 210);
    private static final Color CURRENT_SIDE = new Color(255, 210, 40, 55);
    private static final Color CURRENT_LINE = new Color(255, 220, 55, 230);
    private static final Color BLOCKED_SIDE = new Color(255, 55, 65, 45);
    private static final Color BLOCKED_LINE = new Color(255, 65, 75, 210);
    private static final Color DONE_SIDE = new Color(80, 220, 130, 25);
    private static final Color DONE_LINE = new Color(80, 220, 130, 90);

    // No user settings: turn the module on and it loads, previews, walks and builds by itself.
    public static final String DEFAULT_FILE = "config/shinnono/schematics/house.json";
    private static final int PLACE_DELAY = 1;
    private static final int RETRY_DELAY = 3;
    private static final int MAX_RETRIES = 4;
    private static final int BUILD_RANGE = 5;
    private static final int PREVIEW_LIMIT = 512;
    private static final String SAMPLE = "{\n  \"blocks\": [\n"
        + "    { \"x\": 0, \"y\": 0, \"z\": 0, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 1, \"y\": 0, \"z\": 0, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 2, \"y\": 0, \"z\": 0, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 0, \"y\": 0, \"z\": 1, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 1, \"y\": 0, \"z\": 1, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 2, \"y\": 0, \"z\": 1, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 0, \"y\": 0, \"z\": 2, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 1, \"y\": 0, \"z\": 2, \"block\": \"minecraft:stone\" },\n"
        + "    { \"x\": 2, \"y\": 0, \"z\": 2, \"block\": \"minecraft:stone\" }\n  ]\n}\n";

    private final List<Entry> blocks = new ArrayList<>();
    private BlockPos origin = BlockPos.ZERO;
    private int cursor, ticks, placed, skipped, attempts, pendingTicks, stallTicks;
    private boolean awaitingConfirmation;
    private boolean walking;


    private final boolean lookMode;
    private final Map<Long, Entry> byPos = new HashMap<>();
    private long lastNotice;

    /** Auto builder: walks and places every block of the blueprint. */
    public SchematicBuilderModule() {
        this("schematic-builder", "Builds the newest Litematica file (or JSON plan) automatically: walks, places, confirms.", false);
    }

    /**
     * @param lookMode true = Easy Place style: only places the blueprint block (with its orientation)
     *                 at the face you are looking at; nothing is walked or placed on its own.
     */
    public SchematicBuilderModule(String name, String description, boolean lookMode) {
        super(Shinnono.CATEGORY, name, description);
        this.lookMode = lookMode;
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.level == null) {
            error("Join a world before starting Schematic Builder.");
            toggle();
            return;
        }
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            // Litematica saves schematics in <game dir>/schematics: use the newest .litematic there.
            Path litematic = newestLitematic(gameDir.resolve("schematics"));
            if (litematic != null) {
                loadLitematic(litematic);
            } else {
                Path path = gameDir.resolve(DEFAULT_FILE);
                if (!Files.exists(path)) {
                    Files.createDirectories(path.getParent());
                    Files.writeString(path, SAMPLE);
                    info("No Litematica file found. Created sample blueprint at %s.", path);
                }
                load(path);
            }
            origin = mc.player.blockPosition().relative(mc.player.getDirection(), 2)
                .offset(0, 0, 0);
            byPos.clear();
            if (lookMode) {
                for (Entry e : blocks) byPos.put(blueprintPos(e).asLong(), e);
                info("Look at a spot where the cyan ghost shows a block: it will be placed with the right orientation.");
            }
            cursor = ticks = placed = skipped = attempts = pendingTicks = stallTicks = 0;
            awaitingConfirmation = false;
            info("Loaded %d blocks. Origin: %s. Keep all materials in your hotbar.", blocks.size(), origin);
        } catch (Exception e) {
            Shinnono.LOG.error("Could not load schematic", e);
            error("Could not load schematic: " + e.getMessage());
            toggle();
        }
    }

    @Override
    public void onDeactivate() {
        blocks.clear();
        byPos.clear();
        awaitingConfirmation = false;
        stopWalking();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        try {
            tick();
        } catch (RuntimeException e) {
            Shinnono.LOG.error("Schematic Builder failed, disabling module", e);
            error("Schematic Builder hit an error and was disabled (see log).");
            stopWalking();
            toggle();
        }
    }

    private void tick() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.screen != null || !mc.player.isAlive() || mc.player.isSpectator()) {
            stopWalking();
            return;
        }
        if (false && !walking) {
            Vec3 v = mc.player.getDeltaMovement();
            if (v.x * v.x + v.z * v.z > 0.0004) return;
        }
        if (false) {
            stopWalking();
            return;
        }

        if (lookMode) {
            lookTick();
            return;
        }

        if (cursor >= blocks.size()) {
            stopWalking();
            info("Build finished. Confirmed: %d, skipped: %d.", placed, skipped);
            toggle();
            return;
        }

        Entry entry = blocks.get(cursor);
        BlockPos target = blueprintPos(entry);
        Block wanted = entry.block();

        // Do not advance just because the client accepted the click. Wait for the
        // target world state to reflect the requested block before counting it.
        if (awaitingConfirmation) {
            if (mc.level.getBlockState(target).is(wanted)) {
                placed++;
                cursor++;
                attempts = pendingTicks = stallTicks = 0;
                awaitingConfirmation = false;
                ticks = 0;
                return;
            }
            if (++pendingTicks < CONFIRM_TICKS) return;
            awaitingConfirmation = false;
            pendingTicks = 0;
            attempts++;
            if (attempts >= MAX_RETRIES) {
                failTarget("server did not confirm placement", target);
                return;
            }
            ticks = -RETRY_DELAY;
            return;
        }

        if (mc.level.getBlockState(target).is(wanted)) {
            // Fast-forward over blocks that are already in place (large schematics).
            int skip = 0;
            while (cursor < blocks.size() && skip++ < MAX_SKIP_PER_TICK
                && mc.level.getBlockState(blueprintPos(blocks.get(cursor))).is(blocks.get(cursor).block())) {
                cursor++;
            }
            attempts = stallTicks = 0;
            return;
        }
        if (++ticks <= PLACE_DELAY) return;
        ticks = 0;

        if (mc.level.isOutsideBuildHeight(target)) {
            skipTarget("outside build height", target);
            return;
        }
        double allowedRange = Math.min(BUILD_RANGE, mc.player.blockInteractionRange());
        if (mc.player.distanceToSqr(Vec3.atCenterOf(target)) > allowedRange * allowedRange) {
            walkToward(target);
            stall("target out of range", target);
            return;
        }
        stopWalking();

        BlockState current = mc.level.getBlockState(target);
        if (!current.canBeReplaced()) {
            skipTarget("position occupied", target);
            return;
        }

        placeEntry(entry, target, allowedRange);
    }

    /** Look mode: place the blueprint block that belongs at the face the player is looking at. */
    private void lookTick() {
        if (++ticks <= PLACE_DELAY) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos target = hit.getBlockPos().relative(hit.getDirection());
        Entry entry = byPos.get(target.asLong());
        if (entry == null) return; // not part of the blueprint
        BlockState current = mc.level.getBlockState(target);
        if (current.is(entry.block()) || !current.canBeReplaced() || mc.level.isOutsideBuildHeight(target)) return;
        ticks = 0;
        placeEntry(entry, target, Math.min(BUILD_RANGE, mc.player.blockInteractionRange()));
    }

    private void notice(String msg) {
        long now = System.currentTimeMillis();
        if (now - lastNotice < 2000) return;
        lastNotice = now;
        info(msg);
    }

    /** Validates, picks the orientation, switches/refills the item and sends the placement. */
    private void placeEntry(Entry entry, BlockPos target, double allowedRange) {
        Block wanted = entry.block();
        java.util.function.Predicate<ItemStack> wantedStack = stack -> !stack.isEmpty()
            && stack.getItem() instanceof BlockItem bi && bi.getBlock() == wanted;
        FindItemResult found = InvUtils.findInHotbar(wantedStack);
        if (!found.found()) {
            if (InventoryRefill.refill(wantedStack)) return; // taking the block from the backpack
            if (lookMode) {
                notice("Missing " + entry.name() + " in inventory.");
            } else {
                error("Missing " + entry.name() + " in inventory. Builder stopped.");
                toggle();
            }
            return;
        }

        ItemStack stack = mc.player.getInventory().getItem(found.slot());
        double reach = Math.min(allowedRange, mc.player.blockInteractionRange());
        Plan plan = findPlan(target, entry, stack, reach);
        if (plan == null) {
            // Wait: a support block may not exist yet, we may need to step closer, or no valid orientation exists.
            if (mc.player.distanceToSqr(Vec3.atCenterOf(target)) > (allowedRange - 1) * (allowedRange - 1)) walkToward(target);
            stall("no valid support/orientation", target);
            return;
        }
        stallTicks = 0;

        boolean switched = mc.player.getMainHandItem().getItem() != wanted.asItem();
        if (switched && !InvUtils.swap(found.slot(), true)) return;

        Runnable action = () -> {
            try {
                InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, plan.hit());
                if (result.consumesAction()) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    awaitingConfirmation = true;
                    pendingTicks = 0;
                } else {
                    attempts++;
                    if (attempts >= MAX_RETRIES) failTarget("placement rejected", target);
                    else ticks = -RETRY_DELAY;
                }
            } finally {
                if (switched) InvUtils.swapBack();
            }
        };
        // Server derives facing/half from our rotation, so send it BEFORE the use packet.
        if (plan.rotate()) Rotations.rotate(plan.yaw(), plan.pitch(), action);
        else action.run();
    }

    private record Plan(BlockHitResult hit, BlockState state, float yaw, float pitch, boolean rotate) { }

    /**
     * Searches support faces, hit heights (upper/lower half) and look directions for the placement whose
     * resulting block state best matches the blueprint's orientation properties (facing, half, axis...).
     * The state is computed with the game's own getStateForPlacement, so it matches what the server will do.
     */
    private Plan findPlan(BlockPos target, Entry entry, ItemStack stack, double reach) {
        boolean orient = controllable(entry);
        Vec3 eye = mc.player.getEyePosition();
        float origYaw = mc.player.getYRot(), origPitch = mc.player.getXRot();
        Plan best = null;
        int bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        try {
            for (Direction dir : Direction.values()) {
                BlockPos support = target.relative(dir);
                BlockState ss = mc.level.getBlockState(support);
                if (ss.isAir() || ss.canBeReplaced()) continue;
                // Clicking a container/GUI block would open it instead of placing.
                if (!mc.player.isShiftKeyDown() && ss.getMenuProvider(mc.level, support) != null) continue;
                Direction face = dir.getOpposite();
                double[] heights = orient && face.getAxis().isHorizontal() ? new double[] {0, 0.25, -0.25} : new double[] {0};
                for (double dy : heights) {
                    Vec3 point = Vec3.atCenterOf(support).add(
                        face.getStepX() * 0.5, face.getStepY() * 0.5 + dy, face.getStepZ() * 0.5);
                    double dist = eye.distanceToSqr(point);
                    if (dist > reach * reach) continue;
                    BlockHitResult hit = new BlockHitResult(point, face, support, false);
                    float[] yaws = orient ? SEARCH_YAWS : new float[] {origYaw};
                    float[] pitches = orient ? SEARCH_PITCHES : new float[] {origPitch};
                    for (float yaw : yaws) {
                        for (float pitch : pitches) {
                            if (orient) {
                                mc.player.setYRot(yaw);
                                mc.player.setXRot(pitch);
                            }
                            BlockPlaceContext ctx = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, stack, hit);
                            if (!ctx.canPlace() || !ctx.getClickedPos().equals(target)) continue;
                            BlockState state = entry.block().getStateForPlacement(ctx);
                            if (state == null || !state.canSurvive(mc.level, target)
                                || !mc.level.isUnobstructed(state, target, CollisionContext.of(mc.player))) continue;
                            int score = orient ? matchScore(state, entry.props()) : 0;
                            if (score > bestScore || (score == bestScore && dist < bestDist)) {
                                bestScore = score;
                                bestDist = dist;
                                best = new Plan(hit, state, yaw, pitch, orient);
                            }
                        }
                    }
                }
            }
        } finally {
            // The search only borrows the rotation; always restore it.
            mc.player.setYRot(origYaw);
            mc.player.setXRot(origPitch);
        }
        return best;
    }

    private static boolean controllable(Entry entry) {
        if (entry.props().isEmpty()) return false;
        for (String key : ORIENT_PROPS) {
            if (entry.props().containsKey(key) && entry.block().getStateDefinition().getProperty(key) != null) return true;
        }
        return false;
    }

    private static int matchScore(BlockState state, Map<String, String> wanted) {
        int score = 0;
        for (String key : ORIENT_PROPS) {
            String value = wanted.get(key);
            if (value == null) continue;
            Property<?> property = state.getBlock().getStateDefinition().getProperty(key);
            if (property != null && valueName(state, property).equals(value)) score++;
        }
        return score;
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    /** Cyan hologram preview. Rendering is capped to keep large plans inexpensive. */
    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (!true || mc.player == null || mc.level == null || blocks.isEmpty()) return;

        int rendered = 0;
        int limit = PREVIEW_LIMIT;
        for (int i = Math.max(0, cursor - 32); i < blocks.size() && rendered < limit; i++) {
            Entry entry = blocks.get(i);
            BlockPos pos = blueprintPos(entry);
            if (lookMode && pos.distSqr(mc.player.blockPosition()) > 144) continue; // only draw nearby blocks
            boolean alreadyThere = mc.level.getBlockState(pos).is(entry.block());
            boolean current = !lookMode && isActive() && i == cursor && !alreadyThere;

            if (alreadyThere && !true) continue;

            Color side;
            Color line;
            if (alreadyThere) {
                side = DONE_SIDE;
                line = DONE_LINE;
            } else if (current) {
                side = CURRENT_SIDE;
                line = CURRENT_LINE;
            } else if (mc.level.isOutsideBuildHeight(pos) || !mc.level.getBlockState(pos).canBeReplaced()) {
                side = BLOCKED_SIDE;
                line = BLOCKED_LINE;
            } else {
                side = PREVIEW_SIDE;
                line = PREVIEW_LINE;
            }

            event.renderer.box(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1,
                side, line, ShapeMode.Both, 0);
            rendered++;
        }
    }

    /**
     * Applies mirror operations followed by clockwise quarter-turn rotations around
     * the blueprint origin. Preview and placement use this same transform.
     */
    private BlockPos blueprintPos(Entry entry) {
        int x = false ? -entry.x : entry.x;
        int z = false ? -entry.z : entry.z;
        int tx, tz;
        switch (0) {
            case 1 -> { tx = -z; tz = x; }
            case 2 -> { tx = -x; tz = -z; }
            case 3 -> { tx = z; tz = -x; }
            default -> { tx = x; tz = z; }
        }
        return origin.offset(tx, entry.y, tz);
    }

    /** Hold forward (and jump when blocked) toward the target. Only active in WALK mode. */
    private void walkToward(BlockPos target) {
        if (lookMode) return;
                Vec3 to = Vec3.atCenterOf(target);
        double dx = to.x - mc.player.getX();
        double dz = to.z - mc.player.getZ();
        if (dx * dx + dz * dz > 0.04) {
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        }
        mc.options.keyUp.setDown(true);
        mc.options.keySprint.setDown(false);
        mc.options.keyJump.setDown(mc.player.horizontalCollision && mc.player.onGround());
        walking = true;
    }

    private void stopWalking() {
        if (!walking) return;
        walking = false;
        if (mc.options == null) return;
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    private void failTarget(String reason, BlockPos target) {
        if (false) {
            error("Could not place " + target + ": " + reason + ". Builder stopped.");
            toggle();
        } else skipTarget(reason, target);
    }

    /** Called when a target cannot be attempted yet; gives up after STALL_LIMIT ticks instead of hanging forever. */
    private void stall(String reason, BlockPos target) {
        if (lookMode) return;
        if (++stallTicks >= STALL_LIMIT) {
            stallTicks = 0;
            failTarget(reason + " for " + (STALL_LIMIT / 20) + "s", target);
        }
    }

    private void skipTarget(String reason, BlockPos target) {
        if (lookMode) return;
        skipped++;
        cursor++;
        attempts = pendingTicks = ticks = stallTicks = 0;
        awaitingConfirmation = false;
        if (skipped <= 5 || skipped % 25 == 0) info("Skipped %s: %s", target, reason);
    }

    private void load(Path path) throws Exception {
        if (!Files.isRegularFile(path)) throw new IllegalArgumentException("File not found: " + path);
        JsonElement root = JsonParser.parseString(Files.readString(path));
        if (!root.isJsonObject() || !root.getAsJsonObject().has("blocks"))
            throw new IllegalArgumentException("Expected an object containing a 'blocks' array.");
        JsonArray array = root.getAsJsonObject().getAsJsonArray("blocks");
        if (array.isEmpty() || array.size() > MAX_BLOCKS)
            throw new IllegalArgumentException("Schematic must contain 1 to " + MAX_BLOCKS + " blocks.");
        Map<String, Block> lookup = blockLookup();
        List<Entry> parsed = new ArrayList<>(array.size());
        for (JsonElement item : array) {
            if (!item.isJsonObject()) throw new IllegalArgumentException("Each block must be an object.");
            JsonObject object = item.getAsJsonObject();
            int x = integer(object, "x"), y = integer(object, "y"), z = integer(object, "z");
            if (Math.abs(x) > MAX_OFFSET || Math.abs(y) > MAX_OFFSET || Math.abs(z) > MAX_OFFSET)
                throw new IllegalArgumentException("Offsets limited to +/-" + MAX_OFFSET + ".");
            if (!object.has("block")) throw new IllegalArgumentException("Missing block identifier.");
            String rawFull = object.get("block").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            // Accepts "minecraft:oak_stairs[facing=north,half=top]" and/or a "properties" object.
            Map<String, String> props = new HashMap<>();
            int bracket = rawFull.indexOf('[');
            String raw = bracket >= 0 ? rawFull.substring(0, bracket) : rawFull;
            if (bracket >= 0 && rawFull.endsWith("]")) {
                for (String kv : rawFull.substring(bracket + 1, rawFull.length() - 1).split(",")) {
                    String[] pair = kv.split("=", 2);
                    if (pair.length == 2) props.put(pair[0].trim(), pair[1].trim());
                }
            }
            if (object.has("properties") && object.get("properties").isJsonObject()) {
                for (var e : object.getAsJsonObject("properties").entrySet())
                    props.put(e.getKey().toLowerCase(java.util.Locale.ROOT), e.getValue().getAsString().toLowerCase(java.util.Locale.ROOT));
            }
            String name = raw.contains(":") ? raw : "minecraft:" + raw;
            Block block = lookup.get(name);
            if (block == null) throw new IllegalArgumentException("Unknown block: " + raw);
            if (block.defaultBlockState().isAir()) throw new IllegalArgumentException("Air cannot be placed: " + raw);
            parsed.add(new Entry(x, y, z, block, name, Map.copyOf(props)));
        }
        parsed.sort(Comparator.comparingInt((Entry block) -> block.y)
            .thenComparingInt(block -> block.z).thenComparingInt(block -> block.x));
        blocks.clear();
        blocks.addAll(parsed);
    }

    private static Path newestLitematic(Path dir) {
        if (!Files.isDirectory(dir)) return null;
        try (var stream = Files.list(dir)) {
            return stream.filter(f -> f.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".litematic"))
                .filter(Files::isRegularFile)
                .max(Comparator.comparingLong(f -> {
                    try { return Files.getLastModifiedTime(f).toMillis(); } catch (java.io.IOException e) { return 0L; }
                })).orElse(null);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    private void loadLitematic(Path path) throws Exception {
        List<LitematicReader.Placement> placements;
        try (var in = Files.newInputStream(path)) {
            placements = LitematicReader.read(in, MAX_LITEMATIC_BLOCKS);
        }
        if (placements.isEmpty()) throw new IllegalArgumentException("Litematic file contains no blocks: " + path.getFileName());
        Map<String, Block> lookup = blockLookup();
        List<Entry> parsed = new ArrayList<>(placements.size());
        int unknown = 0;
        for (LitematicReader.Placement p : placements) {
            Block block = lookup.get(p.block());
            if (block == null) { unknown++; continue; }
            parsed.add(new Entry(p.x(), p.y(), p.z(), block, p.block(), p.props()));
        }
        if (parsed.isEmpty()) throw new IllegalArgumentException("No supported blocks in " + path.getFileName());
        parsed.sort(Comparator.comparingInt((Entry block) -> block.y)
            .thenComparingInt(block -> block.z).thenComparingInt(block -> block.x));
        blocks.clear();
        blocks.addAll(parsed);
        info("Litematica file: %s (%d blocks%s).", path.getFileName(), parsed.size(),
            unknown > 0 ? ", " + unknown + " unknown skipped" : "");
    }

    // Version-agnostic registry lookup (the id class was renamed in 1.21.11).
    private static Map<String, Block> blockLookup() {
        Map<String, Block> map = new HashMap<>();
        for (var key : BuiltInRegistries.BLOCK.keySet()) map.put(key.toString(), BuiltInRegistries.BLOCK.getValue(key));
        return map;
    }

    private int integer(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
            || !object.get(key).getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Invalid integer field: " + key);
        return object.get(key).getAsInt();
    }

    private record Entry(int x, int y, int z, Block block, String name, Map<String, String> props) { }
}
