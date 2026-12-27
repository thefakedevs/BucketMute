package ru.lavafrai.svocraft.voice;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Set;
import java.util.UUID;

/** Roster and visible sanctions change atomically, independently of scoreboard teams used for TAB. */
public record VoiceIcons(boolean restricted, Set<UUID> allies, Set<UUID> muted) implements CustomPacketPayload {
    static final Type<VoiceIcons> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SvoVoice.ID, "icons"));
    private record ClientView(VoiceIcons icons, boolean ownMute) {}

    private static final ClientView PENDING = new ClientView(new VoiceIcons(true, Set.of(), Set.of()), false);
    private static volatile ClientView current = PENDING;

    public VoiceIcons {
        allies = Set.copyOf(allies);
        muted = Set.copyOf(muted);
    }

    @Override public Type<VoiceIcons> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<RegistryFriendlyByteBuf, VoiceIcons> codec = StreamCodec.of((buf, icons) -> {
            buf.writeBoolean(icons.restricted);
            buf.writeCollection(icons.allies, (b, id) -> b.writeUUID(id));
            buf.writeCollection(icons.muted, (b, id) -> b.writeUUID(id));
        }, buf -> new VoiceIcons(buf.readBoolean(), Set.copyOf(buf.readList(b -> b.readUUID())),
                Set.copyOf(buf.readList(b -> b.readUUID()))));
        event.registrar("2").optional().playToClient(TYPE, codec, (icons, ctx) ->
                current = new ClientView(icons, icons.muted.contains(ctx.player().getUUID())));
    }

    static void sync(VoiceRoster<ServerPlayer> roster, boolean match) {
        if (roster.members().isEmpty()) return;
        var muted = ProxyMutes.muted();
        for (var player : roster.members().keySet()) {
            Set<UUID> allies = match ? roster.allies(player) : Set.of();
            var visible = VoiceRoster.visibleMutes(player.getUUID(), allies, muted, match);
            send(player, new VoiceIcons(match, allies, visible));
        }
    }

    private static void send(ServerPlayer player, VoiceIcons icons) {
        if (player.connection != null && !player.hasDisconnected() && player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, icons);
        }
    }

    static void clear() { current = PENDING; }

    // Called on the SVC microphone thread. Never access Minecraft.player or mutable world state here.
    static boolean ownMute() { return current.ownMute; }

    public static boolean muted(UUID id) { return current.icons.muted.contains(id); }

    static boolean visible(UUID id) {
        var state = current.icons;
        return !state.restricted || state.allies.contains(id);
    }
}
