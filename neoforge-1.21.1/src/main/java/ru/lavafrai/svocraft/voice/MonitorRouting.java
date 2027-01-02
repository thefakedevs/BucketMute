package ru.lavafrai.svocraft.voice;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** Server-thread updates and immutable UDP routing. A grant belongs to one player instance and world. */
public record MonitorRouting<P>(UUID match, Map<P, MonitorRouting.Grant> grants, Scope<P> scope,
                                Map<String, Integer> sideNumbers, Map<String, Integer> squadNumbers) {
    public static final String PREFIX = "svom_";
    public static final UUID NONE = new UUID(0, 0);

    public MonitorRouting {
        grants = Map.copyOf(grants);
        sideNumbers = Map.copyOf(sideNumbers);
        squadNumbers = Map.copyOf(squadNumbers);
    }

    public record Speaker(UUID id, String name) {}
    public record Key(String side, String squad) implements Comparable<Key> {
        @Override public int compareTo(Key other) {
            int order = side.compareTo(other.side);
            if (order != 0) return order;
            if (squad == null) return other.squad == null ? 0 : -1;
            return other.squad == null ? 1 : squad.compareTo(other.squad);
        }
        public Channel channel() { return squad == null ? Channel.TEAM : Channel.SQUAD; }
    }
    public record Group(String token, Key key, String sideName, int sideNumber, int squadNumber,
                        boolean normal, List<Speaker> speakers) {
        public Group { speakers = List.copyOf(speakers); }
    }
    public record Catalog(UUID grant, List<Group> groups) {
        public static final Catalog EMPTY = new Catalog(NONE, List.of());
        public Catalog { groups = List.copyOf(groups); }
        public boolean allowed() { return !NONE.equals(grant); }
    }
    record Grant(UUID id, Object world, Map<Key, Group> groups, Set<String> selected, Catalog catalog) {
        Grant { groups = Map.copyOf(groups); selected = Set.copyOf(selected); }
    }
    private record Role(UUID id, String side, String squad, Object world, long session, String name) {}
    record Scope<P>(Map<P, Role> roles, Set<P> eligible, Map<String, String> labels) {
        Scope { roles = Map.copyOf(roles); eligible = Set.copyOf(eligible); labels = Map.copyOf(labels); }
    }
    public record Target<P>(P listener, String category, UUID stream) {}
    public record Delivery<P>(Set<P> normal, List<Target<P>> monitoring) {}

    public static boolean marked(String category) { return category != null && category.startsWith(PREFIX); }

    public static <P> MonitorRouting<P> empty() { return new MonitorRouting<>(null, Map.of(), null, Map.of(), Map.of()); }

    private static String token() {
        // SVC GroupSoundPacket limits the category to 16 characters. The grant catalog is private.
        var id = UUID.randomUUID();
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array()).substring(0, 11);
    }

    public static UUID stream(UUID grant, UUID speaker) {
        var buffer = ByteBuffer.allocate(32).putLong(grant.getMostSignificantBits()).putLong(grant.getLeastSignificantBits())
                .putLong(speaker.getMostSignificantBits()).putLong(speaker.getLeastSignificantBits());
        return UUID.nameUUIDFromBytes(buffer.array());
    }

    public Catalog catalog(P listener) {
        var grant = grants.get(listener);
        return grant == null ? Catalog.EMPTY : grant.catalog();
    }

    public MonitorRouting<P> refresh(UUID nextMatch, VoiceRoster<P> roster, Set<P> eligible, Map<P, String> names) {
        return refresh(nextMatch, roster, eligible, names, Map.of());
    }

    public MonitorRouting<P> refresh(UUID nextMatch, VoiceRoster<P> roster, Set<P> eligible, Map<P, String> names,
                                     Map<String, String> labels) {
        boolean sameMatch = Objects.equals(match, nextMatch);
        if (nextMatch == null || eligible.isEmpty()) {
            if (sameMatch && grants.isEmpty()) return this;
            return new MonitorRouting<>(nextMatch, Map.of(), null, sameMatch ? sideNumbers : Map.of(), sameMatch ? squadNumbers : Map.of());
        }
        Map<P, Role> roles = new HashMap<>();
        roster.members().forEach((player, member) -> roles.put(player, new Role(member.id(), member.side(), member.squad(),
                member.world(), member.session(), names.getOrDefault(player, ""))));
        var nextScope = new Scope<>(roles, eligible, labels);
        if (sameMatch && nextScope.equals(scope)) return this;

        Map<String, Integer> sides = new HashMap<>(sameMatch ? sideNumbers : Map.of());
        Map<String, Integer> squads = new HashMap<>(sameMatch ? squadNumbers : Map.of());
        roles.values().stream().filter(role -> role.session != 0).map(Role::side).distinct().sorted()
                .forEach(side -> sides.computeIfAbsent(side, ignored -> sides.size() + 1));
        roles.values().stream().filter(role -> role.session != 0 && role.squad != null).map(Role::squad).distinct().sorted()
                .forEach(squad -> squads.computeIfAbsent(squad, ignored -> squads.size() + 1));

        Map<Object, Map<Key, List<Speaker>>> worlds = new HashMap<>();
        roles.values().forEach(role -> {
            if (role.session == 0) return;
            var groups = worlds.computeIfAbsent(role.world, ignored -> new TreeMap<>());
            var speaker = new Speaker(role.id, role.name);
            groups.computeIfAbsent(new Key(role.side, null), ignored -> new ArrayList<>()).add(speaker);
            if (role.squad != null) groups.computeIfAbsent(new Key(role.side, role.squad), ignored -> new ArrayList<>()).add(speaker);
        });
        // The member ordering is shared by every operator in the same dimension.
        worlds.values().forEach(groups -> groups.values().forEach(speakers -> speakers.sort(
                java.util.Comparator.comparing(Speaker::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Speaker::id))));
        Map<P, Grant> next = new HashMap<>();
        for (P listener : eligible) {
            var me = roster.members().get(listener);
            if (me == null) continue;
            var old = sameMatch ? grants.get(listener) : null;
            if (old != null && !Objects.equals(old.world, me.world())) old = null;
            UUID id = old == null ? UUID.randomUUID() : old.id;
            Map<Key, Group> groups = new LinkedHashMap<>();
            Set<String> used = new java.util.HashSet<>();
            if (old != null) old.groups.values().forEach(group -> used.add(group.token));
            for (var entry : worlds.getOrDefault(me.world(), Map.of()).entrySet()) {
                Key key = entry.getKey();
                String category;
                if (old != null && old.groups.containsKey(key)) category = old.groups.get(key).token;
                else do { category = token(); } while (!used.add(category));
                var speakers = entry.getValue().stream().filter(s -> !s.id.equals(me.id())).toList();
                boolean normal = me.session() != 0 && key.side.equals(me.side()) && (key.squad == null || key.squad.equals(me.squad()));
                String label = labels.getOrDefault(key.side, "");
                if (label.equals(key.side) || label.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) label = "";
                groups.put(key, new Group(category, key, label, sides.get(key.side),
                        key.squad == null ? 0 : squads.get(key.squad), normal, speakers));
            }
            Set<String> available = groups.values().stream().map(Group::token).collect(Collectors.toSet());
            Set<String> selected = old == null ? Set.of() : old.selected.stream().filter(available::contains).collect(Collectors.toUnmodifiableSet());
            var catalog = new Catalog(id, groups.values().stream().sorted(java.util.Comparator
                    .comparingInt(Group::sideNumber).thenComparingInt(Group::squadNumber)).toList());
            next.put(listener, old != null && old.catalog.equals(catalog) && old.selected.equals(selected)
                    ? old : new Grant(id, me.world(), groups, selected, catalog));
        }
        return new MonitorRouting<>(nextMatch, next, nextScope, sides, squads);
    }

    public MonitorRouting<P> select(P listener, UUID grantId, Set<String> selected) {
        var grant = grants.get(listener);
        if (grant == null || !grant.id.equals(grantId)) return this;
        var available = grant.groups.values().stream().map(Group::token).collect(Collectors.toSet());
        if (!available.containsAll(selected) || grant.selected.equals(selected)) return this;
        var next = new HashMap<>(grants);
        next.put(listener, new Grant(grant.id, grant.world, grant.groups, selected, grant.catalog));
        return new MonitorRouting<>(match, next, scope, sideNumbers, squadNumbers);
    }

    public MonitorRouting<P> revoke(P listener) {
        if (!grants.containsKey(listener)) return this;
        var next = new HashMap<>(grants);
        next.remove(listener);
        return new MonitorRouting<>(match, next, null, sideNumbers, squadNumbers);
    }

    public Delivery<P> radio(VoiceRoster<P> roster, P sender, Channel channel, long session) {
        var from = roster.members().get(sender);
        if (!VoiceRoster.validRadio(from, channel, session)) return new Delivery<>(Set.of(), List.of());
        Set<P> normal = roster.radio(sender, channel, session);
        var key = new Key(from.side(), channel == Channel.SQUAD ? from.squad() : null);
        var extra = new ArrayList<Target<P>>();
        for (var entry : grants.entrySet()) {
            var listener = entry.getKey();
            var to = roster.members().get(listener);
            var grant = entry.getValue();
            if (to == null || to.id().equals(from.id()) || normal.contains(listener)
                    || !from.world().equals(grant.world) || !to.world().equals(grant.world)) continue;
            var group = grant.groups.get(key);
            if (group != null && grant.selected.contains(group.token))
                extra.add(new Target<>(listener, group.token, stream(grant.id, from.id())));
        }
        return new Delivery<>(normal, List.copyOf(extra));
    }
}
