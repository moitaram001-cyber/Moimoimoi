package vn.shinnono.inventory;

import static meteordevelopment.meteorclient.MeteorClient.mc;

import java.util.function.Predicate;

import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import net.minecraft.world.item.ItemStack;

/** Pulls a matching item from the main inventory (backpack) into the hotbar. */
public final class InventoryRefill {
    private static final long COOLDOWN_MS = 300;
    private static long lastMove;

    private InventoryRefill() { }

    /**
     * @return true if a move was issued (or is still in flight) and the caller should wait a tick;
     *         false if nothing matching exists in the backpack.
     */
    public static boolean refill(Predicate<ItemStack> filter) {
        if (mc.player == null) return false;
        long now = System.currentTimeMillis();
        if (now - lastMove < COOLDOWN_MS) return true;

        FindItemResult found = InvUtils.find(filter);
        // Main inventory slots are 9..35 (0..8 hotbar).
        if (!found.found() || found.slot() < 9 || found.slot() > 35) return false;

        // Prefer an empty hotbar slot so we never push a tool into the backpack.
        int target = mc.player.getInventory().getSelectedSlot();
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) {
                target = i;
                break;
            }
        }
        lastMove = now;
        InvUtils.move().from(found.slot()).toHotbar(target);
        return true;
    }
}
