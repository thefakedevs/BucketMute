package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.config.CategoryVolumeConfig;
import de.maxhenkel.voicechat.config.PlayerVolumeConfig;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.client.speaker.Speaker;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.Ducking;
import ru.lavafrai.svocraft.voice.MonitorMix;
import ru.lavafrai.svocraft.voice.MonitorRouting;
import ru.lavafrai.svocraft.voice.RadioEffect;
import ru.lavafrai.svocraft.voice.client.MonitorClient;

import java.util.UUID;
import java.util.function.Supplier;

@Mixin(value = AudioChannel.class, remap = false)
abstract class ChannelGainMixin {
    @Unique private final RadioEffect svovoice$receiver = new RadioEffect();

    @Shadow private void appendRecording(Supplier<short[]> samples) { throw new AssertionError(); }

    // Drop queued monitor frames after deselection, grant changes or OP revocation.
    @Inject(method = "writeToSpeaker", at = @At("HEAD"), cancellable = true)
    private void svovoice$guardMonitor(SoundPacket<?> packet, short[] samples, CallbackInfo ci) {
        if (MonitorRouting.marked(packet.getCategory()) && !MonitorClient.accepts(packet)) ci.cancel();
    }

    // SVC 2.6.28's first non-positional play call is the GroupSoundPacket path.
    @Redirect(method = "writeToSpeaker", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lde/maxhenkel/voicechat/voice/client/speaker/Speaker;play([SFLjava/lang/String;)V"))
    private void svovoice$radioPlayback(Speaker speaker, short[] samples, float gain, String category,
                                        SoundPacket<?> packet, short[] original) {
        boolean monitor = MonitorRouting.marked(category);
        double nativeMultiplier = 1;
        if (monitor) {
            var view = MonitorClient.view();
            if (!view.accepts(category, packet.getSender(), packet.getChannelId())) return;
            MonitorClient.heard(category, packet.getSender(), gain);
            category = view.group(category).key().channel().id;
        } else {
            // Apply the monitor's temporary mix at playback, after native SVC gains. No
            // stored player/category setting or native packet is changed, and local voice
            // never reaches this radio-only branch.
            Channel channel = Channel.incoming(category);
            if (channel != null && channel.isRadio()) {
                var view = MonitorClient.view();
                nativeMultiplier = view.nativeGain(channel, packet.getSender());
                var group = view.normalGroup(channel);
                if (group != null) MonitorClient.heard(group.token(), packet.getSender(), (float) (gain * nativeMultiplier));
            }
        }
        var playback = svovoice$receiver.playback(samples, (float) (gain * nativeMultiplier), category, System.nanoTime(), !monitor);
        speaker.play(MonitorMix.attenuate(playback, nativeMultiplier), gain, category);
    }

    // Monitor packets use distinct channel IDs and never append decoded PCM to the SVC recorder.
    @Redirect(method = "writeToSpeaker", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lde/maxhenkel/voicechat/voice/client/AudioChannel;appendRecording(Ljava/util/function/Supplier;)V"))
    private void svovoice$record(AudioChannel channel, Supplier<short[]> samples, SoundPacket<?> packet, short[] original) {
        if (!MonitorRouting.marked(packet.getCategory())) appendRecording(samples);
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
        if (MonitorRouting.marked(packet.getCategory())) return svovoice$monitorGain(packet, samples);
        double volume = Channel.gain(config.getVolume((UUID) player), packet.getCategory(),
                VoicechatClient.CATEGORY_VOLUME_CONFIG::getVolume);
        return Ducking.CLIENT.mix(volume, packet.getCategory(), samples, System.nanoTime());
    }

    @Redirect(method = "writeToSpeaker", require = 2, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/config/CategoryVolumeConfig;getVolume(Ljava/lang/Object;)D"))
    private double svovoice$uncached(CategoryVolumeConfig config, Object category, SoundPacket<?> packet, short[] samples) {
        if (MonitorRouting.marked(packet.getCategory())) return svovoice$monitorGain(packet, samples);
        return Ducking.CLIENT.mix(config.getVolume((String) category), packet.getCategory(), samples, System.nanoTime());
    }

    @Unique private double svovoice$monitorGain(SoundPacket<?> packet, short[] samples) {
        var view = MonitorClient.view();
        String category = packet.getCategory();
        if (!view.accepts(category, packet.getSender(), packet.getChannelId())) return 0;
        String base = view.group(category).key().channel().id;
        double volume = Channel.gain(VoicechatClient.PLAYER_VOLUME_CONFIG.getVolume(packet.getSender()), base,
                VoicechatClient.CATEGORY_VOLUME_CONFIG::getVolume) * view.gain(category, packet.getSender());
        return Ducking.CLIENT.mix(volume, base, samples, System.nanoTime());
    }
}
