package ru.lavafrai.svocraft.voice;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * An immutable tick snapshot. The UDP thread must never query the live scoreboard or player list.
 * Keying by player instance prevents a re-login from inheriting the old connection's side.
 */
public record VoiceRoster<P>(Map<P, Member> members) {
    public VoiceRoster {
        members = Map.copyOf(members);
    }

    public record Member(UUID id, String side, String squad, Object world, double x, double y, double z,
                         long session) {
        public Member {
            if (side == null && (squad != null || session != 0)) throw new IllegalArgumentException("Unassigned radio");
        }

        /** The directory is authoritative even when empty. Only the game server can assign sides. */
        static Member online(UUID id, String side, Object world, double x, double y, double z,
                             Map<UUID, String> directory, String fallback, boolean inMatch, Member previous) {
            String squad = side == null || !inMatch ? null : directory == null ? fallback : directory.get(id);
            long session = 0;
            if (inMatch && side != null) {
                session = previous != null && previous.session != 0 && id.equals(previous.id)
                        && side.equals(previous.side) && Objects.equals(squad, previous.squad) && world.equals(previous.world)
                        ? previous.session : ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
            }
            return new Member(id, side, squad, world, x, y, z, session);
        }

        boolean sameRole(Member other) {
            return other != null && id.equals(other.id) && Objects.equals(side, other.side)
                    && Objects.equals(squad, other.squad) && world.equals(other.world);
        }

        boolean within(Member other, double radius) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz <= radius * radius;
        }
    }

    boolean sameSides(VoiceRoster<P> other) {
        if (members.size() != other.members.size()) return false;
        for (var entry : members.entrySet()) {
            var old = other.members.get(entry.getKey());
            var now = entry.getValue();
            if (!now.sameRole(old) || old.session != now.session) return false;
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

    /** SVC may broadcast beyond the audible radius, in particular for whispers. */
    public Set<P> proximity(P speaker, Collection<P> local, float radius) {
        Set<P> near = new LinkedHashSet<>(local);
        near.remove(speaker);
        Member from = members.get(speaker);
        if (from == null) return near;
        near.removeIf(p -> {
            Member to = members.get(p);
            return to != null && (from.id.equals(to.id) || !from.world.equals(to.world) || !from.within(to, radius));
        });
        return near;
    }

    /** Access is derived from the server snapshot. Stale radio frames never become local speech. */
    public Set<P> radio(P speaker, Channel channel, long session) {
        Member from = members.get(speaker);
        if (!validRadio(from, channel, session)) return Set.of();
        Set<P> result = new LinkedHashSet<>();
        for (var entry : members.entrySet()) {
            Member to = entry.getValue();
            if (to.session == 0 || from.id.equals(to.id) || !from.side.equals(to.side)
                    || !from.world.equals(to.world)) continue;
            if (channel == Channel.TEAM || from.squad.equals(to.squad)) result.add(entry.getKey());
        }
        return result;
    }

    static boolean validRadio(Member from, Channel channel, long session) {
        return from != null && from.side != null && session != 0 && from.session == session
                && (channel == Channel.TEAM || channel == Channel.SQUAD && from.squad != null);
    }
}
