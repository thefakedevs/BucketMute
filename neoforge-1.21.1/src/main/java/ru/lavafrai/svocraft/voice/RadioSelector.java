package ru.lavafrai.svocraft.voice;

import java.util.List;

/** Client-thread gesture state. One active transmission never changes destination mid-phrase. */
public final class RadioSelector {
    public static final long HOLD_MS = 210;
    private static final double MAX_TRAVEL = 28, DEAD_ZONE = 5;
    private static final List<Channel> BOTH = List.of(Channel.SQUAD, Channel.TEAM);
    private static final List<Channel> SOLO = List.of(Channel.TEAM);

    private List<Channel> channels = List.of();
    private Channel selected = Channel.TEAM, previous = Channel.SQUAD;
    private long session;
    private long pressed = -1;
    private double x, y;

    public boolean update(long next, boolean squad) {
        var available = next == 0 ? List.<Channel>of() : squad ? BOTH : SOLO;
        if (next == session && channels.equals(available)) return false;
        cancel();
        session = next;
        channels = available;
        if (!available.contains(selected)) selected = Channel.TEAM;
        if (!available.contains(previous) || previous == selected)
            previous = selected == Channel.TEAM ? Channel.SQUAD : Channel.TEAM;
        return true;
    }

    public List<Channel> channels() { return channels; }
    public Channel selected() { return selected; }
    public boolean held() { return pressed >= 0; }
    public boolean open(long now) { return held() && now - pressed >= HOLD_MS; }

    public boolean press(long now) {
        if (held() || channels.size() < 2) return false;
        pressed = now;
        return true;
    }

    public void cancel() {
        pressed = -1;
        x = y = 0;
    }

    public void move(double dx, double dy) {
        if (!held() || !Double.isFinite(dx) || !Double.isFinite(dy)) return;
        x += dx;
        y += dy;
        double scale = Math.max(1, Math.hypot(x, y) / MAX_TRAVEL);
        x /= scale;
        y /= scale;
    }

    public double angle() {
        return Math.hypot(x, y) < DEAD_ZONE ? Double.NaN : Math.atan2(y, x);
    }

    public int target() {
        double angle = angle();
        if (Double.isNaN(angle) || channels.size() < 2) return -1;
        int n = channels.size();
        return Math.floorMod((int) Math.round((angle - Math.PI) * n / (2 * Math.PI)), n);
    }

    public void scroll(int step) {
        if (!held()) return;
        int i = target();
        if (i < 0) i = channels.indexOf(selected);
        double angle = Math.PI + (i + step) * 2 * Math.PI / channels.size();
        x = MAX_TRAVEL * Math.cos(angle);
        y = MAX_TRAVEL * Math.sin(angle);
    }

    /** Null denotes cancel, including a long hold with the pointer in the center. */
    public Channel release(long now) {
        if (!held()) return null;
        int i = target();
        Channel next = !open(now) ? previous : i < 0 ? null : channels.get(i);
        cancel();
        if (next == null || !channels.contains(next)) return null;
        if (selected != next) {
            previous = selected;
            selected = next;
        }
        return selected;
    }
}
