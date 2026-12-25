package me.yuhan8954.flashback.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.GuiScreenEvent.DrawScreenEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.yuhan8954.flashback.replay.ReplayPlayer;
import me.yuhan8954.flashback.ui.ReplaySceneViewport;
import me.yuhan8954.flashback.ui.ReplayUiScreen;

@Mixin(EntityRenderer.class)
public abstract class MixinEntityRenderer {

    @Unique
    private static final int flashback1710$FRAME_ATTRIBUTES = GL11.GL_VIEWPORT_BIT | GL11.GL_SCISSOR_BIT
        | GL11.GL_ENABLE_BIT
        | GL11.GL_COLOR_BUFFER_BIT
        | GL11.GL_DEPTH_BUFFER_BIT
        | GL11.GL_CURRENT_BIT
        | GL11.GL_TRANSFORM_BIT
        | GL11.GL_TEXTURE_BIT;

    @Shadow
    private Minecraft mc;

    @Shadow
    private long renderEndNanoTime;

    @Shadow
    public abstract void renderWorld(float partialTicks, long deadline);

    @Shadow
    public abstract void setupOverlayRendering();

    @Unique
    private ReplaySceneViewport flashback1710$sceneViewport;

    @Inject(method = "updateCameraAndRender", at = @At("HEAD"), cancellable = true)
    private void flashback1710$suppressReplayReconstructionRender(float partialTicks, CallbackInfo ci) {
        if (ReplayPlayer.getReconstructing()) {
            ci.cancel();
        }
    }

    @Inject(
        method = "updateCameraAndRender",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isFramerateLimitBelowMax()Z"),
        cancellable = true)
    private void flashback1710$renderReplayEditor(float partialTicks, CallbackInfo ci) {
        if (!(mc.currentScreen instanceof ReplayUiScreen) || !ReplayPlayer.INSTANCE.getPlaying()) {
            return;
        }

        ReplayUiScreen screen = (ReplayUiScreen) mc.currentScreen;
        ScaledResolution resolution = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        long deadline = mc.isFramerateLimitBelowMax()
            ? renderEndNanoTime + 1_000_000_000L / mc.gameSettings.limitFramerate
            : 0L;

        GL11.glPushAttrib(flashback1710$FRAME_ATTRIBUTES);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            GL11.glPushAttrib(flashback1710$FRAME_ATTRIBUTES);
            try {
                flashback1710$drawEditorPanels(screen, resolution, partialTicks);
            } finally {
                GL11.glPopAttrib();
            }
            // Drawing the panels can resize or close the screen. Resolve the scene rectangle afterwards.
            ReplaySceneViewport viewport = screen
                .sceneViewport(mc.displayWidth, mc.displayHeight, resolution.getScaleFactor());
            boolean renderScene = !viewport.isEmpty() && mc.currentScreen == screen && mc.theWorld != null;
            if (renderScene) {
                flashback1710$sceneViewport = viewport;
                flashback1710$clipScene(viewport);
                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(true);
                renderWorld(partialTicks, deadline);
            }
            renderEndNanoTime = System.nanoTime();

            if (renderScene) {
                mc.mcProfiler.endStartSection("gui");
                flashback1710$clipScene(viewport);
                GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
                screen.drawSceneHud(partialTicks, viewport);
            }
        } finally {
            flashback1710$sceneViewport = null;
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            mc.mcProfiler.endSection();
        }
        ci.cancel();
    }

    @Unique
    private void flashback1710$clipScene(ReplaySceneViewport viewport) {
        // The viewport maps the projection. Scissoring also confines buffer clears to the scene.
        GL11.glViewport(0, viewport.getY(), viewport.getWidth(), viewport.getHeight());
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(0, viewport.getY(), viewport.getWidth(), viewport.getHeight());
    }

    @Unique
    private void flashback1710$drawEditorPanels(ReplayUiScreen screen, ScaledResolution resolution,
        float partialTicks) {
        GL11.glViewport(0, 0, mc.displayWidth, mc.displayHeight);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL11.glClearColor(0.0F, 0.0F, 0.0F, 1.0F);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        setupOverlayRendering();
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        int mouseX = Mouse.getX() * resolution.getScaledWidth() / mc.displayWidth;
        int mouseY = resolution.getScaledHeight() - Mouse.getY() * resolution.getScaledHeight() / mc.displayHeight - 1;
        if (!MinecraftForge.EVENT_BUS.post(new DrawScreenEvent.Pre(screen, mouseX, mouseY, partialTicks))) {
            screen.drawScreen(mouseX, mouseY, partialTicks);
        }
        MinecraftForge.EVENT_BUS.post(new DrawScreenEvent.Post(screen, mouseX, mouseY, partialTicks));
    }

    @Redirect(
        method = "renderWorld",
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false))
    private void flashback1710$applySceneViewport(int x, int y, int width, int height) {
        ReplaySceneViewport viewport = flashback1710$sceneViewport;
        if (viewport == null) {
            GL11.glViewport(x, y, width, height);
        } else {
            GL11.glViewport(0, viewport.getY(), viewport.getWidth(), viewport.getHeight());
        }
    }

    @Redirect(
        method = "renderWorld",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ActiveRenderInfo;updateRenderInfo(Lnet/minecraft/entity/player/EntityPlayer;Z)V"))
    private void flashback1710$updateSceneCameraInfo(EntityPlayer player, boolean reverse) {
        ReplaySceneViewport viewport = flashback1710$sceneViewport;
        if (viewport == null) {
            ActiveRenderInfo.updateRenderInfo(player, reverse);
            return;
        }

        // Vanilla finds the center for unprojection using a viewport whose origin is (0, 0).
        GL11.glViewport(0, 0, viewport.getWidth(), viewport.getHeight());
        try {
            ActiveRenderInfo.updateRenderInfo(player, reverse);
        } finally {
            GL11.glViewport(0, viewport.getY(), viewport.getWidth(), viewport.getHeight());
        }
    }

    @ModifyArg(
        method = { "setupCameraTransform", "renderHand" },
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V", remap = false),
        index = 1)
    private float flashback1710$applySceneAspectRatio(float aspectRatio) {
        ReplaySceneViewport viewport = flashback1710$sceneViewport;
        return viewport == null ? aspectRatio : viewport.getAspectRatio();
    }

    @Redirect(
        method = "setupOverlayRendering",
        at = @At(
            value = "NEW",
            target = "(Lnet/minecraft/client/Minecraft;II)Lnet/minecraft/client/gui/ScaledResolution;"))
    private ScaledResolution flashback1710$useSceneHudProjection(Minecraft minecraft, int width, int height) {
        return ReplayUiScreen.hudResolution(minecraft, width, height);
    }

    @Inject(method = "getFOVModifier", at = @At("RETURN"), cancellable = true)
    private void flashback1710$applyEditorFov(float partialTicks, boolean useSetting,
        CallbackInfoReturnable<Float> cir) {
        if (!useSetting) {
            return;
        }

        Float fov = ReplayPlayer.editorFov();
        if (fov != null) {
            cir.setReturnValue(fov);
        }
    }
}
