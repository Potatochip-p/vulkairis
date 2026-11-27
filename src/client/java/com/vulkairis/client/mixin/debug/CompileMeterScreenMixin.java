package com.vulkairis.client.mixin.debug;

import com.vulkairis.diagnostics.CompileMeter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the compile meter visible on menus, including Iris's pack screen after Apply. */
@Mixin(Screen.class)
public abstract class CompileMeterScreenMixin {

    @Inject(method = "render", at = @At("RETURN"))
    private void vulkairis$renderCompileMeterOnScreen(GuiGraphics graphics, int mouseX, int mouseY,
                                                      float partialTick, CallbackInfo ci) {
        if (Minecraft.getInstance().screen != null) {
            CompileMeter.render(graphics);
        }
    }
}
