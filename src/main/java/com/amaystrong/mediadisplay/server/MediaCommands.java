package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaException;
import com.amaystrong.mediadisplay.registry.ModItems;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Komendy /mediadisplay – do testów przed GUI i do administracji:
 * import &lt;url&gt; (OP), list, give &lt;nazwa|id&gt;.
 */
public final class MediaCommands {
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "MediaDisplay-UrlImport");
        t.setDaemon(true);
        return t;
    });

    private MediaCommands() {}

    /** Import nowych materiałów do biblioteki: tylko OP (poziom uprawnień 2+). */
    public static boolean canImport(ServerPlayer player) {
        return player.hasPermissions(2);
    }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("mediadisplay")
                .then(Commands.literal("import").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("url", StringArgumentType.greedyString())
                                .executes(ctx -> importUrl(ctx.getSource(), StringArgumentType.getString(ctx, "url")))))
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("give")
                        .then(Commands.argument("query", StringArgumentType.greedyString())
                                .executes(ctx -> give(ctx.getSource(), StringArgumentType.getString(ctx, "query"))))));
    }

    private static int importUrl(CommandSourceStack source, String url) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        startUrlImport(player, url);
        return 1;
    }

    /** Import z bezpośredniego adresu: pobieranie i walidacja na serwerze. */
    public static void startUrlImport(ServerPlayer player, String url) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        if (!canImport(player)) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.no_permission").withStyle(ChatFormatting.RED));
            return;
        }
        int wait = lib.cooldownRemaining(player);
        if (wait > 0) {
            player.sendSystemMessage(Component.translatable("error.mediadisplay.cooldown", wait).withStyle(ChatFormatting.RED));
            return;
        }
        lib.markImport(player);
        player.sendSystemMessage(Component.translatable("message.mediadisplay.importing").withStyle(ChatFormatting.GRAY));
        String name = nameFromUrl(url);
        long max = MediaDisplayConfig.maxFileSizeBytes();
        CompletableFuture.supplyAsync(() -> {
            try {
                return UrlFetcher.fetch(url, max);
            } catch (MediaException e) {
                throw new CompletionException(e);
            }
        }, DOWNLOADS).thenCompose(bytes -> lib.importBytes(bytes, name, player.getUUID(), player.getGameProfile().getName()))
                .whenCompleteAsync((entry, err) -> report(player, entry, err), player.server);
    }

    /** Import danych przesłanych przez gracza (plik lokalny / schowek). */
    static void runImport(ServerPlayer player, byte[] data, String name) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        lib.markImport(player);
        lib.importBytes(data, name, player.getUUID(), player.getGameProfile().getName())
                .whenCompleteAsync((entry, err) -> report(player, entry, err), player.server);
    }

    private static void report(ServerPlayer player, MediaEntry entry, Throwable err) {
        if (err != null) {
            Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            if (cause instanceof MediaException me) {
                player.sendSystemMessage(Component.translatable("error.mediadisplay.import_failed",
                        Component.translatable(me.translationKey(), me.args())).withStyle(ChatFormatting.RED));
            } else {
                player.sendSystemMessage(Component.translatable("error.mediadisplay.import_failed",
                        cause.getClass().getSimpleName()).withStyle(ChatFormatting.RED));
            }
            return;
        }
        player.sendSystemMessage(Component.translatable("message.mediadisplay.imported", entry.name(),
                entry.format().displayName, entry.resolution()).withStyle(ChatFormatting.GREEN));
    }

    private static int list(CommandSourceStack source) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return 0;
        List<MediaEntry> all = lib.entries();
        source.sendSuccess(() -> Component.translatable("message.mediadisplay.list_header", all.size()), false);
        for (MediaEntry e : all.subList(0, Math.min(20, all.size()))) {
            String line = String.format(Locale.ROOT, "%s — %s %s — %s", e.name(), e.format().displayName, e.resolution(),
                    e.id().substring(0, 8));
            source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }
        return all.size();
    }

    private static int give(CommandSourceStack source, String query) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return 0;
        MediaEntry e = lib.find(query).orElse(null);
        if (e == null) {
            source.sendFailure(Component.translatable("error.mediadisplay.not_found", query));
            return 0;
        }
        ItemStack stack = MediaItem.withConfig(new ItemStack(ModItems.MEDIA_ITEM.get()), defaultConfigFor(e));
        if (!player.getInventory().add(stack)) {
            player.displayClientMessage(Component.translatable("message.mediadisplay.inventory_full"), true);
            return 0;
        }
        player.inventoryMenu.broadcastChanges();
        return 1;
    }

    /** Domyślna konfiguracja dla materiału: proporcje obrazu, dłuższy bok 2 bloki. */
    public static MediaConfig defaultConfigFor(MediaEntry e) {
        MediaConfig c = new MediaConfig();
        c.mediaId = e.id();
        float aspect = (float) e.width() / Math.max(1, e.height());
        if (aspect >= 1f) {
            c.scaleX = 2f;
            c.scaleY = 2f / aspect;
        } else {
            c.scaleY = 2f;
            c.scaleX = 2f * aspect;
        }
        return c.sanitize();
    }

    private static String nameFromUrl(String url) {
        String s = url.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int slash = s.lastIndexOf('/');
        if (slash >= 0 && slash < s.length() - 1) s = s.substring(slash + 1);
        try {
            s = java.net.URLDecoder.decode(s, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
        }
        return MediaLibrary.cleanName(s);
    }
}
