package ru.lavafrai.svocraft.voice.client;

import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import net.minecraft.Util;
import ru.lavafrai.svocraft.voice.MonitorMix;
import ru.lavafrai.svocraft.voice.MonitorPackets;
import ru.lavafrai.svocraft.voice.MonitorPreferences;
import ru.lavafrai.svocraft.voice.MonitorRouting;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Only the game thread changes settings; audio threads read a single immutable view. */
public final class MonitorClient {
    private static final MonitorPreferences preferences = new MonitorPreferences();
    private static final ConcurrentHashMap<MonitorMix.SpeakerKey, Long> activity = new ConcurrentHashMap<>();
    private static volatile MonitorMix view = preferences.view();

    private MonitorClient() {}

    public static MonitorMix view() { return view; }
    public static boolean allowed() { return view.catalog().allowed(); }

    public static void acceptCatalog(MonitorRouting.Catalog next) {
        var previous = view;
        if (previous.catalog().equals(next)) return;
        boolean newGrant = !previous.catalog().grant().equals(next.grant());
        preferences.acceptCatalog(next);
        publish(!newGrant);
        if (newGrant) activity.clear();
        else activity.keySet().removeIf(key -> !view.known(key));
        if (newGrant) {
            closeOldStreams(previous.catalog());
            if (next.allowed()) MonitorPackets.select(next.grant(), Set.of());
        }
    }

    public static void clear() { acceptCatalog(MonitorRouting.Catalog.EMPTY); }

    private static void closeOldStreams(MonitorRouting.Catalog old) {
        var client = ClientManager.getClient();
        if (client == null || !old.allowed()) return;
        var ids = new HashSet<UUID>();
        for (var group : old.groups()) for (var speaker : group.speakers())
            ids.add(MonitorRouting.stream(old.grant(), speaker.id()));
        // SVC may wait for each playback thread. Never block the Minecraft thread on audio shutdown.
        CompletableFuture.runAsync(() -> ids.forEach(client::closeAudioChannel));
    }

    private static void publish(boolean tellServer) {
        var previous = view;
        var next = preferences.view();
        view = next;
        if (tellServer && next.catalog().allowed() && !next.effective().equals(previous.effective()))
            MonitorPackets.select(next.catalog().grant(), next.effective());
    }

    public static void toggle(String token) {
        preferences.toggle(token);
        publish(true);
    }

    public static void selectAll(Collection<String> tokens) {
        preferences.selectAll(tokens);
        publish(true);
    }

    public static void mute(String token) {
        preferences.mute(token);
        publish(true);
    }

    public static void solo(String token) {
        preferences.solo(token);
        publish(true);
    }

    public static void muteSpeaker(MonitorMix.SpeakerKey speaker) {
        preferences.muteSpeaker(speaker);
        publish(true);
    }

    public static void soloSpeaker(MonitorMix.SpeakerKey speaker) {
        preferences.soloSpeaker(speaker);
        publish(true);
    }

    public static void stopAll() {
        preferences.stopAll();
        activity.clear();
        publish(true);
    }

    public static void volume(String token, double value) {
        preferences.volume(token, value);
        publish(true);
    }
    public static void volume(MonitorMix.SpeakerKey speaker, double value) {
        preferences.volume(speaker, value);
        publish(true);
    }
    public static void master(double value) { preferences.master(value); publish(false); }

    public static boolean accepts(SoundPacket<?> packet) {
        return view.accepts(packet.getCategory(), packet.getSender(), packet.getChannelId());
    }

    public static void heard(String token, UUID speaker, float volume) {
        if (volume > 0 && view.audible(token, speaker) > 0) activity.put(new MonitorMix.SpeakerKey(token, speaker), Util.getMillis());
    }

    public static boolean speaking(String token, UUID speaker) {
        return Util.getMillis() - activity.getOrDefault(new MonitorMix.SpeakerKey(token, speaker), 0L) < 250
                && view.audible(token, speaker) > 0;
    }
}
