package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.texture.AnimClock;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;

import java.util.List;

/**
 * Pokaz slajdów: który obraz widać w danej chwili. Liczone z czasu gry serwera (jak faza GIF-a), więc wszyscy gracze,
 * także dołączający później, widzą ten sam slajd bez dodatkowych pakietów.
 */
public final class SlideShow {
    /**
     * @param current  bieżący slajd
     * @param next     następny slajd (przy jednym obrazie ten sam)
     * @param progress postęp przejścia do następnego: 0 – widać tylko bieżący, blisko 1 – prawie sam następny
     */
    public record State(String current, String next, float progress) {}

    private SlideShow() {}

    public static State at(MediaConfig c) {
        return at(c, AnimClock.gameTicks());
    }

    static State at(MediaConfig c, double gameTicks) {
        if (!c.isSlideshow()) return new State(c.mediaId, c.mediaId, 0f);
        double shown = gameTicks / (c.slideSeconds * 20.0);
        double whole = Math.floor(shown);
        double phase = shown - whole;
        int count = c.slideCount();
        int index = (int) Math.floorMod((long) whole, (long) count);
        // Przejście zajmuje koniec czasu slajdu, najwyżej połowę – każdy slajd widać też w całości.
        double fade = Math.min(c.slideFade / c.slideSeconds, 0.5);
        float progress = fade > 0 && phase > 1.0 - fade ? (float) ((phase - (1.0 - fade)) / fade) : 0f;
        return new State(c.slideAt(index), c.slideAt((index + 1) % count), progress);
    }

    /** Trwa przenikanie dwóch obrazów (wytłoczone bryły zmieniają się bez przenikania). */
    public static boolean fading(MediaConfig c) {
        return c.isSlideshow() && c.scaleZ <= 0f && at(c).progress() > 0f;
    }

    /** Szerokość do wysokości materiału; 0, gdy nieznane. */
    public static double aspect(String id) {
        MediaEntry e = ClientCatalog.get(id);
        return e == null ? 0.0 : e.aspect();
    }

    /**
     * Prostokąt {x0, y0, x1, y1}, w którym rysować slajd: cały obszar obrazu albo – przy zachowaniu proporcji –
     * największy mieszczący się w nim, wyśrodkowany.
     */
    static float[] fit(MediaConfig c, String id, float x0, float y0, float x1, float y1) {
        double aspect = c.isSlideshow() && !c.slideStretch ? aspect(id) : 0.0;
        if (aspect <= 0.0) return new float[]{x0, y0, x1, y1};
        float[] size = MediaConfig.contain(x1 - x0, y1 - y0, aspect);
        float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;
        return new float[]{cx - size[0] * 0.5f, cy - size[1] * 0.5f, cx + size[0] * 0.5f, cy + size[1] * 0.5f};
    }

    /** Slajdy, które trzeba mieć od razu (bieżący i następny). */
    public static List<String> neededNow(MediaConfig c) {
        State s = at(c);
        return s.current().equals(s.next()) ? List.of(s.current()) : List.of(s.current(), s.next());
    }
}
