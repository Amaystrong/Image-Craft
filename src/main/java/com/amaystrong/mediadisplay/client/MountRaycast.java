package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.block.MediaMountBlock;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/** Wskazywanie bloków mocujących i miejsca stawiania w zasięgu edycji (64 bloki). */
public final class MountRaycast {
    /** Odległość stawiania, gdy gracz celuje w powietrze. */
    private static final double AIR_PLACE_DISTANCE = 4.0;
    /** Od tego nachylenia wzroku (w dół na podłogę / w górę na sufit) obraz kładzie się płasko. */
    public static final float FLAT_LOOK_ANGLE = 40f;

    private MountRaycast() {}

    public record PlacementTarget(BlockPos pos, float baseYaw, int attach, float basePitch) {}

    private static BlockHitResult clipBlocks(LocalPlayer player, ClientLevel level, float partialTick) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 end = eye.add(player.getViewVector(partialTick).scale(MediaDisplay.EDIT_RANGE));
        return level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    /** Najbliższy blok mocujący na linii wzroku, niezasłonięty zwykłym blokiem. */
    public static Optional<MediaMountBlockEntity> pick(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) return Optional.empty();

        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 end = eye.add(player.getViewVector(partialTick).scale(MediaDisplay.EDIT_RANGE));
        BlockHitResult wall = clipBlocks(player, level, partialTick);
        double limit = wall.getType() == HitResult.Type.MISS ? MediaDisplay.EDIT_RANGE : wall.getLocation().distanceTo(eye);

        MediaMountBlockEntity best = null;
        double bestDist = limit + 1.0E-3;
        for (MediaMountBlockEntity be : MountTracker.snapshot()) {
            if (be.getLevel() != level) continue;
            AABB box = new AABB(be.getBlockPos());
            double d;
            if (box.contains(eye)) {
                d = 0.0;
            } else {
                Optional<Vec3> hit = box.clip(eye, end);
                if (hit.isEmpty()) continue;
                d = hit.get().distanceTo(eye);
            }
            if (d < bestDist) {
                bestDist = d;
                best = be;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Czy gracz celuje w powietrze (brak bloku w zasięgu edycji). */
    public static boolean aimingAtAir(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        return clipBlocks(mc.player, mc.level, partialTick).getType() == HitResult.Type.MISS;
    }

    /** Wolne miejsce do postawienia i orientacja bazowa (przód do stawiającego). */
    public static Optional<PlacementTarget> placement(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) return Optional.empty();

        BlockHitResult hit = clipBlocks(player, level, partialTick);
        BlockPos pos;
        float yaw;
        int attach = MediaConfig.ATTACH_AIR;
        float basePitch = 0f;
        if (hit.getType() == HitResult.Type.BLOCK) {
            Direction face = hit.getDirection();
            pos = hit.getBlockPos().relative(face);
            if (face.getAxis().isHorizontal()) {
                yaw = yawFacing(face);
                attach = MediaConfig.ATTACH_WALL;
            } else {
                yaw = yawTowardsPlayer(player);
                boolean floor = face == Direction.UP;
                attach = floor ? MediaConfig.ATTACH_FLOOR : MediaConfig.ATTACH_CEILING;
                // Płasko tylko przy wyraźnym patrzeniu w dół / w górę; pod małym kątem obraz stoi (wisi) jak dawniej.
                float look = player.getViewXRot(partialTick); // dodatnie = w dół
                if (floor && look >= FLAT_LOOK_ANGLE) basePitch = -90f;
                else if (!floor && look <= -FLAT_LOOK_ANGLE) basePitch = 90f;
            }
        } else {
            Vec3 eye = player.getEyePosition(partialTick);
            pos = BlockPos.containing(eye.add(player.getViewVector(partialTick).scale(AIR_PLACE_DISTANCE)));
            yaw = yawTowardsPlayer(player);
        }
        if (!MediaMountBlock.canPlaceAt(level.getBlockState(pos))) return Optional.empty();
        return Optional.of(new PlacementTarget(pos, yaw, attach, basePitch));
    }

    /** Orientacja, w której przód obrazu (+Z lokalnie) wskazuje kierunek {@code dir}. */
    static float yawFacing(Direction dir) {
        return (float) Math.toDegrees(Math.atan2(dir.getStepX(), dir.getStepZ()));
    }

    /** Przód obrazu skierowany do gracza, przyciągnięty do 90°. */
    static float yawTowardsPlayer(LocalPlayer player) {
        float snapped = Math.round(player.getYRot() / 90f) * 90f;
        return Mth.wrapDegrees(180f - snapped);
    }
}
