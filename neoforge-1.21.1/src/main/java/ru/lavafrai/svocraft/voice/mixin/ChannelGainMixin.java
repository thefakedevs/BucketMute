package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.config.CategoryVolumeConfig;
import de.maxhenkel.voicechat.config.PlayerVolumeConfig;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.Ducking;
import ru.lavafrai.svocraft.voice.RadioEffect;

import java.util.UUID;

@Mixin(value = AudioChannel.class, remap = false)
abstract class ChannelGainMixin {
    @Unique private final RadioEffect svovoice$receiver = new RadioEffect();

    // In SVC 2.6.28 the first non-positional play call is the GroupSoundPacket path.
    // Only change the speaker argument, after plugins have processed the decoded frame.
    @ModifyArg(method = "writeToSpeaker", index = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lde/maxhenkel/voicechat/voice/client/speaker/Speaker;play([SFLjava/lang/String;)V"))
    private short[] svovoice$radioPlayback(short[] samples, float gain, String category) {
        return svovoice$receiver.playback(samples, gain, category, System.nanoTime());
    }

    // SVC resets Opus on a stop packet and on gaps too large for packet loss concealment.
    @Inject(method = "run", require = 2, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/api/opus/OpusDecoder;resetState()V"))
    private void svovoice$resetRadio(CallbackInfo ci) {
        svovoice$receiver.reset();
    }

    // When SVC has no cached username it already applies the category. Never multiply that path twice.
    @Redirect(method = "writeToSpeaker", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/config/PlayerVolumeConfig;getVolume(Ljava/lang/Object;)D"))
    private double svovoice$gain(PlayerVolumeConfig config, Object player, SoundPacket<?> packet, short[] samples) {
        double volume = Channel.gain(config.getVolume((UUID) player), packet.getCategory(),
                VoicechatClient.CATEGORY_VOLUME_CONFIG::getVolume);
        return Ducking.CLIENT.mix(volume, packet.getCategory(), samples, System.nanoTime());
    }

    @Redirect(method = "writeToSpeaker", require = 2, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/config/CategoryVolumeConfig;getVolume(Ljava/lang/Object;)D"))
    private double svovoice$uncached(CategoryVolumeConfig config, Object category, SoundPacket<?> packet, short[] samples) {
        return Ducking.CLIENT.mix(config.getVolume((String) category), packet.getCategory(), samples, System.nanoTime());
    }
}
