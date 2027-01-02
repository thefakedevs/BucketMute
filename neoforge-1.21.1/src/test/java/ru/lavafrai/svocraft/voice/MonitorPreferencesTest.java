package ru.lavafrai.svocraft.voice;

import java.util.List;
import java.util.Set;
import java.util.UUID;

final class MonitorPreferencesTest {
    private static final UUID GRANT = UUID.randomUUID();
    private static final UUID ALICE = UUID.randomUUID(), BOB = UUID.randomUUID(), CAROL = UUID.randomUUID();
    private static final String TEAM = "svom_team", SQUAD = "svom_squad", REMOTE = "svom_remote";
    private static final MonitorRouting.Speaker A = new MonitorRouting.Speaker(ALICE, "Alice");
    private static final MonitorRouting.Speaker B = new MonitorRouting.Speaker(BOB, "Bob");
    private static final MonitorRouting.Speaker C = new MonitorRouting.Speaker(CAROL, "Carol");

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void equal(double actual, double expected) { check(Math.abs(actual - expected) < 1e-8); }

    private static MonitorRouting.Group group(String token, boolean normal, MonitorRouting.Speaker... speakers) {
        return new MonitorRouting.Group(token, new MonitorRouting.Key(token.equals(REMOTE) ? "red" : "blue",
                token.equals(SQUAD) ? "internal-squad-uuid" : null), "", token.equals(REMOTE) ? 2 : 1,
                token.equals(SQUAD) ? 1 : 0, normal, List.of(speakers));
    }

    private static MonitorRouting.Catalog catalog(MonitorRouting.Group... groups) {
        return new MonitorRouting.Catalog(GRANT, List.of(groups));
    }

    static void run() {
        var team = group(TEAM, true, A, B);
        var squad = group(SQUAD, true, A);
        var remote = group(REMOTE, false, C);
        var all = catalog(team, squad, remote);
        var prefs = new MonitorPreferences();
        prefs.acceptCatalog(all);
        check(!prefs.view().active() && prefs.view().effective().isEmpty());
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 1);
        prefs.volume(TEAM, .5);
        check(prefs.view().selected().contains(TEAM));
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), .5);
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 1);
        prefs.mute(TEAM);
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 0);
        prefs.mute(TEAM);
        var alice = new MonitorMix.SpeakerKey(TEAM, ALICE);
        prefs.volume(alice, .4);
        prefs.master(.5);
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), .1);
        equal(prefs.view().nativeGain(Channel.TEAM, BOB), .25);
        prefs.muteSpeaker(alice);
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 0);
        equal(prefs.view().nativeGain(Channel.TEAM, BOB), .25);
        prefs.muteSpeaker(alice);
        prefs.toggle(REMOTE);
        equal(prefs.view().gain(REMOTE, CAROL), .5);
        prefs.solo(REMOTE);
        check(prefs.view().effective().equals(Set.of(REMOTE)));
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 0);
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 0);
        equal(prefs.view().nativeGain(Channel.NEAR, ALICE), 1);
        equal(prefs.view().nativeGain(Channel.HOST, ALICE), 1);
        prefs.soloSpeaker(alice);
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), .1);
        equal(prefs.view().nativeGain(Channel.TEAM, BOB), 0);
        equal(prefs.view().nativeGain(Channel.TEAM, CAROL), 0);
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 0);
        prefs.solo(TEAM); // speaker -> whole channel
        check(prefs.view().onlySpeaker() == null && TEAM.equals(prefs.view().solo()));
        equal(prefs.view().nativeGain(Channel.TEAM, BOB), .25);
        prefs.solo(TEAM); // channel -> previous selections
        check(prefs.view().solo() == null && prefs.view().effective().equals(Set.of(TEAM, REMOTE)));
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 1);
        prefs.soloSpeaker(alice);
        prefs.soloSpeaker(alice);
        check(prefs.view().onlySpeaker() == null && TEAM.equals(prefs.view().solo()));
        prefs.selectAll(List.of(TEAM, SQUAD, REMOTE));
        check(prefs.view().solo() == null && prefs.view().effective().equals(Set.of(TEAM,SQUAD,REMOTE)));

        // The current speaker leaves while the channel and other subscriptions remain.
        prefs.soloSpeaker(alice);
        prefs.acceptCatalog(catalog(group(TEAM,true,B), squad, remote));
        check(prefs.view().paused() && prefs.view().effective().isEmpty() && prefs.view().active());
        equal(prefs.view().nativeGain(Channel.TEAM, BOB), 0);
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 0);
        equal(prefs.view().gain(REMOTE, CAROL), 0);
        prefs.acceptCatalog(all);
        check(prefs.view().paused() && prefs.view().effective().isEmpty());
        prefs.selectAll(List.of(TEAM,SQUAD,REMOTE));
        check(!prefs.view().paused() && prefs.view().effective().size() == 3);

        // The current channel disappears. Even a repeat snapshot/reopening the menu cannot resume it.
        prefs.solo(REMOTE);
        prefs.acceptCatalog(catalog(team,squad));
        check(prefs.view().paused() && prefs.view().effective().isEmpty());
        prefs.acceptCatalog(catalog(team,squad));
        check(prefs.view().paused());
        prefs.acceptCatalog(all);
        check(prefs.view().paused());
        prefs.solo(SQUAD);
        check(!prefs.view().paused() && prefs.view().effective().equals(Set.of(SQUAD)));
        prefs.toggle(SQUAD);
        check(prefs.view().paused() && prefs.view().effective().isEmpty());
        prefs.stopAll();
        check(!prefs.view().active());
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 1);
        equal(prefs.view().nativeGain(Channel.SQUAD, ALICE), 1);

        // A live side transfer changes the native group while the selected token stays stable.
        prefs.solo(TEAM);
        var switched = catalog(group(TEAM,false,A,B), group(SQUAD,false,A), group(REMOTE,true,C));
        prefs.acceptCatalog(switched);
        check(!prefs.view().paused() && prefs.view().effective().equals(Set.of(TEAM)));
        check(prefs.view().gain(TEAM, ALICE) > 0);
        equal(prefs.view().nativeGain(Channel.TEAM, CAROL), 0);
        equal(prefs.view().nativeGain(Channel.TEAM, ALICE), 0);
        prefs.stopAll();
        equal(prefs.view().nativeGain(Channel.TEAM, CAROL), 1);

        // Logout/regrant starts an entirely fresh mix, irrespective of how a screen was closed.
        prefs.solo(REMOTE);
        prefs.master(.2);
        prefs.acceptCatalog(MonitorRouting.Catalog.EMPTY);
        check(!prefs.view().active() && !prefs.view().catalog().allowed());
        prefs.acceptCatalog(new MonitorRouting.Catalog(UUID.randomUUID(), switched.groups()));
        check(!prefs.view().active() && prefs.view().selected().isEmpty() && !prefs.view().paused());
        equal(prefs.view().master(), 1);
        equal(prefs.view().nativeGain(Channel.TEAM, CAROL), 1);
        short[] nativeFrame = {1000, -2000, 0};
        check(java.util.Arrays.equals(MonitorMix.attenuate(nativeFrame, .5), new short[]{500,-1000,0}));
        check(java.util.Arrays.equals(MonitorMix.attenuate(nativeFrame, 0), new short[3]));
        check(java.util.Arrays.equals(nativeFrame, new short[]{1000,-2000,0}));
        check(MonitorMix.attenuate(nativeFrame, 1) == nativeFrame);
        System.out.println("PASS native radio mix, solo transitions, lost source pause, explicit resume, side transfer and reconnect");
    }
}
