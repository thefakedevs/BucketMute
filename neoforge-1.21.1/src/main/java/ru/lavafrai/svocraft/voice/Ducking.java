package ru.lavafrai.svocraft.voice;

/** Preserve SvoVoice 1.3 announcement priority across all SVC playback threads. Times are nanoseconds. */
public final class Ducking {
    public static final Ducking CLIENT = new Ducking();
    private static final long ATTACK = 60_000_000L, HOLD = 250_000_000L, RELEASE = 450_000_000L;
    private static final double LOW = .2;
    private boolean active;
    private long start, last;
    private double initial;

    public synchronized void reset() { active = false; }

    private double gain(long now) {
        if (!active) return 1;
        long elapsed = now - last;
        if (elapsed >= HOLD + RELEASE) return 1;
        if (elapsed > HOLD) return LOW + (1 - LOW) * (elapsed - HOLD) / RELEASE;
        double fraction = Math.clamp((double) (now - start) / ATTACK, 0, 1);
        return initial + (LOW - initial) * fraction;
    }

    public synchronized double mix(double volume, String category, short[] samples, long now) {
        if (!Channel.HOST.id.equals(category)) return volume * gain(now);
        if (volume > 0 && audible(samples) && (!active || now - last >= 0)) {
            if (!active || now - last > HOLD) {
                initial = gain(now);
                start = now;
            }
            last = now;
            active = true;
        }
        return volume;
    }

    private static boolean audible(short[] samples) {
        long energy = 0, threshold = 104L * 104 * samples.length;
        for (short sample : samples) {
            energy += sample * sample;
            if (energy >= threshold) return true;
        }
        return false;
    }
}
