package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.api.events.SoundPacketEvent;
import de.maxhenkel.voicechat.voice.common.GroupSoundPacket;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import de.maxhenkel.voicechat.voice.server.Server;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.MatchVoice;
import ru.lavafrai.svogame.gameMod.bootstrap.SvoGameMod;

import java.util.Collection;
import java.util.UUID;

@Mixin(value = Server.class, remap = false)
abstract class ProximityMixin {
    // At this point SVC has checked SPEAK, mute plugins and spectator rules. Re-enter its normal
    // broadcast path for the LISTEN permission, receiver state, plugin cancellation and network I/O.
    @Redirect(method = "processProximityPacket", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/server/Server;broadcast(Ljava/util/Collection;" +
                    "Lde/maxhenkel/voicechat/voice/common/SoundPacket;Lnet/minecraft/server/level/ServerPlayer;" +
                    "Lde/maxhenkel/voicechat/voice/common/PlayerState;Ljava/util/UUID;Ljava/lang/String;)V"))
    private void svovoice$route(Server server, Collection<ServerPlayer> local, SoundPacket<?> original,
                                ServerPlayer player, PlayerState state, UUID group, String source) {
        if (!SvoGameMod.isRuntimeEnabled() || !(original instanceof PlayerSoundPacket packet)
                || !SoundPacketEvent.SOURCE_PROXIMITY.equals(source)
                || packet.getCategory() != null || group != null) {
            server.broadcast(local, original, player, state, group, source);
            return;
        }
        var routes = MatchVoice.current().route(player, local, packet.getDistance(), packet.isWhispering());
        // Keep the original channel/sequence and encoded data, including end-of-speech packets.
        if (!routes.near().isEmpty()) {
            var nearby = new PlayerSoundPacket(packet.getChannelId(), packet.getSender(), packet.getData(),
                    packet.getSequenceNumber(), packet.isWhispering(), packet.getDistance(), Channel.NEAR.id);
            server.broadcast(routes.near(), nearby, player, state, null, source);
        }
        if (!routes.team().isEmpty()) {
            var team = new GroupSoundPacket(packet.getChannelId(), packet.getSender(), packet.getData(),
                    packet.getSequenceNumber(), Channel.TEAM.id);
            server.broadcast(routes.team(), team, player, state, null, SoundPacketEvent.SOURCE_PLUGIN);
        }
    }
}
