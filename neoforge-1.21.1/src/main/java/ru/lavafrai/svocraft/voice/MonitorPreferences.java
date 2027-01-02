package ru.lavafrai.svocraft.voice;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Game-thread mixer controls, independently testable without Minecraft or an audio device. */
public final class MonitorPreferences {
    private MonitorRouting.Catalog catalog = MonitorRouting.Catalog.EMPTY;
    private final Set<String> selected = new HashSet<>(), muted = new HashSet<>();
    private final Map<String, Double> volumes = new HashMap<>();
    private final Set<MonitorMix.SpeakerKey> mutedSpeakers = new HashSet<>();
    private final Map<MonitorMix.SpeakerKey, Double> speakerVolumes = new HashMap<>();
    private String solo;
    private MonitorMix.SpeakerKey onlySpeaker;
    private double master = 1;
    private boolean paused;

    public MonitorMix view() {
        return new MonitorMix(catalog, selected, muted, solo, volumes, mutedSpeakers, onlySpeaker, speakerVolumes, master, paused);
    }

    private MonitorRouting.Group group(String token) {
        return catalog.groups().stream().filter(g -> g.token().equals(token)).findFirst().orElse(null);
    }

    private boolean known(MonitorMix.SpeakerKey speaker) {
        var group = group(speaker.token());
        return group != null && group.speakers().stream().anyMatch(s -> s.id().equals(speaker.id()));
    }

    public void acceptCatalog(MonitorRouting.Catalog next) {
        if (catalog.equals(next)) return;
        if (!catalog.grant().equals(next.grant())) {
            stopAll(); muted.clear(); volumes.clear(); mutedSpeakers.clear(); speakerVolumes.clear(); master = 1;
        }
        catalog = next;
        var tokens = new HashSet<String>();
        var speakers = new HashSet<MonitorMix.SpeakerKey>();
        for (var group : next.groups()) {
            tokens.add(group.token());
            for (var speaker : group.speakers()) speakers.add(new MonitorMix.SpeakerKey(group.token(), speaker.id()));
        }
        selected.retainAll(tokens); muted.retainAll(tokens); volumes.keySet().retainAll(tokens);
        mutedSpeakers.retainAll(speakers); speakerVolumes.keySet().retainAll(speakers);
        if (solo != null && !tokens.contains(solo) || onlySpeaker != null && !speakers.contains(onlySpeaker)) pauseFocus();
    }

    private void clearFocus() { solo = null; onlySpeaker = null; paused = false; }
    private void pauseFocus() { solo = null; onlySpeaker = null; paused = true; }

    public void toggle(String token) {
        if (group(token) == null) return;
        if (selected.remove(token)) {
            if (token.equals(solo)) pauseFocus();
        } else {
            if (paused) { selected.clear(); clearFocus(); }
            selected.add(token);
        }
    }

    public void selectAll(Collection<String> tokens) {
        tokens = tokens.stream().filter(token -> group(token) != null).toList();
        if (tokens.isEmpty()) return;
        if (paused || solo != null) { clearFocus(); selected.addAll(tokens); }
        else if (selected.containsAll(tokens)) selected.removeAll(tokens);
        else selected.addAll(tokens);
    }

    private void selectNative(MonitorRouting.Group group) {
        if (group.normal()) selected.add(group.token());
    }

    public void mute(String token) {
        var group = group(token);
        if (group == null) return;
        selectNative(group);
        if (!muted.add(token)) muted.remove(token);
    }

    public void solo(String token) {
        if (group(token) == null) return;
        if (token.equals(solo) && onlySpeaker == null) clearFocus();
        else { paused = false; onlySpeaker = null; solo = token; selected.add(token); muted.remove(token); }
    }

    public void muteSpeaker(MonitorMix.SpeakerKey speaker) {
        if (!known(speaker)) return;
        selectNative(group(speaker.token()));
        if (!mutedSpeakers.add(speaker)) mutedSpeakers.remove(speaker);
    }

    public void soloSpeaker(MonitorMix.SpeakerKey speaker) {
        if (!known(speaker)) return;
        if (speaker.equals(onlySpeaker)) onlySpeaker = null;
        else {
            paused = false; onlySpeaker = speaker; solo = speaker.token();
            selected.add(solo); muted.remove(solo); mutedSpeakers.remove(speaker);
        }
    }

    public void stopAll() { selected.clear(); clearFocus(); }

    public void volume(String token, double value) {
        var group = group(token);
        if (group != null) { selectNative(group); volumes.put(token, Math.clamp(value, 0, 1)); }
    }

    public void volume(MonitorMix.SpeakerKey speaker, double value) {
        if (known(speaker)) { selectNative(group(speaker.token())); speakerVolumes.put(speaker, Math.clamp(value, 0, 1)); }
    }

    public void master(double value) { master = Math.clamp(value, 0, 1); }
}
