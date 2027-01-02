package ru.lavafrai.svocraft.voice;

import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;

/** One instance per receiving SVC AudioChannel. PCM is mono, signed 16-bit, 48 kHz. */
public final class RadioEffect {
    private static final int RATE = 48_000;
    private static final long LOST_STOP_NS = 350_000_000L;
    private final SplittableRandom noise;
    private Transmission active;
    private long lastFrame;

    public RadioEffect() {
        this(ThreadLocalRandom.current().nextLong());
    }

    RadioEffect(long seed) {
        noise = new SplittableRandom(seed);
    }

    public void reset() {
        active = null;
    }

    public short[] playback(short[] samples, float gain, String category, long now) {
        return playback(samples, gain, category, now, true);
    }

    public short[] playback(short[] samples, float gain, String category, long now, boolean openingNoise) {
        Channel channel = Channel.incoming(category);
        if (channel == null || !channel.isRadio() || !(gain > 0) || samples.length == 0) {
            reset();
            return samples;
        }
        // An explicit stop normally resets the decoder. Also handle a lost stop datagram.
        if (active == null || channel != active.channel || openingNoise != active.openingNoise || now - lastFrame > LOST_STOP_NS) {
            active = new Transmission(channel, openingNoise);
        }
        lastFrame = now;

        // OpenAL queues the array asynchronously. SVC still needs the original for levels and recordings.
        short[] output = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            double sample = active.process(samples[i] / 32768.0, noise);
            output[i] = (short) Math.clamp(Math.round(sample * 32768), -32768, 32767);
        }
        return output;
    }

    private static final class Transmission {
        private static final double ATTACK = 1 - Math.exp(-1 / (RATE * .003));
        private static final double RELEASE = 1 - Math.exp(-1 / (RATE * .085));
        private static final int OPENING = RATE * 80 / 1000;
        private static final double LIMIT = .198;

        private final Channel channel;
        private final boolean openingNoise;
        // Roll off bass in two stages and emphasize consonants before compression.
        private final Filter rumble = new Filter(Kind.HIGH, 405, .76);
        private final Filter bass = new Filter(Kind.HIGH, 330, .707);
        private final Filter presence = new Filter(Kind.BAND, 1730, .95);
        private final Filter hiss = new Filter(Kind.HIGH, 1600, .707);
        // Fourth-order Butterworth output filter also cuts harmonics from the soft limiter.
        private final Filter low1 = new Filter(Kind.LOW, 3150, .541196);
        private final Filter low2 = new Filter(Kind.LOW, 3150, 1.306563);
        private double envelope;
        private int opening = -1;

        Transmission(Channel channel, boolean openingNoise) {
            this.channel = channel;
            this.openingNoise = openingNoise;
        }

        double process(double input, SplittableRandom noise) {
            double voice = bass.apply(rumble.apply(input));
            voice += presence.apply(voice);
            double level = Math.abs(voice);
            envelope += (level - envelope) * (level > envelope ? ATTACK : RELEASE);
            double drive = 3.12 / Math.sqrt(1 + 15 * envelope);
            voice = LIMIT * Math.tanh(voice * drive / LIMIT);

            // Key once, on the first syllable. No carrier on an empty push-to-talk.
            if (openingNoise && opening < 0 && envelope > .0025) opening = 0;
            double carrier = .031 * Math.min(1, envelope * 28);
            if (opening >= 0 && opening < OPENING) {
                double t = (double) opening++ / OPENING;
                carrier += .42 * Math.min(1, 30 * t) * Math.min(1, envelope * 70) * (1 - t) * (1 - t);
            }
            double air = hiss.apply(noise.nextDouble(-1, 1)) * carrier;
            return low2.apply(low1.apply(voice + air));
        }
    }

    private enum Kind { HIGH, BAND, LOW }

    /** Normalized biquad in transposed direct form II. State spans packet boundaries. */
    private static final class Filter {
        private final double b0, b1, b2, a1, a2;
        private double z1, z2;

        Filter(Kind kind, double hz, double q) {
            double w = 2 * Math.PI * hz / RATE;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / (2 * q);
            double scale = 1 / (1 + alpha);
            a1 = -2 * cos * scale;
            a2 = (1 - alpha) * scale;
            b0 = scale * switch (kind) {
                case LOW -> (1 - cos) / 2;
                case HIGH -> (1 + cos) / 2;
                case BAND -> alpha;
            };
            b1 = switch (kind) {
                case LOW -> 2 * b0;
                case HIGH -> -2 * b0;
                case BAND -> 0;
            };
            b2 = kind == Kind.BAND ? -b0 : b0;
        }

        double apply(double input) {
            double output = b0 * input + z1;
            z1 = b1 * input - a1 * output + z2;
            z2 = b2 * input - a2 * output;
            return output;
        }
    }
}
