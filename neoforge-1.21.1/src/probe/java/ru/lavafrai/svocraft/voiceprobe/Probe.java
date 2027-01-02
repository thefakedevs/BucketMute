package ru.lavafrai.svocraft.voiceprobe;

import com.mojang.authlib.GameProfile;
import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.plugins.PluginManager;
import de.maxhenkel.voicechat.voice.common.*;
import de.maxhenkel.voicechat.voice.server.Server;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.MatchVoice;
import ru.lavafrai.svocraft.voice.MonitorRouting;
import ru.lavafrai.svocraft.voice.RadioFrame;
import ru.lavafrai.svocraft.voice.VoiceRoster;
import ru.lavafrai.svogame.gameMod.shared.api.SvoTeamResolver;
import team.creative.playerrevive.server.PlayerReviveServer;

import java.util.*;

/** Dedicated local test only. No clients or audio devices. Broadcasts are intercepted before delivery. */
@Mod("svovoiceprobe")
public final class Probe {
    private static ServerPlayer source;
    private static final Map<String, String> routes = new TreeMap<>();
    private boolean done;

    public Probe() {
        if (!Boolean.getBoolean("svovoice.probe")) throw new AssertionError("Probe in non-test profile");
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(ServerTickEvent.Post tick) {
        if (done || tick.getServer().getTickCount() < 40) return;
        done = true;
        try {
            var server = tick.getServer();
            check("127.0.0.1".equals(server.getLocalIp()) && server.getPlayerCount() == 0, "Test-only local server");
            var level = server.overworld();
            voice(level);
            if (!Boolean.getBoolean("svovoice.probe.voiceOnly")) revive(level);
            System.out.println("SVO PROBE PASS complete");
        } catch (Throwable t) {
            System.out.println("SVO PROBE FAIL " + t);
            t.printStackTrace();
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static boolean capture(Collection<ServerPlayer> local, SoundPacket<?> packet, ServerPlayer player) {
        if (source == null || player != source) return false;
        check(packet.getData().length == 0 && packet.getSequenceNumber() == 97
                && player.getUUID().equals(packet.getSender()), "sender/sequence");
        boolean monitor = MonitorRouting.marked(packet.getCategory());
        check(monitor != packet.getChannelId().equals(packet.getSender()), "native/monitor stream identity");
        check(packet instanceof GroupSoundPacket && (Channel.TEAM.id.equals(packet.getCategory())
                        || Channel.SQUAD.id.equals(packet.getCategory()) || Channel.HOST.id.equals(packet.getCategory()) || monitor)
                || packet instanceof PlayerSoundPacket && Channel.NEAR.id.equals(packet.getCategory()), "packet type/category");
        for (var receiver : local) {
            check(routes.put(receiver.getScoreboardName(), packet.getCategory()) == null, "duplicate receiver");
        }
        return true;
    }

    private static ServerPlayer player(ServerLevel level, String name, String side, double x) {
        var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), name));
        p.setPos(x, 90, 0);
        var board = level.getScoreboard();
        var team = board.getPlayerTeam(side);
        if (team == null) team = board.addPlayerTeam(side);
        board.addPlayerToTeam(p.getScoreboardName(), team);
        return p;
    }

