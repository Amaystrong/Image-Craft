package com.amaystrong.mediadisplay.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * „Tunel” widoku Świat w edytorze: bloki, które zasłaniają obraz przed kamerą podglądu (ściana za kamerą,
 * podłoga pod obrazem na suficie…), są na czas edycji chowane tylko u edytującego – w jego kopii świata
 * zamieniane na powietrze, a po zamknięciu podglądu przywracane. Reszta świata (ziemia, ściany obok) zostaje,
 * więc w podglądzie nie ma dziur z niebem. Serwer niczego nie widzi i niczego nie zapisuje.
 * <p>
 * Nie są chowane: blok mocujący, bloki z danymi (skrzynie, tabliczki, inne obrazy) i bloki przy postaci
 * (postać nie może spaść ani utknąć). Wątek renderowania.
 */
public final class EditorTunnel {
    /** Najwięcej chowanych bloków naraz. */
    private static final int MAX_BLOCKS = 4096;
    /** Punkty na obrazie, z których biegną promienie do kamery (siatka N×N + narożniki). */
    private static final int GRID = 5;
    private static final double STEP = 0.2;
    /** Bloki tak blisko oka kamery, że przecina je bliska płaszczyzna. */
    private static final double EYE_RADIUS = 0.45;
    private static final int UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Schowane bloki i ich stan sprzed schowania. */
    private static final Map<BlockPos, BlockState> HIDDEN = new HashMap<>();
    @Nullable
    private static ClientLevel hiddenIn;
    @Nullable
    private static Vec3 lastEye;
    private static int framesSinceUpdate;

    private EditorTunnel() {}

    /**
     * Aktualizacja tunelu dla kamery w {@code eye} i obrazu o narożnikach {@code corners} (świat, kolejność obwodu).
     * Liczone ponownie, gdy kamera się przesunie albo co kilka klatek.
     */
    public static void update(ClientLevel level, Vec3 eye, Vector3f[] corners, BlockPos mountPos, AABB playerBox) {
        if (hiddenIn != null && hiddenIn != level) forget();
        boolean moved = lastEye == null || lastEye.distanceToSqr(eye) > 0.01;
        if (!moved && ++framesSinceUpdate < 10) return;
        framesSinceUpdate = 0;
        lastEye = eye;

        Set<BlockPos> wanted = new HashSet<>();
        Vector3f a = corners[0], b = corners[1], d = corners[3];
        for (int i = 0; i <= GRID; i++) {
            for (int j = 0; j <= GRID; j++) {
                // Punkty od 5% do 95% obrazu – krawędź przy ścianie nie zaczyna promienia w samej ścianie.
                float u = 0.05f + 0.9f * i / GRID, v = 0.05f + 0.9f * j / GRID;
                Vec3 p = new Vec3(
                        a.x + (b.x - a.x) * u + (d.x - a.x) * v,
                        a.y + (b.y - a.y) * u + (d.y - a.y) * v,
                        a.z + (b.z - a.z) * u + (d.z - a.z) * v);
                trace(level, p, eye, wanted);
                if (wanted.size() >= MAX_BLOCKS) break;
            }
        }
        // Bloki przecinane przez bliską płaszczyznę kamery (kamera w ścianie).
        BlockPos eyeBlock = BlockPos.containing(eye);
        for (BlockPos p : BlockPos.betweenClosed(eyeBlock.offset(-1, -1, -1), eyeBlock.offset(1, 1, 1))) {
            if (new AABB(p).distanceToSqr(eye) <= EYE_RADIUS * EYE_RADIUS) wanted.add(p.immutable());
        }
        wanted.remove(mountPos);
        AABB keep = playerBox.inflate(1.0).expandTowards(0, -1.0, 0); // pod stopami i dookoła postaci nic nie znika
        wanted.removeIf(p -> keep.intersects(new AABB(p)));

        // Przywróć bloki, które już nie zasłaniają.
        Iterator<Map.Entry<BlockPos, BlockState>> it = HIDDEN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, BlockState> e = it.next();
            if (wanted.contains(e.getKey())) continue;
            restore(level, e.getKey(), e.getValue());
            it.remove();
        }
        // Schowaj nowe.
        for (BlockPos p : wanted) {
            if (HIDDEN.size() >= MAX_BLOCKS) break;
            if (HIDDEN.containsKey(p) || !level.isLoaded(p)) continue;
            BlockState state = level.getBlockState(p);
            if (state.isAir() || state.hasBlockEntity()) continue;
            HIDDEN.put(p, state);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), UPDATE_FLAGS);
        }
        hiddenIn = level;
    }

    /** Bloki zasłaniające odcinek od punktu na obrazie do kamery. */
    private static void trace(ClientLevel level, Vec3 from, Vec3 to, Set<BlockPos> out) {
        Vec3 dir = to.subtract(from);
        double len = dir.length();
        if (len < 1e-3) return;
        Vec3 stepVec = dir.scale(STEP / len);
        Vec3 p = from.add(dir.scale(0.05 / len)); // zaczynamy tuż przed obrazem
        BlockPos last = null;
        for (double t = 0.05; t <= len && out.size() < MAX_BLOCKS; t += STEP, p = p.add(stepVec)) {
            BlockPos bp = BlockPos.containing(p);
            if (bp.equals(last)) continue;
            last = bp;
            BlockState s = HIDDEN.getOrDefault(bp, level.getBlockState(bp));
            if (!s.isAir()) out.add(bp.immutable());
        }
    }

    private static void restore(ClientLevel level, BlockPos pos, BlockState state) {
        // Gdy w międzyczasie serwer zmienił blok, zostaje stan z serwera.
        if (level.getBlockState(pos).isAir()) level.setBlock(pos, state, UPDATE_FLAGS);
    }

    /** Koniec podglądu Świat (zamknięcie edytora, widok Schemat): wszystkie bloki wracają. */
    public static void restoreAll() {
        if (HIDDEN.isEmpty()) {
            lastEye = null;
            return;
        }
        ClientLevel level = hiddenIn;
        if (level != null) {
            for (Map.Entry<BlockPos, BlockState> e : HIDDEN.entrySet()) restore(level, e.getKey(), e.getValue());
        }
        HIDDEN.clear();
        lastEye = null;
    }

    /** Wyjście ze świata – kopia poziomu i tak znika, nic nie przywracamy. */
    public static void forget() {
        HIDDEN.clear();
        hiddenIn = null;
        lastEye = null;
    }
}
