package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.MonitorRouting;
import ru.lavafrai.svocraft.voice.client.MonitorClient;

@Mixin(value = ClientVoicechat.class, remap = false)
abstract class MonitorReceiveMixin {
    @Inject(method = "processSoundPacket", at = @At("HEAD"), cancellable = true)
    private void svovoice$monitor(SoundPacket<?> packet, CallbackInfo ci) {
        if (MonitorRouting.marked(packet.getCategory()) && !MonitorClient.accepts(packet)) ci.cancel();
    }
}
