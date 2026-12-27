package ru.lavafrai.svocraft.voiceprobe.mixin;

import de.maxhenkel.voicechat.voice.common.PlayerState;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import de.maxhenkel.voicechat.voice.server.Server;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voiceprobe.Probe;

import java.util.Collection;
import java.util.UUID;

@Mixin(value = Server.class, remap = false)
abstract class CaptureMixin {
    @Inject(method = "broadcast", at = @At("HEAD"), cancellable = true)
    private void check(Collection<ServerPlayer> local, SoundPacket<?> packet, ServerPlayer player, PlayerState state,
                       UUID group, String source, CallbackInfo ci) {
        if (Probe.capture(local, packet, player)) ci.cancel();
    }
}
