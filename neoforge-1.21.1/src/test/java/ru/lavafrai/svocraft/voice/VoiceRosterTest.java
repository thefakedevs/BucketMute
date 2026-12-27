package ru.lavafrai.svocraft.voice;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class VoiceRosterTest {
    private static VoiceRoster.Member p(int id, String side, String world, double x) {
        return new VoiceRoster.Member(new UUID(0, id), side, world, x, 20, 0);
    }
    private static void check(boolean test) { if (!test) throw new AssertionError(); }

    public static void main(String[] args) {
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
        var normal = voice.route(0, all, 48, false);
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
        check(normal.near().equals(Set.of(1,2,8)) && normal.team().equals(Set.of(3,9)));
        var whisper = voice.route(0, all, 24, true);
        check(whisper.near().equals(Set.of(1,2)) && whisper.team().isEmpty());
        check(voice.route(6, List.of(1), 48, false).team().isEmpty());
        check(voice.route(11, List.of(2), 48, false).team().isEmpty());
        people.put(9,p(9,"red","a",1000));
        check(!voice.sameSides(new VoiceRoster<>(people)));
        check(new VoiceRoster<>(people).allies(0).size() == 3);
        check(voice.route(0,all,48,false).team().contains(9)); // immutable snapshot
        check(!new VoiceRoster<>(people).route(0,all,48,false).team().contains(9));
        check(Channel.gain(.5,"svo_near", k -> .5) == .25);
        check(Channel.gain(0,"svo_team", k -> 2) == 0);
        check(Channel.gain(1,"svo_team", k -> 0) == 0);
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
            var routes = snapshot.route(0, nearby, 48, false);
            var quiet = snapshot.route(0, nearby, 24, true);
            var sanctions = new HashSet<UUID>();
            for (var member : people.values()) if (random.nextBoolean()) sanctions.add(member.id());
            var visible = VoiceRoster.visibleMutes(speaker.id(), snapshot.allies(0), sanctions, true);
            check(visible.contains(speaker.id()) == sanctions.contains(speaker.id()));
            check(VoiceRoster.visibleMutes(speaker.id(), Set.of(), sanctions, false).equals(sanctions));
            check(!routes.near().contains(0) && !routes.team().contains(0));
            check(quiet.team().isEmpty() && !quiet.near().contains(0));
            for (int j = 1; j < 40; j++) {
                var to = people.get(j);
                boolean sameWorld = to.world().equals(speaker.world());
                boolean close = Math.abs(to.x() - speaker.x()) <= 48;
                boolean ally = to.side() != null && to.side().equals(speaker.side());
                check(routes.near().contains(j) == (sameWorld && close));
                check(routes.team().contains(j) == (sameWorld && !close && ally));
                check(quiet.near().contains(j) == (sameWorld && Math.abs(to.x() - speaker.x()) <= 24));
                check(visible.contains(to.id()) == (sameWorld && ally && sanctions.contains(to.id())));
            }
        }
        System.out.println("PASS VoiceRoster, 10,000 x 40 players, CTF + Trigger, whisper, mutes and volume");
    }
}
