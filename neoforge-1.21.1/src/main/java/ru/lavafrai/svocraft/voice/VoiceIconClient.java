package ru.lavafrai.svocraft.voice;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import ru.lavafrai.svocraft.voice.client.RadioInput;
import ru.lavafrai.svocraft.voice.client.MonitorClient;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.CLIENT)
public final class VoiceIconClient {
    private VoiceIconClient() {}

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) reset();
    }

    private static void reset() {
        VoiceIcons.clear();
        MonitorClient.clear();
        RadioInput.clear();
    }
}
