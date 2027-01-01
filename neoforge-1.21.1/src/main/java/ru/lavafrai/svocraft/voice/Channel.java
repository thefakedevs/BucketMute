package ru.lavafrai.svocraft.voice;

import java.util.function.ToDoubleFunction;

public enum Channel {
    NEAR(0, "svo_near", "Рядом", "Голоса поблизости, включая шёпот и противников"),
    TEAM(1, "svo_team", "Команда", "Рация всей команды"),
    SQUAD(2, "svo_squad", "Сквад", "Рация своего сквада"),
    HOST(-1, "svo_host", "Объявления", "Голос ведущих во время трансляции");

    public final int code;
    public final String id;
    public final String title;
    public final String description;

    Channel(int code, String id, String title, String description) {
        this.code = code;
        this.id = id;
        this.title = title;
        this.description = description;
    }

    public boolean isRadio() { return this == TEAM || this == SQUAD; }

    public static Channel radio(int code) {
        return switch (code) {
            case 1 -> TEAM;
            case 2 -> SQUAD;
            default -> throw new IllegalArgumentException("Invalid SvoVoice channel");
        };
    }

    public static Channel incoming(String category) {
        if (category == null || NEAR.id.equals(category)) return NEAR;
        if (TEAM.id.equals(category)) return TEAM;
        if (SQUAD.id.equals(category)) return SQUAD;
        if (HOST.id.equals(category)) return HOST;
        return null;
    }

    /** For a known speaker SVC normally applies only the individual slider. Preserve personal mutes. */
    public static double gain(double individual, String category, ToDoubleFunction<String> lookup) {
        return category != null && incoming(category) != null
                ? individual * lookup.applyAsDouble(category) : individual;
    }
}
