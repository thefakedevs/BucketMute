package ru.lavafrai.svocraft.voice;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Immutable listening settings shared by the client UI and SVC audio threads. */
public record MonitorMix(MonitorRouting.Catalog catalog, Set<String> selected, Set<String> muted, String solo,
                         Map<String, Double> volumes, Set<SpeakerKey> mutedSpeakers, SpeakerKey onlySpeaker,
                         Map<SpeakerKey, Double> speakerVolumes, double master, boolean paused) {
    public record SpeakerKey(String token, UUID id) {}

    public MonitorMix {
        selected = Set.copyOf(selected);
        muted = Set.copyOf(muted);
        volumes = Map.copyOf(volumes);
        mutedSpeakers = Set.copyOf(mutedSpeakers);
        speakerVolumes = Map.copyOf(speakerVolumes);
    }

    public Set<String> effective() {
        if (paused) return Set.of();
        return selected.stream().filter(token -> !muted.contains(token) && (solo == null || solo.equals(token)))
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean active() { return catalog.allowed() && (paused || !selected.isEmpty()); }

    public MonitorRouting.Group group(String token) {
        return catalog.groups().stream().filter(g -> g.token().equals(token)).findFirst().orElse(null);
    }

    public MonitorRouting.Group normalGroup(Channel channel) {
        return catalog.groups().stream().filter(g -> g.normal() && g.key().channel() == channel).findFirst().orElse(null);
    }

    public boolean known(SpeakerKey speaker) {
        var group = group(speaker.token);
        return group != null && group.speakers().stream().anyMatch(s -> s.id().equals(speaker.id));
    }

    public double gain(String token, UUID sender) {
        var group = group(token);
        if (!catalog.allowed() || paused || group == null || group.normal() || !known(new SpeakerKey(token, sender))
                || !selected.contains(token)) return 0;
        return selectedGain(token, sender);
    }

    /** A temporary multiplier for native radio only; no persisted SVC settings are touched. */
    public double nativeGain(Channel channel, UUID sender) {
        if (channel == null || !channel.isRadio() || !active()) return 1;
        if (paused) return 0;
        var group = normalGroup(channel);
        // A catalog can race a new player's first UDP packet. During solo, unknown native
        // speakers must stay silent until the authoritative catalog catches up.
        if (solo != null && (group == null || !solo.equals(group.token()) || !known(new SpeakerKey(group.token(), sender)))) return 0;
        if (group == null || !selected.contains(group.token())) return 1;
        return selectedGain(group.token(), sender);
    }

    public double audible(String token, UUID sender) {
        var group = group(token);
        if (group == null || !known(new SpeakerKey(token, sender))) return 0;
        return group.normal() ? nativeGain(group.key().channel(), sender) : gain(token, sender);
    }

    private double selectedGain(String token, UUID sender) {
        if (muted.contains(token) || solo != null && !solo.equals(token)) return 0;
        var speaker = new SpeakerKey(token, sender);
        if (mutedSpeakers.contains(speaker) || onlySpeaker != null && !onlySpeaker.equals(speaker)) return 0;
        return master * volumes.getOrDefault(token, 1D) * speakerVolumes.getOrDefault(speaker, 1D);
    }

    public boolean accepts(String token, UUID sender, UUID stream) {
        return MonitorRouting.marked(token) && gain(token, sender) > 0
                && MonitorRouting.stream(catalog.grant(), sender).equals(stream);
    }

    /** Native radio shares an OpenAL source with proximity. Scale only its PCM frame, never
     * the source gain, so buffered adjacent proximity and the native recording stay intact. */
    public static short[] attenuate(short[] samples, double multiplier) {
        if (multiplier >= 1) return samples;
        short[] output = new short[samples.length];
        if (multiplier > 0) for (int i = 0; i < samples.length; ++i)
            output[i] = (short) Math.round(samples[i] * multiplier);
        return output;
    }
}