    private static MicPacket roundTrip(byte[] bytes, RadioFrame frame) {
        var packet = new MicPacket(bytes, false, 97);
        if (frame != null) frame.attach(packet);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            packet.toBytes(buf);
            buf.markReaderIndex();
            check(Arrays.equals(buf.readByteArray(1275), frame != null ? new byte[0] : bytes), "legacy packet");
            check(buf.readLong() == 97 && !buf.readBoolean(), "sequence or whisper");
            if (frame == null) check(!buf.isReadable(), "unexpected local trailer");
            buf.resetReaderIndex();
            var decoded = new MicPacket().fromBytes(buf);
            check(!buf.isReadable() && decoded.getSequenceNumber() == 97 && !decoded.isWhispering()
                    && Arrays.equals(bytes, decoded.getData()) && Objects.equals(frame, RadioFrame.read(decoded)),
                    "SVC round trip");
            return decoded;
        } finally {
            buf.release();
        }
    }

    private static void voice(ServerLevel level) throws Exception {
        Server svc = Voicechat.SERVER.getServer();
        var categories = new TreeMap<String,String>();
        for (var c : svc.getCategoryManager().getCategories()) categories.put(c.getId(), c.getName());
        for (var channel : Channel.values()) check(channel.title.equals(categories.get(channel.id)), "missing " + channel.id);
        var group = List.of(player(level,"QaSelf","blue",0), player(level,"QaNear","blue",10),
                player(level,"QaEnemy","red",12), player(level,"QaFar","blue",200),
                player(level,"QaThird","green",100), player(level,"QaEdge","blue",48.6),
                player(level,"QaOutside","red",30));
        var field = MatchVoice.class.getDeclaredField("routing");
        field.setAccessible(true);
        var constructor = field.getType().getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var original = field.get(null);
        try {
            var members = new HashMap<ServerPlayer,VoiceRoster.Member>();
            for (var p : group) {
                level.addNewPlayer(p);
                String squad = switch (p.getScoreboardName()) {
                    case "QaFar", "QaSelf", "QaEnemy" -> "one";
                    case "QaNear" -> "two";
                    default -> null;
                };
                members.put(p, new VoiceRoster.Member(p.getUUID(), SvoTeamResolver.resolve(p).getTeamId(),
                        squad, level.dimension(), p.getX(), p.getY(), p.getZ(), 723L));
            }
            var roster = new VoiceRoster<>(members);
            field.set(null, constructor.newInstance(roster, MonitorRouting.empty()));
            source = group.getFirst();
            var state = new PlayerState(source.getUUID(), source.getScoreboardName(), false, false);
            var transmit = Server.class.getDeclaredMethod("processMicPacket", ServerPlayer.class, PlayerState.class, MicPacket.class);
            transmit.setAccessible(true);
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], null));
            check(routes.equals(Map.of("QaNear","svo_near","QaEnemy","svo_near","QaOutside","svo_near")), "normal " + routes);
            System.out.println("SVO PROBE PASS proximity " + routes);
            routes.clear();
            transmit.invoke(svc, source, state, new MicPacket(new byte[0], true, 97));
            check(routes.equals(Map.of("QaNear","svo_near","QaEnemy","svo_near")), "whisper " + routes);
            System.out.println("SVO PROBE PASS whisper " + routes);
            for (var channel : List.of(Channel.TEAM, Channel.SQUAD)) {
                var frame = new RadioFrame(channel, 723L);
                roundTrip(new byte[1275], frame);
                routes.clear();
                transmit.invoke(svc, source, state, roundTrip(new byte[0], frame));
                var expected = channel == Channel.TEAM
                        ? Map.of("QaNear","svo_team","QaFar","svo_team","QaEdge","svo_team")
                        : Map.of("QaFar","svo_squad");
                check(routes.equals(expected), channel + " " + routes);
                System.out.println("SVO PROBE PASS " + channel + " " + routes);
                routes.clear();
                transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(channel, 724L)));
                check(routes.isEmpty(), "stale session " + routes);
            }
            System.out.println("SVO PROBE PASS SVC wire, stop, stale session");
            verifyHost(svc, state, transmit);
            // Actual SVC broadcast path: a foreign OP may select multiple channels, and a native
            // recipient who is also monitoring must receive the ordinary packet exactly once.
            var foreign = group.get(2);
            var ally = group.get(3);
            var operator = MatchVoice.class.getDeclaredMethod("operator", ServerPlayer.class);
            operator.setAccessible(true);
            var ops = level.getServer().getPlayerList().getOps();
            check(!(Boolean) operator.invoke(null, foreign), "non-OP received access");
            ops.add(new ServerOpListEntry(foreign.getGameProfile(), 1, false));
            try { check((Boolean) operator.invoke(null, foreign), "actual OP list entry rejected"); }
            finally { ops.remove(foreign.getGameProfile()); }
            check(!(Boolean) operator.invoke(null, foreign), "deop did not revoke eligibility");
            var match = UUID.randomUUID();
            var monitor = MonitorRouting.<ServerPlayer>empty().refresh(match, roster, Set.of(foreign, ally), Map.of());
            for (var op : List.of(foreign, ally)) {
                var catalog = monitor.catalog(op);
                monitor = monitor.select(op, catalog.grant(), catalog.groups().stream().map(MonitorRouting.Group::token).collect(java.util.stream.Collectors.toSet()));
            }
            field.set(null, constructor.newInstance(roster, monitor));
            verifyMonitorMute(state);
            for (var channel : List.of(Channel.TEAM, Channel.SQUAD)) {
                routes.clear();
                transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(channel, 723L)));
                check(routes.get("QaFar").equals(channel.id) && MonitorRouting.marked(routes.get("QaEnemy")), "monitor duplicate or missing " + routes);
                check(!routes.containsKey("QaThird") && routes.size() == (channel == Channel.TEAM ? 4 : 2), "unsubscribed monitor " + routes);
                var target = monitor.radio(roster, source, channel, 723L).monitoring().getFirst();
                var audio = new GroupSoundPacket(target.stream(), source.getUUID(), new byte[1275], 98, target.category());
                var buffer = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    audio.toBytes(buffer);
                    var decoded = new GroupSoundPacket().fromBytes(buffer);
                    check(!buffer.isReadable() && decoded.getChannelId().equals(target.stream()) && decoded.getSender().equals(source.getUUID())
                            && decoded.getCategory().equals(target.category()) && decoded.getData().length == 1275, "monitor SVC wire");
                } finally { buffer.release(); }
            }
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], null));
            check(routes.equals(Map.of("QaNear","svo_near","QaEnemy","svo_near","QaOutside","svo_near")), "monitor changed proximity");
            field.set(null, constructor.newInstance(roster, monitor.revoke(foreign)));
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(Channel.SQUAD, 723L)));
            check(routes.equals(Map.of("QaFar", "svo_squad")), "monitor revocation " + routes);
            System.out.println("SVO PROBE PASS monitor multi-channel, native deduplication, wire and revoked subscription");
            // Move our only squadmate to the enemy side. Local and team receivers still exist.
            var far = group.get(3);
            var old = members.get(far);
            members.put(far, new VoiceRoster.Member(old.id(), "red", old.squad(), old.world(),
                    old.x(), old.y(), old.z(), 725L));
            field.set(null, constructor.newInstance(new VoiceRoster<>(members), MonitorRouting.empty()));
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(Channel.SQUAD, 723L)));
            check(routes.isEmpty(), "empty squad leaked " + routes);
            source = group.get(2);
            state = new PlayerState(source.getUUID(), source.getScoreboardName(), false, false);
            transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(Channel.SQUAD, 723L)));
            check(routes.equals(Map.of("QaFar", "svo_squad")), "split after transfer " + routes);
            System.out.println("SVO PROBE PASS split squad, solo silence and transfer " + routes);
        } finally {
            source = null;
            field.set(null, original);
            for (var p : group) level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void verifyMonitorMute(PlayerState state) throws Exception {
        var type = Class.forName("ru.lavafrai.svocraft.voice.ProxyMutes");
        var latest = type.getDeclaredField("latest");
        var behind = type.getDeclaredField("behindProxy");
        latest.setAccessible(true);
        behind.setAccessible(true);
        var status = (Map<UUID,Object>) latest.get(null);
        var values = Class.forName("ru.lavafrai.svocraft.voice.ProxyMutes$Status").asSubclass(Enum.class);
        boolean old = behind.getBoolean(null);
        Object previous = status.get(source.getUUID());
        try {
            behind.setBoolean(null, true);
            var packet = roundTrip(new byte[0], new RadioFrame(Channel.TEAM, 723L));
            status.put(source.getUUID(), Enum.valueOf(values, "MUTED"));
            check(PluginManager.instance().onMicPacket(source, state, packet), "SVC did not cancel muted sender before monitor route");
            status.put(source.getUUID(), Enum.valueOf(values, "NORMAL"));
            check(!PluginManager.instance().onMicPacket(source, state, packet), "SVC cancelled permitted sender");
            System.out.println("SVO PROBE PASS muted sender stopped before monitor routing");
        } finally {
            behind.setBoolean(null, old);
            if (previous == null) status.remove(source.getUUID()); else status.put(source.getUUID(), previous);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void verifyHost(Server svc, PlayerState state, java.lang.reflect.Method transmit) throws Exception {
        var field = Class.forName("ru.lavafrai.svocraft.voice.ProxyMutes").getDeclaredField("latest");
        field.setAccessible(true);
        var status = (Map<UUID,Object>) field.get(null);
        var type = Class.forName("ru.lavafrai.svocraft.voice.ProxyMutes$Status").asSubclass(Enum.class);
        status.put(source.getUUID(), Enum.valueOf(type, "BROADCAST"));
        try {
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], null));
            check(routes.containsKey("QaNear") && routes.values().stream().allMatch(Channel.HOST.id::equals), "host " + routes);
            System.out.println("SVO PROBE PASS announcements " + routes);
            routes.clear();
            transmit.invoke(svc, source, state, new MicPacket(new byte[0], true, 97));
            check(routes.equals(Map.of("QaNear","svo_near","QaEnemy","svo_near")), "host whisper " + routes);
            routes.clear();
            transmit.invoke(svc, source, state, roundTrip(new byte[0], new RadioFrame(Channel.SQUAD, 723L)));
            check(routes.equals(Map.of("QaFar","svo_squad")), "host radio " + routes);
            System.out.println("SVO PROBE PASS private radio and whisper during announcements");
        } finally {
            status.remove(source.getUUID());
        }
    }

    private static void tickPlayer(ServerPlayer p) {
        p.tickCount++;
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Pre(p));
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
    }

    private static void revive(ServerLevel level) {
        var p = player(level, "QaSolo", "svo_attack", 0);
        check(SvoTeamResolver.resolve(p).getTeamId() != null, "team missing");
        PlayerReviveServer.startBleeding(p, p.damageSources().generic());
        check(PlayerReviveServer.timeLeft(p) == 400, "start " + PlayerReviveServer.timeLeft(p));
        for (int i = 1; i < 400; i++) {
            tickPlayer(p);
            check(p.isAlive() && PlayerReviveServer.isBleeding(p) && PlayerReviveServer.timeLeft(p) == 400 - i,
                    "solo lost at tick " + i + " remaining=" + PlayerReviveServer.timeLeft(p));
        }
        tickPlayer(p);
        check(!PlayerReviveServer.isBleeding(p) && p.isDeadOrDying(), "solo did not die at 400");
        System.out.println("SVO PROBE PASS solo death after 400 ticks");

        var down = player(level, "QaDown", "svo_defense", 2);
        var helper = player(level, "QaHelper", "svo_defense", 3);
        PlayerReviveServer.startBleeding(down, down.damageSources().generic());
        for (int i = 0; i < 20; i++) tickPlayer(down);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(helper, InteractionHand.MAIN_HAND, down));
        check(PlayerReviveServer.getBleeding(down).revivingPlayers().contains(helper), "helper not registered");
        for (int i = 1; i < 200; i++) {
            tickPlayer(down);
            check(PlayerReviveServer.isBleeding(down) && PlayerReviveServer.timeLeft(down) == 380
                    && PlayerReviveServer.getBleeding(down).getProgress() == i, "rescue tick " + i);
        }
        tickPlayer(down);
        check(!PlayerReviveServer.isBleeding(down) && down.isAlive(), "not revived at 200");
        System.out.println("SVO PROBE PASS one helper after 200 ticks, bleeding paused");
    }
}
