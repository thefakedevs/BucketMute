package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.config.PlayerVolumeConfig;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.lavafrai.svocraft.voice.Channel;

import java.util.UUID;

@Mixin(value = AudioChannel.class, remap = false)
abstract class ChannelGainMixin {
    // When SVC has no cached username it already applies the category. Never multiply that path twice.
    @Redirect(method = "writeToSpeaker", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/config/PlayerVolumeConfig;getVolume(Ljava/lang/Object;)D"))
    private double svovoice$gain(PlayerVolumeConfig config, Object player, SoundPacket<?> packet, short[] samples) {
        return Channel.gain(config.getVolume((UUID) player), packet.getCategory(),
                VoicechatClient.CATEGORY_VOLUME_CONFIG::getVolume);
    }
}
