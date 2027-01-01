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
import ru.lavafrai.svogame.gameMod.shared.api.SvoGameApi;
import ru.lavafrai.svogame.gameMod.shared.data.TeamManager;
import ru.lavafrai.svogame.shared.models.match.MatchRoster;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.DEDICATED_SERVER)
public final class MatchVoice {
    private static final VoiceRoster<ServerPlayer> EMPTY = new VoiceRoster<>(Map.of());
    private static volatile VoiceRoster<ServerPlayer> roster = EMPTY;
    private static boolean match;
    private static UUID matchId;
    private static MatchRoster lastRoster;
    private static Map<UUID, Squad> squads = Map.of();

    private record Squad(String side, String id) {}

    // Legacy fallback for standalone games and the interval before the first proxy snapshot.
    private static Map<UUID, Squad> index(MatchRoster source) {
        if (source == null) return Map.of();
        Map<UUID, Squad> result = new HashMap<>();
        for (var side : source.getSides()) {
            for (var group : side.getSquads().entrySet()) {
                if (group.getKey().isBlank()) continue;
                var squad = new Squad(side.getId(), group.getKey());
                for (var member : group.getValue()) result.put(member.getUuid(), squad);
            }
        }
        return result;
    }

    private static String rosterSquad(UUID player, String side) {
        var group = squads.get(player);
        if (side == null || group == null) return null;
        // CTF exposes its scoreboard names to the resolver, and short side IDs to the roster.
        var id = switch (side) {
            case TeamManager.ATTACK_TEAM_NAME -> "attack";
            case TeamManager.DEFENCE_TEAM_NAME -> "defense";
            default -> side;
        };
        return group.side.equals(id) ? group.id : null;
    }

    private MatchVoice() {}

    public static VoiceRoster<ServerPlayer> current() { return roster; }

    @SubscribeEvent
    public static void start(ServerAboutToStartEvent event) { ProxyMutes.start(); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var mode = SvoTeamResolver.activeMode(server);
        boolean active = !SvoTeamResolver.DEFAULT_MODE.equals(mode);
        var game = active ? SvoGameApi.INSTANCE.getActiveGame() : null;
        var nextId = game == null || game.getResult() != null ? null : game.getGameId();
        var directory = nextId == null ? null : SvoGameApi.INSTANCE.getVoiceSquads(nextId);
        var spec = nextId == null || directory != null ? null : game.getMatchBootSpec();
        var source = spec == null ? null : spec.getRoster();
        if (source != lastRoster) {
            squads = index(source);
            lastRoster = source;
        }
        boolean sameGame = Objects.equals(nextId, matchId);
        matchId = nextId;
        var previous = roster;
        var members = new HashMap<ServerPlayer, VoiceRoster.Member>();
        for (var player : server.getPlayerList().getPlayers()) {
            var side = active ? SvoTeamResolver.resolve(player, mode).getTeamId() : null;
            var id = player.getUUID();
            members.put(player, VoiceRoster.Member.online(id, side, player.level().dimension(),
                    player.getX(), player.getY(), player.getZ(), directory,
                    directory == null ? rosterSquad(id, side) : null, nextId != null,
                    sameGame ? previous.members().get(player) : null));
        }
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
        matchId = null;
        lastRoster = null;
        squads = Map.of();
        ProxyMutes.stop();
    }
}
