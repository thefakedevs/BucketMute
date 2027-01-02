package ru.lavafrai.svocraft.voice;

import java.util.Arrays;

final class RadioEffectTest {
    private static final String TEAM = Channel.TEAM.id;
    private static final String SQUAD = Channel.SQUAD.id;
    private static final long FRAME_NS = 20_000_000L;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static short[] tone(int hz, int amplitude, int length) {
        short[] pcm = new short[length];
        for (int i = 0; i < length; i++) {
            pcm[i] = (short) Math.round(amplitude * Math.sin(i * 2 * Math.PI * hz / 48_000));
        }
        return pcm;
    }

    private static double level(int hz, int amplitude) {
        short[] input = tone(hz, amplitude, 24_000);
        short[] out = new RadioEffect(77).playback(input, .4f, TEAM, 0);
        double energy = 0;
        for (int i = 12_000; i < out.length; i++) energy += out[i] * out[i];
        return Math.sqrt(energy / 12_000);
    }

    static void run() {
        short[] frame = tone(750, 5400, 960);
        short[] silence = new short[960];
        var effect = new RadioEffect(17);
        for (String id : new String[]{null, "other", Channel.HOST.id, Channel.NEAR.id}) {
            effect.playback(frame, .4f, TEAM, 0);
            check(effect.playback(frame, 1, id, FRAME_NS) == frame, "clean bypass " + id);
            check(Arrays.equals(silence, effect.playback(silence, .4f, TEAM, 2 * FRAME_NS)), "category bleed");
        }
        for (String id : new String[]{TEAM, SQUAD}) {
            short[] original = frame.clone();
            check(effect.playback(frame, 0, id, 0) == frame, "muted volume");
            short[] filtered = effect.playback(frame, .4f, id, FRAME_NS);
            check(filtered.length == frame.length && !Arrays.equals(filtered, frame), "radio not applied");
            check(Arrays.equals(original, frame), "changed recording or level meter input");
            short[] queued = filtered.clone();
            effect.playback(frame, .4f, id, 2 * FRAME_NS);
            check(Arrays.equals(queued, filtered), "reused OpenAL playback buffer");
            effect.reset();
            check(Arrays.equals(silence, effect.playback(silence, .4f, id, 3 * FRAME_NS)), "noise after PTT");
        }
        effect.playback(frame, .4f, TEAM, 0);
        check(Arrays.equals(silence, effect.playback(silence, .4f, SQUAD, FRAME_NS)), "squad bleed");
        effect.playback(frame, .4f, SQUAD, 2 * FRAME_NS);
        check(Arrays.equals(silence, effect.playback(silence, .4f, SQUAD, 500_000_000)), "lost stop");
        short[] empty = new short[0];
        check(effect.playback(empty, .4f, TEAM, 0) == empty, "extra frame at stop");

        // A 20 ms boundary, a short buffer or an interleaved sender must not re-key the receiver.
        short[] source = tone(871, 9800, 15_007);
        short[] expected = new RadioEffect(42).playback(source, 1, TEAM, 0);
        var one = new RadioEffect(42);
        var two = new RadioEffect(93);
        int start = 0;
        while (start < source.length) {
            int end = Math.min(source.length, start + (start == 0 ? 37 : 960));
            long now = start * 1_000_000_000L / 48_000;
            short[] part = one.playback(Arrays.copyOfRange(source, start, end), .4f, TEAM, now);
            check(Arrays.equals(expected, start, end, part, 0, part.length), "frame discontinuity or extra gain");
            check(Arrays.equals(silence, two.playback(silence, 1, TEAM, now)), "other speaker leaked");
            start = end;
        }

        double mid = level(1500, 1800);
        check(mid > 1000 && level(100, 1800) < mid * .06 && level(9000, 1800) < mid * .08, "radio band");
        check(level(1500, 18000) < mid * 5, "no compression");
        short[] full = tone(1600, 32767, 24_000);
        for (short x : new RadioEffect(4).playback(full, 1, SQUAD, 0)) {
            check(x != Short.MIN_VALUE && x != Short.MAX_VALUE, "hard clipping");
        }
        short[] monitoring = new RadioEffect(77).playback(source, 1, TEAM, 0, false);
        check(!Arrays.equals(monitoring, new RadioEffect(77).playback(source, 1, TEAM, 0)), "monitor replays the opening noise");
        var monitorEffect = new RadioEffect(77);
        for (int i = 0; i < source.length; i += 960) {
            int end = Math.min(i + 960, source.length);
            check(Arrays.equals(monitoring, i, end, monitorEffect.playback(Arrays.copyOfRange(source, i, end), 1, TEAM,
                    i * 1_000_000_000L / 48_000, false), 0, end - i), "monitor frame discontinuity");
        }
        System.out.println("PASS radio playback, clean bypass, independent streams, stops, bandwidth and peaks");
    }
}
