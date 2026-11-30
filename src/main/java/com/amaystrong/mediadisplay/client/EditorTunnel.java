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
    private static final int MAX_BLOCKS = 16384;
    /** Bloki tak blisko oka kamery, że przecina je bliska płaszczyzna. */
    private static final double EYE_RADIUS = 0.6;
    /** Ile pozycji najwyżej sprawdzać (ochrona przed bardzo dalekim oddaleniem). */
    private static final int MAX_VOLUME = 400_000;
    /** Jak głęboko (w blokach) blok musi zachodzić na ostrosłup widoku, żeby zniknąć. */
    private static final double TOUCH = 0.02;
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
    public static void update(ClientLevel level, Vec3 eye, Vector3f[] corners, float depth, BlockPos mountPos, AABB playerBox) {
        if (hiddenIn != null && hiddenIn != level) forget();
        boolean moved = lastEye == null || lastEye.distanceToSqr(eye) > 0.01;
        if (!moved && ++framesSinceUpdate < 10) return;
        framesSinceUpdate = 0;
        lastEye = eye;

        Set<BlockPos> wanted = new HashSet<>();
        pyramid(level, eye, corners, depth, wanted);
        // Bloki przy oku kamery (kamera w ścianie, bliska płaszczyzna).
        BlockPos eyeBlock = BlockPos.containing(eye);
        for (BlockPos p : BlockPos.betweenClosed(eyeBlock.offset(-1, -1, -1), eyeBlock.offset(1, 1, 1))) {
            if (new AABB(p).distanceToSqr(eye) <= EYE_RADIUS * EYE_RADIUS) wanted.add(p.immutable());
        }
        wanted.remove(mountPos);
        // Zostaje tylko to, na czym postać stoi (klient nie przewidzi upadku); bloki obok postaci też mogą zniknąć.
        AABB keep = playerBox.inflate(0.3, 0.0, 0.3).expandTowards(0, -1.0, 0);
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

    /**
     * Dokładny tunel: chowane są tylko bloki, których sześcian naprawdę zachodzi na ostrosłup od oka kamery do obrazu
     * (przy wytłoczeniu – do ściany bryły bliższej kamery). Test rozdzielających osi (SAT) jest dokładny: blok, który
     * tylko dotyka obrazu krawędzią albo ścianą (ziemia pod obrazem, ściana za nim), nie znika – w odróżnieniu od
     * prostego testu płaszczyzn z 0.9.18, który przy rogach ostrosłupa dawał fałszywe trafienia.
     */
    private static void pyramid(ClientLevel level, Vec3 eye, Vector3f[] corners, float depth, Set<BlockPos> out) {
        Vec3[] r = new Vec3[4];
        for (int i = 0; i < 4; i++) r[i] = new Vec3(corners[i].x, corners[i].y, corners[i].z);
        Vec3 ex = r[1].subtract(r[0]), ey = r[3].subtract(r[0]);
        if (ex.lengthSqr() < 1e-8 || ey.lengthSqr() < 1e-8) return;
        Vec3 front = ex.cross(ey).normalize(); // przód obrazu (narożniki przeciwnie do wskazówek zegara od przodu)
        if (depth > 0f && eye.subtract(r[0]).dot(front) > 0) { // kamera od przodu bryły – podstawa w przedniej ścianie
            Vec3 off = front.scale(depth);
            for (int i = 0; i < 4; i++) r[i] = r[i].add(off);
        }
        Vec3 n = front;
        double eyeH = eye.subtract(r[0]).dot(n);
        if (eyeH < 0) {
            n = n.scale(-1);
            eyeH = -eyeH;
        }
        if (eyeH < 0.05) return;

        // Osie: 3 osie sześcianu, 5 ścian ostrosłupa i iloczyny wektorowe krawędzi (sześcian × ostrosłup).
        Vec3[] edges = {r[0].subtract(eye), r[1].subtract(eye), r[2].subtract(eye), r[3].subtract(eye), ex, ey};
        Vec3[] boxAxes = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        java.util.List<Vec3> axes = new java.util.ArrayList<>(26);
        java.util.Collections.addAll(axes, boxAxes);
        axes.add(n);
        for (int i = 0; i < 4; i++) axes.add(edges[i].cross(edges[(i + 1) % 4]));
        for (Vec3 ba : boxAxes) for (Vec3 e : edges) axes.add(ba.cross(e));
        Vec3[] verts = {eye, r[0], r[1], r[2], r[3]};
        int na = 0;
        double[] ax = new double[axes.size()], ay = new double[axes.size()], az = new double[axes.size()];
        double[] pMin = new double[axes.size()], pMax = new double[axes.size()];
        for (Vec3 a : axes) {
            double len = a.length();
            if (len < 1e-6) continue;
            double x = a.x / len, y = a.y / len, z = a.z / len;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (Vec3 v : verts) {
                double d = x * v.x + y * v.y + z * v.z;
                lo = Math.min(lo, d);
                hi = Math.max(hi, d);
            }
            ax[na] = x; ay[na] = y; az[na] = z; pMin[na] = lo; pMax[na] = hi;
            na++;
        }

        double minX = eye.x, minY = eye.y, minZ = eye.z, maxX = eye.x, maxY = eye.y, maxZ = eye.z;
        for (Vec3 q : r) {
            minX = Math.min(minX, q.x); minY = Math.min(minY, q.y); minZ = Math.min(minZ, q.z);
            maxX = Math.max(maxX, q.x); maxY = Math.max(maxY, q.y); maxZ = Math.max(maxZ, q.z);
        }
        BlockPos lo = BlockPos.containing(minX, minY, minZ), hi = BlockPos.containing(maxX, maxY, maxZ);
        long volume = (long) (hi.getX() - lo.getX() + 1) * (hi.getY() - lo.getY() + 1) * (hi.getZ() - lo.getZ() + 1);
        if (volume > MAX_VOLUME) return;
        for (BlockPos p : BlockPos.betweenClosed(lo, hi)) {
            if (out.size() >= MAX_BLOCKS) return;
            double cx = p.getX() + 0.5, cy = p.getY() + 0.5, cz = p.getZ() + 0.5;
            boolean overlap = true;
            for (int i = 0; i < na && overlap; i++) {
                double c = ax[i] * cx + ay[i] * cy + az[i] * cz;
                double ext = 0.5 * (Math.abs(ax[i]) + Math.abs(ay[i]) + Math.abs(az[i]));
                // Musi zachodzić wyraźnie (TOUCH), samo stykanie się krawędzią lub ścianą nie wystarcza.
                overlap = c + ext > pMin[i] + TOUCH && c - ext < pMax[i] - TOUCH;
            }
            if (!overlap) continue;
            BlockState st = HIDDEN.get(p);
            if (st == null) st = level.getBlockState(p);
            if (!st.isAir()) out.add(p.immutable());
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
