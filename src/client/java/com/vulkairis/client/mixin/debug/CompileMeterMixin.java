package com.vulkairis.client.mixin.debug;

import com.vulkairis.diagnostics.CompileMeter;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the shader compile meter on the in-world HUD. */
@Mixin(Gui.class)
public abstract class CompileMeterMixin {

    @Inject(method = "render", at = @At("RETURN"))
    private void vulkairis$renderCompileMeter(GuiGraphics graphics, DeltaTracker deltaTracker,
                                              CallbackInfo ci) {
        // Menus draw through the Screen hook instead; avoid stacking two meters.
        if (net.minecraft.client.Minecraft.getInstance().screen == null) {
            CompileMeter.render(graphics);
        }
    }
}
