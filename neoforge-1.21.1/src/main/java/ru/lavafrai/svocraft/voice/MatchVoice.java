package ru.lavafrai.svocraft.voice;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ru.lavafrai.svogame.gameMod.shared.api.SvoTeamResolver;

import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.DEDICATED_SERVER)
public final class MatchVoice {
    private static final VoiceRoster<ServerPlayer> EMPTY = new VoiceRoster<>(Map.of());
    private static volatile VoiceRoster<ServerPlayer> roster = EMPTY;
    private static boolean match;

    private MatchVoice() {}

    public static VoiceRoster<ServerPlayer> current() { return roster; }

    @SubscribeEvent
    public static void start(ServerAboutToStartEvent event) { ProxyMutes.start(); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var mode = SvoTeamResolver.activeMode(server);
        boolean active = !SvoTeamResolver.DEFAULT_MODE.equals(mode);
        var members = new HashMap<ServerPlayer, VoiceRoster.Member>();
        for (var player : server.getPlayerList().getPlayers()) {
            var side = active ? SvoTeamResolver.resolve(player, mode).getTeamId() : null;
            members.put(player, new VoiceRoster.Member(player.getUUID(), side, player.level().dimension(),
                    player.getX(), player.getY(), player.getZ()));
        }
        var previous = roster;
        roster = new VoiceRoster<>(members);
        if (ProxyMutes.consumeChange() || match != active || server.getTickCount() % 100 == 0
                || !previous.sameSides(roster)) {
            match = active;
            VoiceIcons.sync(roster, match);
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ProxyMutes.remove(player.getUUID());
        if (!roster.members().containsKey(player)) return;
        var members = new HashMap<>(roster.members());
        members.remove(player);
        roster = new VoiceRoster<>(members);
        if (!members.isEmpty()) VoiceIcons.sync(roster, match);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        roster = EMPTY;
        match = false;
        ProxyMutes.stop();
    }
}
