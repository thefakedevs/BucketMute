package ru.lavafrai.svocraft.voice;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import ru.lavafrai.svocraft.voice.client.MonitorClient;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class MonitorPackets {
    private static final int LIMIT = 4096;
    private static final int LABEL = 1024;

    private MonitorPackets() {}

    private record Catalog(MonitorRouting.Catalog view) implements CustomPacketPayload {
        static final Type<Catalog> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SvoVoice.ID, "monitor_catalog"));
        @Override public Type<Catalog> type() { return TYPE; }
    }

    record Selection(UUID grant, Set<String> selected) implements CustomPacketPayload {
        static final Type<Selection> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SvoVoice.ID, "monitor_selection"));
        @Override public Type<Selection> type() { return TYPE; }
    }

    private static int count(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > LIMIT) throw new IllegalArgumentException("Invalid monitor collection size");
        return size;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var catalogCodec = StreamCodec.<RegistryFriendlyByteBuf, Catalog>of((buf, packet) -> {
            var view = packet.view;
            buf.writeUUID(view.grant());
            buf.writeVarInt(view.groups().size());
            for (var group : view.groups()) {
                buf.writeUtf(group.token(), 16);
                buf.writeUtf(group.key().side(), LABEL);
                buf.writeBoolean(group.key().squad() != null);
                if (group.key().squad() != null) buf.writeUtf(group.key().squad(), LABEL);
                buf.writeUtf(group.sideName(), LABEL);
                buf.writeVarInt(group.sideNumber());
                buf.writeVarInt(group.squadNumber());
                buf.writeBoolean(group.normal());
                buf.writeVarInt(group.speakers().size());
                for (var speaker : group.speakers()) {
                    buf.writeUUID(speaker.id());
                    buf.writeUtf(speaker.name(), LABEL);
                }
            }
        }, buf -> {
            UUID grant = buf.readUUID();
            var groups = new ArrayList<MonitorRouting.Group>();
            for (int n = count(buf); n > 0; --n) {
                String token = buf.readUtf(16);
                String side = buf.readUtf(LABEL);
                String squad = buf.readBoolean() ? buf.readUtf(LABEL) : null;
                String sideName = buf.readUtf(LABEL);
                int sideNumber = buf.readVarInt(), squadNumber = buf.readVarInt();
                boolean normal = buf.readBoolean();
                var speakers = new ArrayList<MonitorRouting.Speaker>();
                for (int i = count(buf); i > 0; --i) speakers.add(new MonitorRouting.Speaker(buf.readUUID(), buf.readUtf(LABEL)));
                groups.add(new MonitorRouting.Group(token, new MonitorRouting.Key(side, squad), sideName, sideNumber, squadNumber, normal, speakers));
            }
            return new Catalog(new MonitorRouting.Catalog(grant, groups));
        });
        var selectionCodec = StreamCodec.<RegistryFriendlyByteBuf, Selection>of((buf, packet) -> {
            buf.writeUUID(packet.grant);
            buf.writeVarInt(packet.selected.size());
            for (String token : packet.selected) buf.writeUtf(token, 16);
        }, buf -> {
            UUID grant = buf.readUUID();
            Set<String> selected = new HashSet<>();
            for (int n = count(buf); n > 0; --n) selected.add(buf.readUtf(16));
            return new Selection(grant, Set.copyOf(selected));
        });
        // Separate optional payloads leave the existing icons protocol and ordinary voice compatible.
        var registrar = event.registrar("2").optional();
        registrar.playToClient(Catalog.TYPE, catalogCodec, (packet, context) -> MonitorClient.acceptCatalog(packet.view));
        registrar.playToServer(Selection.TYPE, selectionCodec, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) MatchVoice.selectMonitor(player, packet.grant, packet.selected);
        });
    }

    static boolean supported(ServerPlayer player) {
        return player.connection != null && !player.hasDisconnected() && player.connection.hasChannel(Catalog.TYPE)
                && player.connection.hasChannel(Selection.TYPE);
    }

    static void send(ServerPlayer player, MonitorRouting.Catalog catalog) {
        if (supported(player)) PacketDistributor.sendToPlayer(player, new Catalog(catalog));
    }

    public static void select(UUID grant, Set<String> selected) {
        PacketDistributor.sendToServer(new Selection(grant, selected));
    }
}
