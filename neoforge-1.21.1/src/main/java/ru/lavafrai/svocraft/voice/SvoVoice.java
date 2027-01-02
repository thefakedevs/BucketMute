package ru.lavafrai.svocraft.voice;

import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The lobby shares moderation and icons with the game, but keeps native proximity audio. */
@Mod(SvoVoice.ID)
public final class SvoVoice {
    public static final String ID = "svovoice";

    public SvoVoice(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, VoiceIcons::register);
        modBus.addListener(RegisterPayloadHandlersEvent.class, ProxyMutes::register);
        modBus.addListener(RegisterPayloadHandlersEvent.class, MonitorPackets::register);
    }
}
