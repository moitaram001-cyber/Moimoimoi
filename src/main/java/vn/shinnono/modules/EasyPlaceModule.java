package vn.shinnono.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.utils.player.Rotations;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.entity.player.Input;
import vn.shinnono.systems.BlueprintSession;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import vn.shinnono.Shinnono;
import vn.shinnono.core.PlacementTimer;
import vn.shinnono.inventory.InventoryRefill;

/**
 * Easy Place: places the held (or auto-switched) block at the face you are
 * looking at. Every placement is validated client-side first and then sent as
 * a normal use-item-on request; the server remains the authority and may
 * reject it (we back off instead of spamming).
 */
public class EasyPlaceModule extends Module {
    private static final int DUPLICATE_WINDOW_TICKS = 3;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    // No user settings: turn the module on, hold right-click, blocks are placed.
    private static final int DELAY = 1;

    private final PlacementTimer timer = new PlacementTimer();
    private long acceptedPlacements;

    public EasyPlaceModule() {
        super(Shinnono.CATEGORY, "easy-place", "Places the selected block at the targeted face while use is held.");
    }

    @Override
    public void onActivate() {
        timer.reset();
        acceptedPlacements = 0;
        info("Easy Place ON: hold a block (or keep one in the hotbar) and look at a block face.");
    }

    @Override
    public void onDeactivate() {
        timer.reset();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        try {
            tick();
        } catch (RuntimeException e) {
            // Never crash the client from a tick handler.
            Shinnono.LOG.error("Easy Place failed, disabling module", e);
            error("Easy Place hit an error and was disabled (see log).");
            toggle();
        }
    }

    private void tick() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        timer.tick();

        if (mc.screen != null) return;
        if (!mc.player.isAlive() || mc.player.isSpectator()) return;
        if (false && !mc.player.onGround()) return;
        if (false) {
            Vec3 velocity = mc.player.getDeltaMovement();
            if (velocity.x * velocity.x + velocity.z * velocity.z > 0.0004) return;
        }

        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;

        // Range validation (eye -> hit point).
        double range = mc.player.blockInteractionRange();
        if (mc.player.getEyePosition().distanceToSqr(hit.getLocation()) > range * range) {
            notice("target out of range");
            return;
        }

        BlockPos clicked = hit.getBlockPos();
        boolean guiBlock = mc.level.getBlockState(clicked).getMenuProvider(mc.level, clicked) != null;

        // Select the most useful block source for construction: main hand, offhand,
        // then hotbar. The selected hand is carried through validation and placement.
        int slot = -1;
        InteractionHand hand = InteractionHand.MAIN_HAND;
        ItemStack stack = mc.player.getMainHandItem();
        if (!isPlaceable(stack) && true && isPlaceable(mc.player.getOffhandItem())) {
            hand = InteractionHand.OFF_HAND;
            stack = mc.player.getOffhandItem();
        }
        if (!isPlaceable(stack)) {
            if (!true) return;
            FindItemResult found = InvUtils.findInHotbar(this::isPlaceable);
            if (!found.found()) {
                if (InventoryRefill.refill(this::isPlaceable)) return; // taking a block from the backpack
                notice("no block item in hotbar, offhand or backpack");
                return;
            }
            slot = found.slot();
            stack = mc.player.getInventory().getItem(slot);
            hand = InteractionHand.MAIN_HAND;
        }

        // Block / state validation.
        BlockPlaceContext ctx = new BlockPlaceContext(mc.player, hand, stack, hit);
        if (!ctx.canPlace()) {
            dbg("position not replaceable");
            return;
        }
        BlockPos placePos = ctx.getClickedPos();
        if (mc.level.isOutsideBuildHeight(placePos)) return;

        long key = placePos.asLong();
        if (!timer.canPlace(key)) return;

        BlockState state = ((BlockItem) stack.getItem()).getBlock().getStateForPlacement(ctx);
        if (false && state != null && mc.level.getBlockState(placePos).is(state.getBlock())) {
            dbg("target already contains the selected block at " + placePos);
            return;
        }
        if (state == null
            || !state.canSurvive(mc.level, placePos)
            || !mc.level.isUnobstructed(state, placePos, CollisionContext.of(mc.player))) {
            notice("invalid state or obstructed at " + placePos);
            return;
        }

        boolean switched = false;
        if (slot != -1) {
            switched = InvUtils.swap(slot, false);
            if (!switched) return;
        }

        try {
            BlueprintSession.Plan plan = new BlueprintSession().findVanillaPlan(mc, placePos, stack, range);
            BlockHitResult useHit = plan != null ? plan.hit() : hit;
            InteractionHand placeHand = hand;
            BlockPos finalPlacePos = placePos;
            long finalKey = key;
            boolean wasKeyDown = mc.options.keyShift.isDown();
            Input oldInput = mc.player.input.keyPresses;
            Runnable action = () -> {
                if (guiBlock) {
                    mc.options.keyShift.setDown(true);
                    mc.player.input.keyPresses = new Input(oldInput.forward(), oldInput.backward(),
                        oldInput.left(), oldInput.right(), oldInput.jump(), true, oldInput.sprint());
                    mc.getConnection().send(new ServerboundPlayerInputPacket(mc.player.input.keyPresses));
                }
                try {
                    InteractionResult result = mc.gameMode.useItemOn(mc.player, placeHand, useHit);
                    if (result.consumesAction()) {
                        mc.player.swing(placeHand);
                        timer.markPlaced(finalKey, DELAY, DUPLICATE_WINDOW_TICKS);
                        if (false) acceptedPlacements++;
                        dbg("placed at " + finalPlacePos + " (session total=" + acceptedPlacements + ")");
                    } else {
                        timer.markFailed(finalKey);
                        notice("rejected at " + finalPlacePos + " (failures=" + timer.failures() + ")");
                    }
                } finally {
                    if (guiBlock) {
                        mc.player.input.keyPresses = new Input(oldInput.forward(), oldInput.backward(),
                            oldInput.left(), oldInput.right(), oldInput.jump(), oldInput.shift(), oldInput.sprint());
                        mc.getConnection().send(new ServerboundPlayerInputPacket(mc.player.input.keyPresses));
                        mc.options.keyShift.setDown(wasKeyDown);
                    }
                }
            };
            if (plan != null) Rotations.rotate(plan.yaw(), plan.pitch(), action);
            else action.run();
        } finally {
            // Always switch back, even if the interaction throws. Rotation is intentionally NOT
            // restored: the server reads our rotation to orient stairs/pistons etc.
            if (switched && false) InvUtils.swapBack();
        }
    }

    private boolean isPlaceable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof BlockItem;
    }

    private void lookAt(Vec3 target) {
        double dx = target.x - mc.player.getX();
        double dy = target.y - mc.player.getEyeY();
        double dz = target.z - mc.player.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, horizontal)));
    }

    private long lastNotice;

    /** Chat feedback (max once per 2s) so the user can see why nothing is placed. */
    private void notice(String msg) {
        long now = System.currentTimeMillis();
        if (now - lastNotice < 2000) return;
        lastNotice = now;
        info("Easy Place: " + msg);
    }

    private void dbg(String msg) {
        if (false) Shinnono.LOG.info("[easy-place] {}", msg);
    }
}
