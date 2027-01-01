package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.voice.client.MicThread;
import de.maxhenkel.voicechat.voice.client.MicrophoneProcessor;
import de.maxhenkel.voicechat.voice.common.MicPacket;
import de.maxhenkel.voicechat.voice.common.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.RadioFrame;
import ru.lavafrai.svocraft.voice.VoiceIcons;
import ru.lavafrai.svocraft.voice.client.RadioInput;
import ru.lavafrai.svocraft.voice.client.VoiceHud;

import java.util.Objects;

@Mixin(value = MicThread.class, remap = false)
abstract class MicThreadMixin {
    @Shadow private void flushIfNeeded() { throw new AssertionError(); }
    @Unique private RadioFrame svovoice$destination;

    // Sample exactly once per 20 ms frame, after SVC has checked disabled/locked microphone state.
    // Keep SVC's local PTT decay separate so releasing V never produces a proximity tail.
    @Redirect(method = "run", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/client/MicrophoneProcessor;shouldTransmitAudio()Z"))
    private boolean svovoice$activate(MicrophoneProcessor processor) {
        boolean blocked = VoiceIcons.ownMute() || VoiceIcons.ready() && processor.isMuted();
        var next = blocked ? null : RadioInput.requested();
        if (!Objects.equals(next, svovoice$destination)) {
            flushIfNeeded();
            svovoice$destination = next;
        }
        return !blocked && (next != null || processor.shouldTransmitAudio());
    }

    @ModifyArg(method = {"sendAudioPacket", "sendStopPacket"}, index = 0, require = 2,
            at = @At(value = "INVOKE", target = "Lde/maxhenkel/voicechat/voice/common/NetworkMessage;<init>" +
                    "(Lde/maxhenkel/voicechat/voice/common/Packet;)V"))
    private Packet<?> svovoice$tag(Packet<?> outgoing) {
        if (outgoing instanceof MicPacket packet) {
            var frame = svovoice$destination;
            if (frame != null) frame.attach(packet);
            VoiceHud.sent(packet.getData().length == 0 ? null : frame == null ? Channel.NEAR : frame.channel());
        }
        return outgoing;
    }
}
