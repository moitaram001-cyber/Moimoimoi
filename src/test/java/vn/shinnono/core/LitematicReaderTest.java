package vn.shinnono.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;

class LitematicReaderTest {
    private static void named(DataOutputStream o, int type, String name) throws IOException {
        o.writeByte(type);
        o.writeUTF(name);
    }

    private static void intTag(DataOutputStream o, String name, int v) throws IOException {
        named(o, 3, name);
        o.writeInt(v);
    }

    private static void vec(DataOutputStream o, String name, int x, int y, int z) throws IOException {
        named(o, 10, name);
        intTag(o, "x", x);
        intTag(o, "y", y);
        intTag(o, "z", z);
        o.writeByte(0);
    }

    /** 2x1x2 region: palette [air, stone, glass]; blocks (x,z): (0,0)=stone (1,0)=air (0,1)=glass (1,1)=stone */
    private static byte[] sample() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(bos))) {
            named(o, 10, "");
            named(o, 10, "Regions");
            named(o, 10, "r");
            vec(o, "Position", 5, 10, 5);
            vec(o, "Size", 2, 1, 2);
            named(o, 9, "BlockStatePalette");
            o.writeByte(10);
            o.writeInt(3);
            for (String n : new String[] {"minecraft:air", "minecraft:stone", "minecraft:glass"}) {
                named(o, 8, "Name");
                o.writeUTF(n);
                if (n.endsWith("stone")) {
                    named(o, 10, "Properties");
                    named(o, 8, "facing");
                    o.writeUTF("north");
                    o.writeByte(0);
                }
                o.writeByte(0);
            }
            named(o, 12, "BlockStates");
            o.writeInt(1);
            long packed = 1L | (0L << 2) | (2L << 4) | (1L << 6); // 2 bits per entry
            o.writeLong(packed);
            o.writeByte(0); // end region
            o.writeByte(0); // end Regions
            o.writeByte(0); // end root
        }
        return bos.toByteArray();
    }

    @Test
    void readsBlocksSkipsAirAndNormalises() throws IOException {
        List<LitematicReader.Placement> p = LitematicReader.read(new ByteArrayInputStream(sample()), 100);
        assertEquals(3, p.size());
        for (LitematicReader.Placement pl : p) {
            if (pl.block().equals("minecraft:stone")) assertEquals("north", pl.props().get("facing"));
            else assertTrue(pl.props().isEmpty());
        }
        assertTrue(p.stream().anyMatch(q -> q.x() == 0 && q.y() == 0 && q.z() == 0 && q.block().equals("minecraft:stone")));
        assertTrue(p.stream().anyMatch(q -> q.x() == 0 && q.z() == 1 && q.block().equals("minecraft:glass")));
        assertTrue(p.stream().anyMatch(q -> q.x() == 1 && q.z() == 1 && q.block().equals("minecraft:stone")));
    }

    @Test
    void enforcesBlockLimit() {
        assertThrows(IOException.class, () -> LitematicReader.read(new ByteArrayInputStream(sample()), 2));
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IOException.class, () -> LitematicReader.read(new ByteArrayInputStream(new byte[] {1, 2, 3}), 10));
    }

    @Test
    void packedValuesSpanningLongs() {
        // 5 bits per entry: entry 12 starts at bit 60 and spans two longs.
        long[] arr = new long[2];
        long value = 0b10110;
        arr[0] |= value << 60;
        arr[1] |= value >>> 4;
        assertEquals(value, LitematicReader.getPacked(arr, 12, 5, 31));
    }
}
