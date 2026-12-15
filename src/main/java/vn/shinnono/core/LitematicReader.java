package vn.shinnono.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Minimal, dependency-free reader for Litematica {@code .litematic} files
 * (gzip-compressed NBT). Returns every non-air block position, normalised so
 * that the minimum corner of the whole schematic is (0, 0, 0).
 * Block-state properties are read but not exposed (only the block id is used).
 */
public final class LitematicReader {
    public record Placement(int x, int y, int z, String block, Map<String, String> props) { }

    private LitematicReader() { }

    public static List<Placement> read(InputStream raw, int maxBlocks) throws IOException {
        Object root;
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(raw))) {
            if (in.readByte() != 10) throw new IOException("Not an NBT compound file");
            in.readUTF();
            root = readTag(in, (byte) 10, 0);
        }
        Map<String, Object> rootMap = asMap(root, "root");
        Map<String, Object> regions = asMap(rootMap.get("Regions"), "Regions");
        if (regions.isEmpty()) throw new IOException("Schematic has no regions");

        List<Placement> out = new ArrayList<>();
        for (Object regionObj : regions.values()) {
            Map<String, Object> region = asMap(regionObj, "region");
            Map<String, Object> pos = asMap(region.get("Position"), "Position");
            Map<String, Object> size = asMap(region.get("Size"), "Size");
            int px = intOf(pos.get("x")), py = intOf(pos.get("y")), pz = intOf(pos.get("z"));
            int sx = intOf(size.get("x")), sy = intOf(size.get("y")), sz = intOf(size.get("z"));
            int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
            // Negative sizes extend the region backwards from Position.
            int ox = px + (sx < 0 ? sx + 1 : 0);
            int oy = py + (sy < 0 ? sy + 1 : 0);
            int oz = pz + (sz < 0 ? sz + 1 : 0);

            List<Object> paletteRaw = asList(region.get("BlockStatePalette"), "BlockStatePalette");
            String[] palette = new String[paletteRaw.size()];
            @SuppressWarnings("unchecked")
            Map<String, String>[] paletteProps = new Map[palette.length];
            for (int i = 0; i < palette.length; i++) {
                Map<String, Object> entry = asMap(paletteRaw.get(i), "palette entry");
                Object name = entry.get("Name");
                palette[i] = name instanceof String s ? s : "minecraft:air";
                Map<String, String> props = new java.util.HashMap<>();
                if (entry.get("Properties") instanceof Map<?, ?> pm) {
                    for (Map.Entry<?, ?> e : pm.entrySet()) {
                        if (e.getKey() instanceof String k && e.getValue() instanceof String v) props.put(k, v);
                    }
                }
                paletteProps[i] = Map.copyOf(props);
            }
            if (palette.length == 0) continue;
            Object statesObj = region.get("BlockStates");
            if (!(statesObj instanceof long[] states)) throw new IOException("Missing BlockStates");

            long volume = (long) ax * ay * az;
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.length - 1));
            long mask = (1L << bits) - 1L;
            if ((volume * bits + 63) / 64 > states.length) throw new IOException("BlockStates array too short");

            for (int y = 0; y < ay; y++) {
                for (int z = 0; z < az; z++) {
                    for (int x = 0; x < ax; x++) {
                        long index = ((long) y * az + z) * ax + x;
                        int id = (int) getPacked(states, index, bits, mask);
                        if (id >= palette.length) throw new IOException("Palette index out of range");
                        String name = palette[id];
                        if (isAir(name)) continue;
                        if (out.size() >= maxBlocks)
                            throw new IOException("Schematic has more than " + maxBlocks + " blocks");
                        out.add(new Placement(ox + x, oy + y, oz + z, name, paletteProps[id]));
                    }
                }
            }
        }
        if (out.isEmpty()) return out;

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        for (Placement p : out) {
            minX = Math.min(minX, p.x());
            minY = Math.min(minY, p.y());
            minZ = Math.min(minZ, p.z());
        }
        List<Placement> normalised = new ArrayList<>(out.size());
        for (Placement p : out) normalised.add(new Placement(p.x() - minX, p.y() - minY, p.z() - minZ, p.block(), p.props()));
        return normalised;
    }

    static long getPacked(long[] arr, long index, int bits, long mask) {
        long startBit = index * bits;
        int startLong = (int) (startBit >>> 6);
        int endLong = (int) (((index + 1) * bits - 1) >>> 6);
        int offset = (int) (startBit & 63);
        if (startLong == endLong) return (arr[startLong] >>> offset) & mask;
        int endOffset = 64 - offset;
        return ((arr[startLong] >>> offset) | (arr[endLong] << endOffset)) & mask;
    }

    private static boolean isAir(String name) {
        return name.equals("minecraft:air") || name.equals("minecraft:cave_air") || name.equals("minecraft:void_air");
    }

    // ---- tiny NBT parser ----------------------------------------------------

    private static Object readTag(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > 64) throw new IOException("NBT nested too deeply");
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: {
                int n = checkLen(in.readInt());
                byte[] b = new byte[n];
                in.readFully(b);
                return b;
            }
            case 8: return in.readUTF();
            case 9: {
                byte t = in.readByte();
                int n = checkLen(in.readInt());
                List<Object> list = new ArrayList<>(Math.min(n, 4096));
                for (int i = 0; i < n; i++) list.add(readTag(in, t, depth + 1));
                return list;
            }
            case 10: {
                Map<String, Object> map = new java.util.HashMap<>();
                while (true) {
                    byte t = in.readByte();
                    if (t == 0) return map;
                    String name = in.readUTF();
                    map.put(name, readTag(in, t, depth + 1));
                }
            }
            case 11: {
                int n = checkLen(in.readInt());
                int[] a = new int[n];
                for (int i = 0; i < n; i++) a[i] = in.readInt();
                return a;
            }
            case 12: {
                int n = checkLen(in.readInt());
                long[] a = new long[n];
                for (int i = 0; i < n; i++) a[i] = in.readLong();
                return a;
            }
            default: throw new IOException("Unknown NBT tag type " + type);
        }
    }

    private static int checkLen(int n) throws IOException {
        if (n < 0 || n > 64_000_000) throw new IOException("Invalid NBT length " + n);
        return n;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o, String what) throws IOException {
        if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
        throw new IOException("Expected compound for " + what);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object o, String what) throws IOException {
        if (o instanceof List<?> l) return (List<Object>) l;
        throw new IOException("Expected list for " + what);
    }

    private static int intOf(Object o) throws IOException {
        if (o instanceof Number n) return n.intValue();
        throw new IOException("Expected number");
    }
}
