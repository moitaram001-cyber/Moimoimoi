package vn.shinnono.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import vn.shinnono.Shinnono;
import vn.shinnono.systems.BlueprintSession;

public class SchematicAuraModule extends Module {
    private static final int CONFIRM_TICKS = 8;
    private static final int PLACE_DELAY = 1;

    private final BlueprintSession session = new BlueprintSession();
    private BlueprintSession.Entry awaitingEntry;
    private BlockPos awaitingTarget;
    private int ticks;
    private int pendingTicks;
    private boolean awaitingConfirmation;

    private static final Color CYAN_SIDE = new Color(0, 210, 255, 35);
    private static final Color CYAN_LINE = new Color(0, 225, 255, 210);
    private static final Color AMBER_LINE = new Color(255, 220, 55, 230);
    private static final Color GREEN_LINE = new Color(80, 220, 130, 90);
    private static final Color RED_LINE = new Color(255, 65, 75, 210);

    public SchematicAuraModule() {
        super(Shinnono.CATEGORY, "schematic-aura", "Places missing in-range blueprint blocks while the player walks normally.");
    }

    @Override
    public void onActivate() {
        ticks = pendingTicks = 0;
        awaitingConfirmation = false;
        awaitingEntry = null;
        awaitingTarget = null;
        session.clear();
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            error("Join a world before starting Schematic Aura.");
            toggle();
            return;
        }
        try {
            session.loadNewestOrJson(mc);
            info("Schematic Aura loaded %d blocks.", session.blocks().size());
        } catch (Exception e) {
            Shinnono.LOG.error("Could not load schematic for Aura", e);
            error("Could not load schematic: " + e.getMessage());
            toggle();
        }
    }

    @Override
    public void onDeactivate() {
        session.clear();
        awaitingConfirmation = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        try {
            tick();
        } catch (RuntimeException e) {
            Shinnono.LOG.error("Schematic Aura failed, disabling module", e);
            error("Schematic Aura hit an error and was disabled (see log).");
            toggle();
        }
    }

    private void tick() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.screen != null || !mc.player.isAlive() || mc.player.isSpectator()) return;

        if (session.blocks().isEmpty()) {
            error("Blueprint contains no blocks. Aura stopped.");
            toggle();
            return;
        }

        if (awaitingConfirmation) {
            BlockState state = mc.level.getBlockState(awaitingTarget);
            if (state.is(awaitingEntry.block())) {
                awaitingConfirmation = false;
                awaitingEntry = null;
                awaitingTarget = null;
                pendingTicks = 0;
                ticks = 0;
                return;
            }
            if (++pendingTicks >= CONFIRM_TICKS) {
                awaitingConfirmation = false;
                pendingTicks = 0;
                ticks = 0;
            }
            return;
        }

        boolean allDone = true;
        for (BlueprintSession.Entry entry : session.blocks()) {
            BlockPos target = session.blueprintPos(entry);
            if (!mc.level.getBlockState(target).is(entry.block())) {
                allDone = false;
                break;
            }
        }
        if (allDone) {
            info("Schematic Aura complete.");
            toggle();
            return;
        }

        if (++ticks <= PLACE_DELAY) return;
        ticks = 0;

        double reach = mc.player.blockInteractionRange();
        for (BlueprintSession.Entry entry : session.blocks()) {
            BlockPos target = session.blueprintPos(entry);
            if (mc.level.getBlockState(target).is(entry.block())) continue;
            if (mc.level.isOutsideBuildHeight(target)) continue;
            if (!mc.level.getBlockState(target).canBeReplaced()) continue;
            if (mc.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(target)) > reach * reach) continue;

            ItemStack stack = mc.player.getInventory().getItem(0);
            var found = meteordevelopment.meteorclient.utils.player.InvUtils.findInHotbar(s ->
                !s.isEmpty() && s.getItem() instanceof BlockItem bi && bi.getBlock() == entry.block());
            if (!found.found()) {
                if (vn.shinnono.inventory.InventoryRefill.refill(s ->
                    !s.isEmpty() && s.getItem() instanceof BlockItem bi && bi.getBlock() == entry.block())) {
                    found = meteordevelopment.meteorclient.utils.player.InvUtils.findInHotbar(s ->
                        !s.isEmpty() && s.getItem() instanceof BlockItem bi && bi.getBlock() == entry.block());
                }
            }
            if (!found.found()) {
                error("Missing " + entry.name() + " in hotbar, offhand or backpack. Aura stopped.");
                toggle();
                return;
            }

            stack = mc.player.getInventory().getItem(found.slot());
            BlueprintSession.Plan plan = session.findPlan(mc, target, entry, stack, reach);
            if (plan == null) continue;

            boolean switched = mc.player.getMainHandItem().getItem() != entry.block().asItem();
            if (switched && !InvUtils.swap(found.slot(), true)) continue;

            Runnable action = () -> {
                try {
                    InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, plan.hit());
                    if (result.consumesAction()) {
                        mc.player.swing(InteractionHand.MAIN_HAND);
                        awaitingEntry = entry;
                        awaitingTarget = target;
                        awaitingConfirmation = true;
                        pendingTicks = 0;
                    }
                } finally {
                    if (switched) InvUtils.swapBack();
                }
            };
            if (plan.rotate()) Rotations.rotate(plan.yaw(), plan.pitch(), action);
            else action.run();
            return;
        }
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null || session.blocks().isEmpty()) return;
        int rendered = 0;
        for (BlueprintSession.Entry entry : session.blocks()) {
            if (rendered++ >= 512) break;
            BlockPos pos = session.blueprintPos(entry);
            boolean done = mc.level.getBlockState(pos).is(entry.block());
            boolean blocked = mc.level.isOutsideBuildHeight(pos) || !mc.level.getBlockState(pos).canBeReplaced();
            Color side = done ? new Color(80, 220, 130, 25) : CYAN_SIDE;
            Color line = done ? GREEN_LINE : (blocked ? RED_LINE : CYAN_LINE);
            event.renderer.box(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1,
                pos.getY() + 1, pos.getZ() + 1, side, line, ShapeMode.Both, 0);
        }
    }
}
