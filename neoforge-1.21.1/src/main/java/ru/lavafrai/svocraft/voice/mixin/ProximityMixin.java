package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.api.events.SoundPacketEvent;
import de.maxhenkel.voicechat.voice.common.GroupSoundPacket;
import de.maxhenkel.voicechat.voice.common.MicPacket;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import de.maxhenkel.voicechat.voice.server.Server;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.MatchVoice;
import ru.lavafrai.svocraft.voice.RadioFrame;
import ru.lavafrai.svocraft.voice.VoicePlugin;
import ru.lavafrai.svogame.gameMod.bootstrap.SvoGameMod;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

@Mixin(value = Server.class, remap = false)
abstract class ProximityMixin {
    // SVC has checked SPEAK and dispatched MicrophonePacketEvent (including BucketMute).
    // A tagged packet is consumed even when a transfer or a logout has invalidated its destination.
    @Inject(method = "processMicPacket", at = @At("HEAD"), cancellable = true)
    private void svovoice$radio(ServerPlayer sender, PlayerState state, MicPacket packet, CallbackInfo ci) {
        var radio = RadioFrame.read(packet);
        if (radio == null) return;
        ci.cancel();
        if (!SvoGameMod.isRuntimeEnabled() || state.isDisabled() || state.isDisconnected()
                || state.hasGroup() || packet.isWhispering()) return;
        var delivery = MatchVoice.radio(sender, radio.channel(), radio.session());
        var id = sender.getUUID();
        var server = (Server) (Object) this;
        if (!delivery.normal().isEmpty()) {
            var sound = new GroupSoundPacket(id, id, packet.getData(), packet.getSequenceNumber(), radio.channel().id);
            server.broadcast(delivery.normal(), sound, sender, state, null, SoundPacketEvent.SOURCE_PLUGIN);
        }
        for (var target : delivery.monitoring()) {
            // Separate decoder/stream from ordinary voice, so loss concealment cannot feed a recording.
            var sound = new GroupSoundPacket(target.stream(), id, packet.getData(), packet.getSequenceNumber(), target.category());
            server.broadcast(Set.of(target.listener()), sound, sender, state, null, SoundPacketEvent.SOURCE_PLUGIN);
        }
    }

    // At this point SVC has checked SPEAK, mute plugins and spectator rules. Re-enter its normal
    // broadcast path for the LISTEN permission, receiver state, plugin cancellation and network I/O.
    @Redirect(method = "processProximityPacket", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/server/Server;broadcast(Ljava/util/Collection;" +
                    "Lde/maxhenkel/voicechat/voice/common/SoundPacket;Lnet/minecraft/server/level/ServerPlayer;" +
                    "Lde/maxhenkel/voicechat/voice/common/PlayerState;Ljava/util/UUID;Ljava/lang/String;)V"))
    private void svovoice$route(Server server, Collection<ServerPlayer> local, SoundPacket<?> original,
                                ServerPlayer player, PlayerState state, UUID group, String source) {
        if (!(original instanceof PlayerSoundPacket packet)
                || !SoundPacketEvent.SOURCE_PROXIMITY.equals(source)
                || packet.getCategory() != null || group != null) {
            server.broadcast(local, original, player, state, group, source);
            return;
        }
        // Only ordinary speech by the server-designated host becomes an announcement, also in the lobby.
        if (VoicePlugin.announcing(player.getUUID(), packet.isWhispering())) {
            var host = new GroupSoundPacket(packet.getChannelId(), packet.getSender(), packet.getData(),
                    packet.getSequenceNumber(), Channel.HOST.id);
            server.broadcast(local, host, player, state, null, SoundPacketEvent.SOURCE_PLUGIN);
            return;
        }
        if (!SvoGameMod.isRuntimeEnabled()) {
            server.broadcast(local, original, player, state, group, source);
            return;
        }
        var recipients = MatchVoice.current().proximity(player, local, packet.getDistance());
        // Keep the original channel/sequence and encoded data, including end-of-speech packets.
        if (!recipients.isEmpty()) {
            var nearby = new PlayerSoundPacket(packet.getChannelId(), packet.getSender(), packet.getData(),
                    packet.getSequenceNumber(), packet.isWhispering(), packet.getDistance(), Channel.NEAR.id);
            server.broadcast(recipients, nearby, player, state, null, source);
        }
    }
}
