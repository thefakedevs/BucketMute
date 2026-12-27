package ru.lavafrai.svocraft.voice;

import java.util.function.ToDoubleFunction;

public enum Channel {
    NEAR("svo_near", "Рядом", "Голоса поблизости, включая шёпот и противников"),
    TEAM("svo_team", "Команда", "Союзники за пределами слышимости");

    public final String id;
    public final String title;
    public final String description;

    Channel(String id, String title, String description) {
        this.id = id;
        this.title = title;
        this.description = description;
    }

    /** For a known speaker SVC normally applies only the individual slider. Preserve personal mutes. */
    public static double gain(double individual, String category, ToDoubleFunction<String> lookup) {
        return NEAR.id.equals(category) || TEAM.id.equals(category)
                ? individual * lookup.applyAsDouble(category) : individual;
    }
}
