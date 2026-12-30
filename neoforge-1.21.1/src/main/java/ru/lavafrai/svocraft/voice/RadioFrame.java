package ru.lavafrai.svocraft.voice;

import de.maxhenkel.voicechat.voice.common.MicPacket;

/** One push-to-talk destination, fixed for the audio frame including the final stop packet. */
public record RadioFrame(Channel channel, long session) {
    public RadioFrame {
        if (channel == null || !channel.isRadio() || session == 0) throw new IllegalArgumentException("Invalid radio frame");
    }

    public interface Tagged {
        RadioFrame svovoice$frame();
        void svovoice$frame(RadioFrame frame);
    }

    public static RadioFrame read(MicPacket packet) {
        return ((Tagged) packet).svovoice$frame();
    }

    public void attach(MicPacket packet) {
        ((Tagged) packet).svovoice$frame(this);
    }
}
