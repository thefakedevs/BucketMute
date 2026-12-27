package ru.lavafrai.svocraft.voice;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An immutable tick snapshot. The UDP thread must never query the live scoreboard or player list.
 * Keying by player instance prevents a re-login from inheriting the old connection's side.
 */
public record VoiceRoster<P>(Map<P, Member> members) {
    public VoiceRoster {
        members = Map.copyOf(members);
    }

    public record Member(UUID id, String side, Object world, double x, double y, double z) {
        boolean within(Member other, double radius) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz <= radius * radius;
        }
    }

    public record Routes<P>(Set<P> near, Set<P> team) {}

    boolean sameSides(VoiceRoster<P> other) {
        if (members.size() != other.members.size()) return false;
        for (var entry : members.entrySet()) {
            var old = other.members.get(entry.getKey());
            var now = entry.getValue();
            if (old == null || !old.id.equals(now.id) || !Objects.equals(old.side, now.side)
                    || !old.world.equals(now.world)) return false;
        }
        return true;
    }

    Set<UUID> allies(P listener) {
        Member me = members.get(listener);
        if (me == null || me.side == null) return Set.of();
        Set<UUID> result = new LinkedHashSet<>();
        for (Member other : members.values()) {
            if (me.side.equals(other.side) && me.world.equals(other.world) && !me.id.equals(other.id))
                result.add(other.id);
        }
        return result;
    }

    static Set<UUID> visibleMutes(UUID listener, Set<UUID> allies, Set<UUID> muted, boolean restricted) {
        if (!restricted || muted.isEmpty()) return muted;
        var result = new LinkedHashSet<>(muted);
        result.removeIf(id -> !listener.equals(id) && !allies.contains(id));
        return result;
    }

    /** Use SVC's local recipients as an upper bound. Never expand a whisper to the whole side. */
    public Routes<P> route(P speaker, Collection<P> local, float radius, boolean whisper) {
        Set<P> near = new LinkedHashSet<>(local);
        near.remove(speaker);
        Member from = members.get(speaker);
        if (from == null) return new Routes<>(near, Set.of());
        // SVC's broadcast radius can exceed the audible radius (notably for whispers).
        near.removeIf(p -> {
            Member to = members.get(p);
            return to != null && (from.id.equals(to.id) || !from.world.equals(to.world) || !from.within(to, radius));
        });
        if (whisper || from.side == null || !(radius > 0) || !Float.isFinite(radius))
            return new Routes<>(near, Set.of());

        Set<P> team = new LinkedHashSet<>();
        for (var entry : members.entrySet()) {
            Member to = entry.getValue();
            if (from.id.equals(to.id) || !from.side.equals(to.side) || !from.world.equals(to.world)) continue;
            if (!from.within(to, radius)) team.add(entry.getKey());
        }
        return new Routes<>(near, team);
    }
}
