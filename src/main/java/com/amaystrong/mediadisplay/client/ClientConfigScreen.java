package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.gui.ClientSettingsScreen;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModLoadingContext;

/** Przycisk „Konfiguracja” przy MediaDisplay na liście modów otwiera ustawienia klienta. */
public final class ClientConfigScreen {
    private ClientConfigScreen() {}

    public static void register() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new ClientSettingsScreen(parent)));
    }
}
