package me.yuhan8954.flashback.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraftforge.client.GuiIngameForge;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import me.yuhan8954.flashback.ui.ReplayUiScreen;

@Mixin(GuiIngameForge.class)
public abstract class MixinGuiIngameForge {

    @Redirect(
        method = "renderGameOverlay",
        at = @At(
            value = "NEW",
            target = "(Lnet/minecraft/client/Minecraft;II)Lnet/minecraft/client/gui/ScaledResolution;"))
    private ScaledResolution flashback1710$useSceneHudResolution(Minecraft minecraft, int width, int height) {
        return ReplayUiScreen.hudResolution(minecraft, width, height);
    }
}
