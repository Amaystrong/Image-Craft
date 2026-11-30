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
    /** Pół boku sprawdzanego sześcianu – odrobinę mniej niż 0,5, żeby bloki stykające się z bryłą tylko krawędzią (np. ziemia
     * na wysokości dolnej krawędzi obrazu) nie znikały. */
    private static final double HALF = 0.47;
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
    public static void update(ClientLevel level, Vec3 eye, Vector3f[] corners, float margin, BlockPos mountPos, AABB playerBox) {
        if (hiddenIn != null && hiddenIn != level) forget();
        boolean moved = lastEye == null || lastEye.distanceToSqr(eye) > 0.01;
        if (!moved && ++framesSinceUpdate < 10) return;
        framesSinceUpdate = 0;
        lastEye = eye;

        Set<BlockPos> wanted = new HashSet<>();
        pyramid(level, eye, corners, margin, wanted);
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
     * Dokładny tunel: chowane są tylko bloki, których sześcian przecina ostrosłup od oka kamery do obrazu
     * (powiększonego o {@code margin} – ramka, poświata, wytłoczenie), i to tylko przed płaszczyzną obrazu.
     * Bloki, które obrazu nie zasłaniają (np. ziemia pod nim przy widoku z góry), zostają; zasłaniające
     * – także te tuż przy ścianie – znikają w całości, bez luk między próbkami.
     */
    private static void pyramid(ClientLevel level, Vec3 eye, Vector3f[] corners, float margin, Set<BlockPos> out) {
        Vec3[] c = new Vec3[4];
        for (int i = 0; i < 4; i++) c[i] = new Vec3(corners[i].x, corners[i].y, corners[i].z);
        Vec3 ex = c[1].subtract(c[0]), ey = c[3].subtract(c[0]);
        double lx = ex.length(), ly = ey.length();
        if (lx < 1e-4 || ly < 1e-4) return;
        Vec3 ux = ex.scale(1 / lx), uy = ey.scale(1 / ly);
        // Prostokąt powiększony o zapas.
        Vec3 o = c[0].subtract(ux.scale(margin)).subtract(uy.scale(margin));
        Vec3 bx = ux.scale(lx + 2 * margin), by = uy.scale(ly + 2 * margin);
        Vec3[] r = {o, o.add(bx), o.add(bx).add(by), o.add(by)};
        Vec3 n = ex.cross(ey).normalize();
        double eyeH = eye.subtract(c[0]).dot(n);
        if (eyeH < 0) {
            n = n.scale(-1);
            eyeH = -eyeH;
        }
        if (eyeH < 0.05) return;
        Vec3 mid = r[0].add(r[2]).scale(0.5);
        // Płaszczyzny ostrosłupa: 4 boczne przez oko i krawędzie prostokąta, plus płaszczyzna obrazu (od przodu).
        Vec3[] pn = new Vec3[5];
        double[] pd = new double[5];
        for (int i = 0; i < 4; i++) {
            Vec3 nn = r[i].subtract(eye).cross(r[(i + 1) % 4].subtract(eye));
            if (nn.dot(mid.subtract(eye)) < 0) nn = nn.scale(-1);
            pn[i] = nn.normalize();
            pd[i] = pn[i].dot(eye);
        }
        pn[4] = n;
        pd[4] = n.dot(c[0]) + 0.02; // sześcian musi wystawać przed płaszczyznę obrazu (ściana pod obrazem zostaje)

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
            boolean inside = true;
            for (int i = 0; i < 5 && inside; i++) {
                Vec3 nn = pn[i];
                // Najdalszy w stronę normalnej wierzchołek sześcianu – jeśli i on jest na zewnątrz, cały jest na zewnątrz.
                double reach = HALF * (Math.abs(nn.x) + Math.abs(nn.y) + Math.abs(nn.z));
                inside = nn.x * cx + nn.y * cy + nn.z * cz + reach > pd[i];
            }
            if (!inside) continue;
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
