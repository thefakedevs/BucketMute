package ru.lavafrai.svocraft.voice;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class VoiceRosterTest {
    private static VoiceRoster.Member p(int id, String side, String world, double x) {
        String squad = side == null || id % 4 == 1 ? null : "s" + id % 3;
        return new VoiceRoster.Member(new UUID(0, id), side, squad, world, x, 20, 0,
                side == null ? 0 : id + 100);
    }
    private static void check(boolean test) { if (!test) throw new AssertionError(); }

    public static void main(String[] args) {
        splitSquad();
        var people = new HashMap<Integer, VoiceRoster.Member>();
        people.put(0, p(0,"blue","a",0));
        people.put(1, p(1,"blue","a",6));
        people.put(2, p(2,"red","a",-12));
        people.put(3, p(3,"blue","a",48.01));
        people.put(4, p(4,"red","a",48.01));
        people.put(5, p(5,"green","a",300));
        people.put(6, p(6,null,"a",80));
        people.put(7, p(7,"blue","b",90));
        people.put(8, p(8,"blue","a",48));
        people.put(9, p(9,"blue","a",1000));
        var voice = new VoiceRoster<>(people);
        var all = List.of(0,1,1,2,3,4,8);
        var normal = voice.proximity(0, all, 48);
        check(voice.allies(0).equals(Set.of(new UUID(0,1), new UUID(0,3), new UUID(0,8), new UUID(0,9))));
        check(voice.allies(6).isEmpty() && voice.allies(11).isEmpty());
        var self = people.get(0).id();
        var allyId = people.get(1).id();
        var opponent = people.get(2).id();
        var muted = Set.of(self, allyId, opponent);
        check(VoiceRoster.visibleMutes(self, voice.allies(0), muted, true).equals(Set.of(self, allyId)));
        check(VoiceRoster.visibleMutes(opponent, voice.allies(2), muted, true).equals(Set.of(opponent)));
        check(VoiceRoster.visibleMutes(people.get(6).id(), voice.allies(6), muted, true).isEmpty());
        check(VoiceRoster.visibleMutes(opponent, Set.of(), muted, false).equals(muted));
        check(VoiceRoster.visibleMutes(self, Set.of(), Set.of(), true).isEmpty());
        check(voice.sameSides(new VoiceRoster<>(people)));
        check(normal.equals(Set.of(1,2,8)));
        check(voice.proximity(0, all, 24).equals(Set.of(1,2)));
        check(voice.radio(0, Channel.TEAM, 100).equals(Set.of(1,3,8,9)));
        check(voice.radio(0, Channel.SQUAD, 100).equals(Set.of(3)));
        check(voice.radio(1, Channel.SQUAD, 101).isEmpty());
        check(voice.radio(6, Channel.TEAM, 106).isEmpty());
        check(voice.radio(11, Channel.TEAM, 111).isEmpty());
        check(voice.radio(0, Channel.SQUAD, 0).isEmpty());
        check(voice.radio(0, Channel.TEAM, 101).isEmpty());
        check(voice.radio(0, Channel.NEAR, 100).isEmpty());
        check(voice.radio(0, Channel.HOST, 100).isEmpty());
        check(!Channel.HOST.isRadio() && Channel.gain(.5,"svo_host", k -> .5) == .25);
        announcements();
        people.put(9,p(9,"red","a",1000));
        check(!voice.sameSides(new VoiceRoster<>(people)));
        check(new VoiceRoster<>(people).allies(0).size() == 3);
        check(voice.radio(0, Channel.TEAM, 100).contains(9)); // immutable snapshot
        check(!new VoiceRoster<>(people).radio(0, Channel.TEAM, 100).contains(9));
        people.put(0, new VoiceRoster.Member(self, "blue", "s1", "a", 0, 20, 0, 201));
        var switched = new VoiceRoster<>(people);
        check(!voice.sameSides(switched));
        check(switched.radio(0, Channel.SQUAD, 100).isEmpty());
        check(switched.radio(0, Channel.TEAM, 100).isEmpty());
        check(Channel.gain(.5,"svo_near", k -> .5) == .25);
        check(Channel.gain(0,"svo_team", k -> 2) == 0);
        check(Channel.gain(1,"svo_team", k -> 0) == 0);
        check(Channel.gain(.5,"svo_squad", k -> .4) == .2);
        check(Channel.gain(.75,null, k -> 0) == .75);
        check(Channel.gain(.75,"other", k -> 0) == .75);

        var random = new Random(463);
        String[] sides = {"blue", "red", "green", "attack", "defense", null};
        for (int i = 0; i < 10_000; i++) {
            for (int j = 0; j < 40; j++) {
                people.put(j, p(j, sides[random.nextInt(sides.length)], random.nextInt(20) == 0 ? "b" : "a",
                        random.nextInt(201) - 100));
            }
            var speaker = people.get(0);
            var nearby = people.keySet().stream().filter(j -> people.get(j).world().equals(speaker.world())
                    && Math.abs(people.get(j).x() - speaker.x()) <= 49).toList();
            var snapshot = new VoiceRoster<>(people);
            var routes = snapshot.proximity(0, nearby, 48);
            var quiet = snapshot.proximity(0, nearby, 24);
            var team = snapshot.radio(0, Channel.TEAM, speaker.session());
            var squad = snapshot.radio(0, Channel.SQUAD, speaker.session());
            var sanctions = new HashSet<UUID>();
            for (var member : people.values()) if (random.nextBoolean()) sanctions.add(member.id());
            var visible = VoiceRoster.visibleMutes(speaker.id(), snapshot.allies(0), sanctions, true);
            check(visible.contains(speaker.id()) == sanctions.contains(speaker.id()));
            check(VoiceRoster.visibleMutes(speaker.id(), Set.of(), sanctions, false).equals(sanctions));
            check(!routes.contains(0) && !team.contains(0) && !squad.contains(0) && !quiet.contains(0));
            for (int j = 1; j < 40; j++) {
                var to = people.get(j);
                boolean sameWorld = to.world().equals(speaker.world());
                boolean close = Math.abs(to.x() - speaker.x()) <= 48;
                boolean ally = to.side() != null && to.side().equals(speaker.side());
                check(routes.contains(j) == (sameWorld && close));
                check(team.contains(j) == (sameWorld && ally));
                check(squad.contains(j) == (sameWorld && ally && speaker.squad() != null
                        && speaker.squad().equals(to.squad())));
                check(quiet.contains(j) == (sameWorld && Math.abs(to.x() - speaker.x()) <= 24));
                check(visible.contains(to.id()) == (sameWorld && ally && sanctions.contains(to.id())));
            }
        }
        System.out.println("PASS VoiceRoster, 10,000 x 40 players, near/team/squad, stale session, mutes and gain");
        selector();
        RadioEffectTest.run();
        MonitorRoutingTest.run();
        MonitorPreferencesTest.run();
    }

    private static VoiceRoster.Member online(int player, String side, Map<UUID, String> directory,
                                             VoiceRoster.Member previous) {
        return VoiceRoster.Member.online(new UUID(0, player), side, "world", player * 100, 64, 0,
                directory, "legacy", true, previous);
    }

    private static void splitSquad() {
        var squads = new HashMap<UUID, String>();
        var players = new HashMap<Integer, VoiceRoster.Member>();
        for (int id = 1; id <= 7; id++) {
            squads.put(new UUID(0, id), id == 6 ? "other" : "one");
            players.put(id, online(id, switch (id) {
                case 1, 2, 6 -> "blue";
                case 3, 4 -> "red";
                case 5 -> "green";
                default -> null;
            }, squads, null));
        }
        var voice = new VoiceRoster<>(players);
        var a = players.get(1);
        var b = players.get(2);
        check(voice.radio(1, Channel.SQUAD, a.session()).equals(Set.of(2)));
        check(voice.radio(3, Channel.SQUAD, players.get(3).session()).equals(Set.of(4)));
        check(voice.radio(1, Channel.TEAM, a.session()).equals(Set.of(2, 6)));
        check(players.get(7).squad() == null && players.get(7).session() == 0);
        var solo = players.get(6);
        var selector = new RadioSelector();
        selector.update(solo.session(), solo.squad() != null);
        check(selector.press(10) && selector.release(60) == Channel.SQUAD);
        check(voice.radio(6, selector.selected(), solo.session()).isEmpty());
        check(!voice.radio(6, Channel.TEAM, solo.session()).isEmpty());
        check(online(1, "blue", Map.copyOf(squads), a).session() == a.session());
        var transfer = online(2, "red", squads, b);
        players.put(2, transfer);
        voice = new VoiceRoster<>(players);
        check(voice.radio(2, Channel.SQUAD, b.session()).isEmpty());
        check(voice.radio(2, Channel.SQUAD, transfer.session()).equals(Set.of(3, 4)));
        check(voice.radio(1, Channel.SQUAD, a.session()).isEmpty());
        squads.put(a.id(), "other");
        var changed = online(1, "blue", squads, a);
        players.put(1, changed);
        voice = new VoiceRoster<>(players);
        check(voice.radio(1, Channel.SQUAD, a.session()).isEmpty());
        check(voice.radio(1, Channel.SQUAD, changed.session()).equals(Set.of(6)));
        var left = online(1, "blue", Map.of(), changed);
        check(left.squad() == null && left.session() != changed.session());
        check(online(1, "blue", null, null).squad().equals("legacy"));
        check(online(2, null, squads, transfer).session() == 0);
        check(VoiceRoster.Member.online(a.id(), "blue", "world", 0, 0, 0, squads, null, false, a).session() == 0);
        System.out.println("PASS split across sides, solo channel, role transfer, site update, removal, stale packets");
    }

    private static void announcements() {
        var duck = new Ducking();
        short[] silence = {0, 0}, speech = {105, -105};
        duck.mix(1, "svo_host", silence, 0);
        duck.mix(0, "svo_host", speech, 0);
        check(duck.mix(1, "svo_team", speech, 80_000_000) == 1);
        check(duck.mix(.75, "svo_host", speech, 100_000_000) == .75);
        for (String id : List.of("svo_near","svo_team","svo_squad")) {
            check(Math.abs(duck.mix(1, id, speech, 160_000_000) - .2) < 1e-8);
            check(Math.abs(duck.mix(.5, id, speech, 575_000_000) - .3) < 1e-8);
            check(duck.mix(1, id, speech, 800_000_000) == 1);
        }
        duck.mix(1, "svo_host", speech, 900_000_000);
        duck.reset();
        check(duck.mix(1, null, speech, 990_000_000) == 1);
        System.out.println("PASS announcements, priority, mute and reset");
    }

    private static void selector() {
        var control = new RadioSelector();
        check(!control.press(1));
        check(control.update(10, false) && !control.press(2));
        check(control.selected() == Channel.TEAM);
        check(control.update(11, true));
        check(control.press(10) && !control.press(30));
        check(!control.open(219) && control.release(219) == Channel.SQUAD);
        check(control.press(500) && control.open(710) && control.release(710) == null);
        check(control.selected() == Channel.SQUAD);
        check(control.press(1000));
        control.move(50, 5);
        double angle = control.angle();
        control.move(0, 8);
        check(control.angle() != angle && control.target() == 1);
        check(control.release(1300) == Channel.TEAM);
        check(control.press(1700));
        control.scroll(-1);
        check(control.release(2010) == Channel.SQUAD);
        check(control.press(2100));
        control.move(-23, 12);
        check(control.target() == 0);
        check(!control.update(11, true) && control.held());
        check(control.update(12, false) && !control.held() && control.selected() == Channel.TEAM);
        check(control.release(2450) == null && !control.press(3000));
        check(control.update(0, false) && control.channels().isEmpty());
        System.out.println("PASS radio tap, hold, center cancel, angle, scroll, transfer and lobby");
    }
}
