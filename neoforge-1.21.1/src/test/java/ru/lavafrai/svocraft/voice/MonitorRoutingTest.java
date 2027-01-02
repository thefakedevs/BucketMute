package ru.lavafrai.svocraft.voice;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

final class MonitorRoutingTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static VoiceRoster.Member p(int id, String side, String squad, String world) {
        return new VoiceRoster.Member(new UUID(0, id), side, squad, world, 0, 0, 0, side == null ? 0 : id + 100);
    }
    private static String token(MonitorRouting.Catalog catalog, String side, String squad) {
        return catalog.groups().stream().filter(g -> g.key().equals(new MonitorRouting.Key(side, squad))).findFirst().orElseThrow().token();
    }
    private static Set<String> all(MonitorRouting.Catalog catalog) {
        return catalog.groups().stream().map(MonitorRouting.Group::token).collect(Collectors.toSet());
    }
    private static Set<Integer> monitors(MonitorRouting.Delivery<Integer> delivery) {
        return delivery.monitoring().stream().map(MonitorRouting.Target::listener).collect(Collectors.toSet());
    }
    static void run() {
        var players = new HashMap<>(Map.of(1,p(1,"blue","same","a"), 2,p(2,"blue","same","a"),
                3,p(3,"red","same","a"), 4,p(4,"red",null,"a"), 5,p(5,null,null,"a"),
                6,p(6,null,null,"a"), 7,p(7,null,null,"b"), 8,p(8,"green","solo","a")));
        var roster = new VoiceRoster<>(players);
        UUID match = UUID.randomUUID();
        Set<Integer> ops = Set.of(2, 5, 7);
        var routing = MonitorRouting.<Integer>empty().refresh(match, roster, ops, Map.of());
        var observer = routing.catalog(5);
        var active = routing.catalog(2);
        check(routing.refresh(match, roster, ops, Map.of()) == routing && routing.catalog(5) == observer);
        var moving = new HashMap<>(players);
        var old = moving.get(1);
        moving.put(1, new VoiceRoster.Member(old.id(),old.side(),old.squad(),old.world(),123,45,56,old.session()));
        check(routing.refresh(match, new VoiceRoster<>(moving), ops, Map.of()) == routing);
        var named = routing.refresh(match, roster, ops, Map.of(1,"Alice"), Map.of("blue","Blue team"));
        check(named != routing && named.catalog(5).groups().stream().anyMatch(g -> g.sideName().equals("Blue team")
                && g.speakers().stream().anyMatch(s -> s.name().equals("Alice"))));
        check(named.refresh(match, new VoiceRoster<>(moving), ops, Map.of(1,"Alice"), Map.of("blue","Blue team")) == named);
        var blueSquad = observer.groups().stream().filter(g -> g.key().equals(new MonitorRouting.Key("blue","same"))).findFirst().orElseThrow();
        var redSquad = observer.groups().stream().filter(g -> g.key().equals(new MonitorRouting.Key("red","same"))).findFirst().orElseThrow();
        check(blueSquad.squadNumber() == redSquad.squadNumber() && blueSquad.sideNumber() != redSquad.sideNumber());
        check(observer.allowed() && active.allowed() && routing.catalog(7).groups().isEmpty());
        check(!routing.catalog(6).allowed() && routing.catalog(6).groups().isEmpty());
        check(observer.groups().size() == 6 && observer.groups().stream().allMatch(g -> g.token().length() == 16));
        check(monitors(routing.radio(roster, 1, Channel.TEAM, 101)).isEmpty());
        check(token(observer,"blue","same").equals(token(routing.refresh(match,roster,ops,Map.of()).catalog(5),"blue","same")));
        check(!token(observer,"blue","same").equals(token(observer,"red","same")));
        check(routing.select(6, observer.grant(), all(observer)) == routing);
        check(routing.select(5, active.grant(), all(observer)) == routing);
        check(routing.select(5, observer.grant(), Set.of("invented")) == routing);
        check(routing.select(5, observer.grant(), all(active)) == routing);
        routing = routing.select(5, observer.grant(), all(observer)).select(2, active.grant(), all(active));
        var team = routing.radio(roster, 1, Channel.TEAM, 101);
        var squad = routing.radio(roster, 1, Channel.SQUAD, 101);
        check(team.normal().equals(Set.of(2)) && monitors(team).equals(Set.of(5)) && team.monitoring().size() == 1);
        check(squad.normal().equals(Set.of(2)) && monitors(squad).equals(Set.of(5)));
        check(team.monitoring().getFirst().category().equals(token(observer,"blue",null)));
        check(squad.monitoring().getFirst().category().equals(token(observer,"blue","same")));
        check(team.monitoring().getFirst().stream().equals(squad.monitoring().getFirst().stream()));
        check(!team.monitoring().getFirst().stream().equals(players.get(1).id()));
        check(routing.radio(roster, 3, Channel.TEAM, 103).normal().equals(Set.of(4)));
        check(monitors(routing.radio(roster, 3, Channel.SQUAD, 103)).equals(Set.of(2,5)));
        check(monitors(routing.radio(roster, 8, Channel.SQUAD, 108)).equals(Set.of(2,5)));
        check(routing.radio(roster, 2, Channel.SQUAD, 102).normal().equals(Set.of(1)));
        check(monitors(routing.radio(roster, 2, Channel.SQUAD, 102)).equals(Set.of(5)));
        for (Channel channel : List.of(Channel.NEAR, Channel.HOST)) check(routing.radio(roster, 1, channel, 101).monitoring().isEmpty());
        check(routing.radio(roster, 1, Channel.SQUAD, 999).monitoring().isEmpty());
        check(routing.radio(roster, 4, Channel.SQUAD, 104).monitoring().isEmpty());

        // A replace-all request, followed by deop, logout, dimension and match changes.
        String only = token(observer,"blue",null);
        var filtered = routing.select(5, observer.grant(), Set.of(only));
        check(monitors(filtered.radio(roster, 1, Channel.TEAM, 101)).equals(Set.of(5)));
        check(filtered.radio(roster, 1, Channel.SQUAD, 101).monitoring().isEmpty());
        var stopped = filtered.select(5, observer.grant(), Set.of());
        check(stopped.radio(roster, 1, Channel.TEAM, 101).monitoring().isEmpty());
        var deop = routing.refresh(match, roster, Set.of(2,7), Map.of());
        check(!deop.catalog(5).allowed() && deop.select(5, observer.grant(), all(observer)) == deop);
        var reop = deop.refresh(match, roster, ops, Map.of());
        check(!reop.catalog(5).grant().equals(observer.grant()) && reop.radio(roster, 1, Channel.TEAM, 101).monitoring().isEmpty());
        check(!routing.revoke(5).catalog(5).allowed());
        players.put(5,p(5,null,null,"b"));
        var moved = routing.refresh(match, new VoiceRoster<>(players), ops, Map.of());
        check(!moved.catalog(5).grant().equals(observer.grant()) && moved.catalog(5).groups().isEmpty());
        check(moved.radio(new VoiceRoster<>(players), 1, Channel.TEAM, 101).monitoring().isEmpty());
        check(!routing.refresh(null, roster, ops, Map.of()).catalog(5).allowed());
        var next = routing.refresh(UUID.randomUUID(), roster, ops, Map.of());
        check(!next.catalog(5).grant().equals(observer.grant()) && next.radio(roster,1,Channel.TEAM,101).monitoring().isEmpty());

        // A disappeared squad cannot retain subscriptions or accept a stale token on reappearance.
        players.put(5,p(5,null,null,"a"));
        players.remove(8);
        var vanished = routing.refresh(match, new VoiceRoster<>(players), ops, Map.of());
        check(!all(vanished.catalog(5)).contains(token(observer,"green","solo")));
        players.put(8,p(8,"green","solo","a"));
        var restored = vanished.refresh(match, new VoiceRoster<>(players), ops, Map.of());
        check(!token(restored.catalog(5),"green","solo").equals(token(observer,"green","solo")));
        check(restored.squadNumbers().get("solo").equals(routing.squadNumbers().get("solo")));
        check(restored.radio(roster,8,Channel.SQUAD,108).monitoring().isEmpty());

        // Client mix: exact source identity, stream generation, channel/speaker mute and solo.
        UUID speaker = players.get(1).id(), stream = team.monitoring().getFirst().stream();
        var key = new MonitorMix.SpeakerKey(only, speaker);
        var mix = new MonitorMix(observer, Set.of(only, token(observer,"red",null)), Set.of(), only,
                Map.of(only,.5), Set.of(), null, Map.of(key,.5), .8, false);
        check(mix.effective().equals(Set.of(only)) && mix.accepts(only,speaker,stream));
        check(Math.abs(mix.gain(only,speaker) - .2) < 1e-8);
        check(!mix.accepts(only,players.get(3).id(),stream) && !mix.accepts(only,speaker,speaker));
        check(!mix.accepts(only,speaker,MonitorRouting.stream(next.catalog(5).grant(),speaker)));
        var muted = new MonitorMix(observer, Set.of(only), Set.of(only), null, Map.of(), Set.of(), null, Map.of(), 1, false);
        check(muted.effective().isEmpty() && !muted.accepts(only,speaker,stream));
        var muteSpeaker = new MonitorMix(observer, Set.of(only), Set.of(), null, Map.of(), Set.of(key), null, Map.of(), 1, false);
        check(muteSpeaker.effective().contains(only) && !muteSpeaker.accepts(only,speaker,stream));
        var soloSpeaker = new MonitorMix(observer, Set.of(only), Set.of(), only, Map.of(), Set.of(), key, Map.of(), 1, false);
        check(soloSpeaker.accepts(only,speaker,stream) && !soloSpeaker.accepts(only,players.get(2).id(),MonitorRouting.stream(observer.grant(),players.get(2).id())));
        var normalMix = new MonitorMix(active, all(active), Set.of(), null, Map.of(), Set.of(), null, Map.of(), 1, false);
        check(!normalMix.accepts(token(active,"blue",null),speaker,MonitorRouting.stream(active.grant(),speaker)));
        for (var layout : List.of(new MonitorLayout(320,240), new MonitorLayout(427,320), new MonitorLayout(640,240))) {
            check(layout.left() >= 8 && layout.left() + layout.panelWidth() <= layout.width() - 8);
            check(layout.channelControlsWidth() <= layout.panelWidth());
            check(layout.masterWidth() >= 100 && layout.panelWidth() - layout.masterWidth() >= 142);
            check(MonitorLayout.FIRST_ROW + layout.rows() * layout.rowHeight() <= layout.height() - MonitorLayout.BOTTOM_SPACE);
            check(layout.rows() >= 4);
        }
        check(new MonitorLayout(640,240).rows() == 6);
        System.out.println("PASS monitor routing, private catalogs, split squads, native delivery, filters, grant revocation and client gain");
        System.out.println("PASS monitor layout bounds at three GUI sizes");
    }
}
