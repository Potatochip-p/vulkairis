package com.vulkairis.client.gui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * ModMenu integration: exposes the YACL-backed Vulkairis settings from the Mods list.
 */
public class VulkairisModMenu implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return VulkairisModMenu::createScreen;
    }

    private static net.minecraft.client.gui.screens.Screen createScreen(
            net.minecraft.client.gui.screens.Screen parent) {
        return YaclConfigScreen.create(parent);
    }
}
