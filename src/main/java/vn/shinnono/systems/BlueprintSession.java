package vn.shinnono.systems;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import vn.shinnono.core.LitematicReader;
import vn.shinnono.inventory.InventoryRefill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class BlueprintSession {
    public static final int MAX_BLOCKS = 10_000;
    public static final int MAX_LITEMATIC_BLOCKS = 100_000;
    public static final int MAX_OFFSET = 128;
    public static final String DEFAULT_FILE = "config/shinnono/schematics/house.json";

    private static final String[] ORIENT_PROPS = {"facing", "half", "type", "axis", "rotation", "face", "orientation"};
    private static final float[] SEARCH_YAWS = {0f, 90f, 180f, -90f};
    private static final float[] SEARCH_PITCHES = {0f, 90f, -90f};

    private final List<Entry> blocks = new ArrayList<>();
    private BlockPos origin = BlockPos.ZERO;

    public record Entry(int x, int y, int z, Block block, String name, Map<String, String> props) {}
    public record Plan(BlockHitResult hit, BlockState state, float yaw, float pitch, boolean rotate) {}

    public List<Entry> blocks() { return blocks; }

    public void clear() {
        blocks.clear();
        origin = BlockPos.ZERO;
    }

    public BlockPos origin() { return origin; }

    public void setOrigin(BlockPos origin) { this.origin = origin; }

    public void loadNewestOrJson(Minecraft mc) throws Exception {
        Path gameDir = FabricLoader.getInstance().getGameDir();
        Path litematic = newestLitematic(gameDir.resolve("schematics"));
        if (litematic != null) {
            loadLitematic(litematic);
        } else {
            Path path = gameDir.resolve(DEFAULT_FILE);
            if (!Files.exists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, sample());
            }
            loadJson(path);
        }
        origin = mc.player.blockPosition().relative(mc.player.getDirection(), 2);
    }

    public BlockPos blueprintPos(Entry entry) {
        return origin.offset(entry.x, entry.y, entry.z);
    }

    public void loadJson(Path path) throws Exception {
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
            if (!object.has("block") || !object.get("block").isJsonPrimitive())
                throw new IllegalArgumentException("Missing block identifier.");
            String rawFull = object.get("block").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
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
        sort(parsed);
        blocks.clear();
        blocks.addAll(parsed);
    }

    public void loadLitematic(Path path) throws Exception {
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
        sort(parsed);
        blocks.clear();
        blocks.addAll(parsed);
    }

    public FindItemResult findWantedInHotbar(Entry entry) {
        Predicate<ItemStack> wanted = stack -> !stack.isEmpty() && stack.getItem() instanceof BlockItem bi && bi.getBlock() == entry.block();
        FindItemResult found = InvUtils.findInHotbar(wanted);
        if (!found.found()) {
            InventoryRefill.refill(wanted);
        }
        return found;
    }

    public Plan findVanillaPlan(Minecraft mc, BlockPos target, ItemStack stack, double reach) {
        Vec3 eye = mc.player.getEyePosition();
        float originalYaw = mc.player.getYRot(), originalPitch = mc.player.getXRot();
        float[] yaws = {originalYaw, 0f, 90f, 180f, -90f};
        float[] pitches = {originalPitch, 0f, -90f, 90f};
        Plan best = null;
        double bestDistance = Double.MAX_VALUE;
        try {
            for (Direction direction : Direction.values()) {
                BlockPos support = target.relative(direction);
                BlockState supportState = mc.level.getBlockState(support);
                if (supportState.isAir() || supportState.canBeReplaced()) continue;
                Direction face = direction.getOpposite();
                double[] heights = face.getAxis().isHorizontal()
                    ? new double[] {0, 0.25, -0.25} : new double[] {0};
                for (double dy : heights) {
                    Vec3 point = Vec3.atCenterOf(support).add(face.getStepX() * 0.5,
                        face.getStepY() * 0.5 + dy, face.getStepZ() * 0.5);
                    double distance = eye.distanceToSqr(point);
                    if (distance > reach * reach) continue;
                    BlockHitResult hit = new BlockHitResult(point, face, support, false);
                    for (float yaw : yaws) {
                        for (float pitch : pitches) {
                            mc.player.setYRot(yaw);
                            mc.player.setXRot(pitch);
                            BlockPlaceContext context = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, stack, hit);
                            if (!context.canPlace() || !context.getClickedPos().equals(target)) continue;
                            BlockState state = ((BlockItem) stack.getItem()).getBlock().getStateForPlacement(context);
                            if (state == null || !state.canSurvive(mc.level, target)
                                || !mc.level.isUnobstructed(state, target, CollisionContext.of(mc.player))) continue;
                            if (distance < bestDistance) {
                                bestDistance = distance;
                                best = new Plan(hit, state, yaw, pitch, true);
                            }
                        }
                    }
                }
            }
        } finally {
            mc.player.setYRot(originalYaw);
            mc.player.setXRot(originalPitch);
        }
        return best;
    }

    public Plan findPlan(Minecraft mc, BlockPos target, Entry entry, ItemStack stack, double reach) {
        boolean orient = controllable(entry);
        Vec3 eye = mc.player.getEyePosition();
        float originalYaw = mc.player.getYRot(), originalPitch = mc.player.getXRot();
        Plan best = null;
        int bestScore = -1;
        double bestDistance = Double.MAX_VALUE;
        try {
            for (Direction direction : Direction.values()) {
                BlockPos support = target.relative(direction);
                BlockState supportState = mc.level.getBlockState(support);
                if (supportState.isAir() || supportState.canBeReplaced()) continue;
                if (!mc.player.isShiftKeyDown() && supportState.getMenuProvider(mc.level, support) != null) continue;
                Direction face = direction.getOpposite();
                double[] heights = orient && face.getAxis().isHorizontal() ? new double[] {0, 0.25, -0.25} : new double[] {0};
                for (double dy : heights) {
                    Vec3 point = Vec3.atCenterOf(support).add(face.getStepX() * 0.5,
                        face.getStepY() * 0.5 + dy, face.getStepZ() * 0.5);
                    double distance = eye.distanceToSqr(point);
                    if (distance > reach * reach) continue;
                    BlockHitResult hit = new BlockHitResult(point, face, support, false);
                    float[] yaws = orient ? SEARCH_YAWS : new float[] {originalYaw};
                    float[] pitches = orient ? SEARCH_PITCHES : new float[] {originalPitch};
                    for (float yaw : yaws) {
                        for (float pitch : pitches) {
                            if (orient) {
                                mc.player.setYRot(yaw);
                                mc.player.setXRot(pitch);
                            }
                            BlockPlaceContext context = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, stack, hit);
                            if (!context.canPlace() || !context.getClickedPos().equals(target)) continue;
                            BlockState state = entry.block().getStateForPlacement(context);
                            if (state == null || !state.canSurvive(mc.level, target)
                                || !mc.level.isUnobstructed(state, target, CollisionContext.of(mc.player))) continue;
                            int score = orient ? matchScore(state, entry.props()) : 0;
                            if (score > bestScore || (score == bestScore && distance < bestDistance)) {
                                bestScore = score;
                                bestDistance = distance;
                                best = new Plan(hit, state, yaw, pitch, orient);
                            }
                        }
                    }
                }
            }
        } finally {
            mc.player.setYRot(originalYaw);
            mc.player.setXRot(originalPitch);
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

    private static void sort(List<Entry> entries) {
        entries.sort(Comparator.comparingInt((Entry block) -> block.y())
            .thenComparingInt(block -> block.z()).thenComparingInt(block -> block.x()));
    }

    private static Map<String, Block> blockLookup() {
        Map<String, Block> map = new HashMap<>();
        for (var key : BuiltInRegistries.BLOCK.keySet()) map.put(key.toString(), BuiltInRegistries.BLOCK.getValue(key));
        return map;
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

    private static int integer(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
            || !object.get(key).getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Invalid integer field: " + key);
        return object.get(key).getAsInt();
    }

    private static String sample() {
        return "{\n  \"blocks\": [\n"
            + "    { \"x\": 0, \"y\": 0, \"z\": 0, \"block\": \"minecraft:stone\" },\n"
            + "    { \"x\": 1, \"y\": 0, \"z\": 1, \"block\": \"minecraft:stone\" }\n  ]\n}\n";
    }
}
