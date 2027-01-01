package ru.lavafrai.svocraft.voice;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.NameTagIconRenderEvent;
import de.maxhenkel.voicechat.api.events.VoiceDistanceEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import ru.lavafrai.svogame.gameMod.bootstrap.SvoGameMod;

@ForgeVoicechatPlugin
public final class VoicePlugin implements VoicechatPlugin {
    public static boolean announcing(java.util.UUID sender, boolean whisper) {
        return !whisper && ProxyMutes.broadcasting(sender);
    }

    @Override public String getPluginId() { return SvoVoice.ID; }

    @Override public void registerEvents(EventRegistration events) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            events.registerEvent(ClientSoundEvent.class, event -> {
                if (VoiceIcons.ownMute()) event.cancel();
            });
            events.registerEvent(NameTagIconRenderEvent.class, event -> {
                if (!VoiceIcons.visible(event.getEntityId())) event.cancel();
            });
        }
        if (FMLEnvironment.dist != Dist.DEDICATED_SERVER) return;
        // The Velocity SVC plugin forwards UDP. Actual microphone events run on NeoForge.
        events.registerEvent(MicrophonePacketEvent.class, event -> {
            var sender = event.getSenderConnection();
            if (sender != null && !ProxyMutes.canSpeak(sender.getPlayer().getUuid())) event.cancel();
        });
        events.registerEvent(VoiceDistanceEvent.class, event -> {
            var sender = event.getSenderConnection();
            if (sender != null && announcing(sender.getPlayer().getUuid(), event.getPacket().isWhispering()))
                event.setDistance(1_000_000F);
        });
        events.registerEvent(VoicechatServerStartedEvent.class, event -> {
            var api = event.getVoicechat();
            for (Channel channel : Channel.values()) {
                if (channel != Channel.HOST && !SvoGameMod.isRuntimeEnabled()) continue;
                api.registerVolumeCategory(api.volumeCategoryBuilder()
                        .setId(channel.id).setName(channel.title).setDescription(channel.description).build());
            }
            System.getLogger(SvoVoice.ID).log(System.Logger.Level.INFO,
                    SvoGameMod.isRuntimeEnabled() ? "SvoVoice registered proximity and team volumes, squad radio and announcements"
                            : "SvoVoice registered announcements, local voice only");
        });
    }
}
