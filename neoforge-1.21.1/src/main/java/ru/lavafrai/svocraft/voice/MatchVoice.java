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
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.DEDICATED_SERVER)
public final class MatchVoice {
    private static final VoiceRoster<ServerPlayer> EMPTY = new VoiceRoster<>(Map.of());
    private record Routing(VoiceRoster<ServerPlayer> roster, MonitorRouting<ServerPlayer> monitor) {}
    private static volatile Routing routing = new Routing(EMPTY, MonitorRouting.empty());
    private static boolean match;
    private static UUID matchId;
    private static MatchRoster lastRoster;
    private static Map<UUID, Squad> squads = Map.of();
    private static MatchRoster lastLabelRoster;
    private static Map<String, String> sideLabels = Map.of();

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

    private static Map<String, String> labels(MatchRoster source) {
        if (source == null) return Map.of();
        Map<String, String> result = new HashMap<>();
        for (var side : source.getSides()) {
            String name = side.getDisplayName();
            if (name.isBlank() || name.equals(side.getId())) continue;
            result.put(side.getId(), name);
            if (side.getId().equals("attack")) result.put(TeamManager.ATTACK_TEAM_NAME, name);
            if (side.getId().equals("defense")) result.put(TeamManager.DEFENCE_TEAM_NAME, name);
        }
        return Map.copyOf(result);
    }

    private MatchVoice() {}

    public static VoiceRoster<ServerPlayer> current() { return routing.roster; }

    public static MonitorRouting.Delivery<ServerPlayer> radio(ServerPlayer sender, Channel channel, long session) {
        var snapshot = routing;
        return snapshot.monitor.radio(snapshot.roster, sender, channel, session);
    }

    private static boolean operator(ServerPlayer player) {
        return player.getServer() != null && !player.hasDisconnected()
                && player.getServer().getPlayerList().getOps().get(player.getGameProfile()) != null;
    }

    /** C2S selections run on the server thread. Neither the grant nor tokens confer OP. */
    static void selectMonitor(ServerPlayer player, UUID grant, Set<String> selected) {
        var snapshot = routing;
        var game = SvoGameApi.INSTANCE.getActiveGame();
        if (!operator(player) || !MonitorPackets.supported(player) || game == null || game.getResult() != null
                || !game.getGameId().equals(snapshot.monitor.match())) {
            var next = snapshot.monitor.revoke(player);
            routing = new Routing(snapshot.roster, next);
            if (next != snapshot.monitor) MonitorPackets.send(player, MonitorRouting.Catalog.EMPTY);
            return;
        }
        routing = new Routing(snapshot.roster, snapshot.monitor.select(player, grant, selected));
    }

    private static void syncMonitors(MonitorRouting<ServerPlayer> before, MonitorRouting<ServerPlayer> after, boolean repeat) {
        if (before == after && !repeat) return;
        var recipients = new HashSet<>(before.grants().keySet());
        recipients.addAll(after.grants().keySet());
        for (var player : recipients) {
            var catalog = after.catalog(player);
            if (repeat && catalog.allowed() || !before.catalog(player).equals(catalog)) MonitorPackets.send(player, catalog);
        }
    }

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
        var spec = nextId == null ? null : game.getMatchBootSpec();
        var labelSource = spec == null ? null : spec.getRoster();
        var source = directory == null ? labelSource : null;
        if (source != lastRoster) {
            squads = index(source);
            lastRoster = source;
        }
        if (labelSource != lastLabelRoster) {
            sideLabels = labels(labelSource);
            lastLabelRoster = labelSource;
        }
        boolean sameGame = Objects.equals(nextId, matchId);
        matchId = nextId;
        var previous = routing;
        var members = new HashMap<ServerPlayer, VoiceRoster.Member>();
        var names = new HashMap<ServerPlayer, String>();
        var operators = new HashSet<ServerPlayer>();
        for (var player : server.getPlayerList().getPlayers()) {
            var side = active ? SvoTeamResolver.resolve(player, mode).getTeamId() : null;
            var id = player.getUUID();
            members.put(player, VoiceRoster.Member.online(id, side, player.level().dimension(),
                    player.getX(), player.getY(), player.getZ(), directory,
                    directory == null ? rosterSquad(id, side) : null, nextId != null,
                    sameGame ? previous.roster.members().get(player) : null));
            names.put(player, player.getGameProfile().getName());
            if (nextId != null && operator(player) && MonitorPackets.supported(player)) operators.add(player);
        }
        var roster = new VoiceRoster<>(members);
        var monitor = previous.monitor.refresh(nextId, roster, operators, names, sideLabels);
        routing = new Routing(roster, monitor);
        syncMonitors(previous.monitor, monitor, server.getTickCount() % 100 == 0);
        if (ProxyMutes.consumeChange() || match != active || server.getTickCount() % 100 == 0
                || !previous.roster.sameSides(roster)) {
            match = active;
            VoiceIcons.sync(roster, match);
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ProxyMutes.remove(player.getUUID());
        var before = routing;
        if (!before.roster.members().containsKey(player)) return;
        var members = new HashMap<>(before.roster.members());
        members.remove(player);
        var roster = new VoiceRoster<>(members);
        routing = new Routing(roster, before.monitor.revoke(player));
        if (!members.isEmpty()) VoiceIcons.sync(roster, match);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        routing = new Routing(EMPTY, MonitorRouting.empty());
        match = false;
        matchId = null;
        lastRoster = null;
        squads = Map.of();
        lastLabelRoster = null;
        sideLabels = Map.of();
        ProxyMutes.stop();
    }
}
