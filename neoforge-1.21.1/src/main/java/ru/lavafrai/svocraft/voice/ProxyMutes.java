package ru.lavafrai.svocraft.voice;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Velocity owns sanctions and consumes this channel in both forwarding directions.
 * The player is bound to the server connection, never supplied in the packet. */
final class ProxyMutes {
    private static final ConcurrentHashMap<UUID, Status> latest = new ConcurrentHashMap<>();
    private static volatile boolean behindProxy;
    private static boolean changed;

    private ProxyMutes() {}

    private enum Status implements CustomPacketPayload {
        NORMAL, MUTED, BROADCAST;

        private static final Type<Status> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("bucketmute", "mute_status"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Status> CODEC = StreamCodec.of(
                (buf, status) -> buf.writeByte(status.ordinal()),
                buf -> switch (buf.readUnsignedByte()) {
                    case 0 -> NORMAL;
                    case 2 -> BROADCAST;
                    default -> MUTED;
                });

        @Override public Type<Status> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToServer(Status.TYPE, Status.CODEC, (status, context) -> {
            if (!behindProxy || !(context.player() instanceof ServerPlayer player) || player.hasDisconnected()) return;
            if (latest.put(player.getUUID(), status) != status) changed = true;
        });
    }

    static void start() {
        // Local standalone worlds have no Velocity. Both deployed nodes use ProxyCompatibleForge.
        behindProxy = ModList.get().isLoaded("pcf");
    }

    static void stop() {
        behindProxy = false;
        latest.clear();
        changed = false;
    }

    static void remove(UUID player) {
        if (latest.remove(player) != null) changed = true;
    }

    // The UDP thread can run before the first status on login, transfer and reconnect.
    static boolean canSpeak(UUID player) {
        if (!behindProxy) return true;
        var status = latest.get(player);
        return status == Status.NORMAL || status == Status.BROADCAST;
    }

    static boolean broadcasting(UUID player) {
        return latest.get(player) == Status.BROADCAST;
    }

    static boolean consumeChange() {
        boolean dirty = changed;
        changed = false;
        return dirty;
    }

    static Set<UUID> muted() {
        return latest.entrySet().stream().filter(e -> e.getValue() == Status.MUTED)
                .map(e -> e.getKey()).collect(Collectors.toUnmodifiableSet());
    }
}
