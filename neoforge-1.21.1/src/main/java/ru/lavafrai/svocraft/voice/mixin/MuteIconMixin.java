package ru.lavafrai.svocraft.voice.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import de.maxhenkel.voicechat.intercompatibility.ClientCompatibilityManager;
import de.maxhenkel.voicechat.voice.client.RenderEvents;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.VoiceIcons;
import ru.lavafrai.svocraft.voice.client.VoiceHud;

/** Reuse the SVC renderers after their HUD, visibility and onboarding checks. */
@Mixin(value = RenderEvents.class, remap = false)
abstract class MuteIconMixin {
    @Unique private static final ResourceLocation svovoice$muteIcon =
            ResourceLocation.fromNamespaceAndPath("svovoice", "icons/bucket_mute");

    @Shadow
    private void renderPlayerIcon(Player player, Component label, ResourceLocation location,
                                  PoseStack pose, MultiBufferSource buffers, int light, float tick) {
        throw new AssertionError();
    }

    // SVC's NeoForge callback is attached to HOTBAR.Post. SuperbWarfare can cancel HOTBAR.Pre
    // for occupied vehicle seats. Give the same renderer its own NeoForge GUI layer instead.
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/intercompatibility/ClientCompatibilityManager;onRenderHUD(" +
                    "Lde/maxhenkel/voicechat/intercompatibility/ClientCompatibilityManager$RenderHUDEvent;)V"))
    private void svovoice$registerHud(ClientCompatibilityManager manager,
                                      ClientCompatibilityManager.RenderHUDEvent renderer) {
        VoiceHud.useRenderer(renderer);
    }

    @Inject(method = "onRenderHUD", cancellable = true, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/client/ClientPlayerStateManager;isDisabled()Z"))
    private void svovoice$renderVoice(GuiGraphics graphics, float tick, CallbackInfo ci) {
        if (VoiceIcons.ready() && VoiceHud.render(graphics)) ci.cancel();
    }

    @Inject(method = "renderIcon", at = @At("HEAD"), cancellable = true)
    private void svovoice$renderStatus(GuiGraphics graphics, ResourceLocation icon, CallbackInfo ci) {
        if (!VoiceIcons.ready()) return;
        VoiceHud.renderStatus(graphics, icon);
        ci.cancel();
    }

    @Inject(method = "onRenderName", cancellable = true, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/client/ClientManager;getPlayerStateManager()" +
                    "Lde/maxhenkel/voicechat/voice/client/ClientPlayerStateManager;"))
    private void svovoice$renderMute(Entity entity, Component label, PoseStack pose,
                                     MultiBufferSource buffers, int light, float tick, CallbackInfo ci) {
        if (entity instanceof Player player && VoiceIcons.muted(player.getUUID())) {
            renderPlayerIcon(player, label, svovoice$muteIcon, pose, buffers, light, tick);
            ci.cancel();
        }
    }
}
