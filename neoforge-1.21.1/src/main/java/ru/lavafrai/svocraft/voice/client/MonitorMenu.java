package ru.lavafrai.svocraft.voice.client;

import de.maxhenkel.voicechat.gui.VoiceChatScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import ru.lavafrai.svocraft.voice.SvoVoice;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.CLIENT)
public final class MonitorMenu {
    private record Controls(Button open, Button stop) {}
    private static VoiceChatScreen current;
    private static Controls controls;

    private MonitorMenu() {}

    @SubscribeEvent public static void init(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof VoiceChatScreen screen)) return;
        int x = screen.getGuiLeft();
        int y = screen.getGuiTop() + 80;
        if (y + 20 > screen.height) y = Math.max(0, screen.getGuiTop() - 24);
        var open = Button.builder(MonitorScreen.text("title"), ignored -> {
            if (MonitorClient.allowed()) Minecraft.getInstance().setScreen(new MonitorScreen(screen));
        }).bounds(x, y, 127, 20).build();
        var stop = Button.builder(MonitorScreen.text("stop"), ignored -> MonitorClient.stopAll()).bounds(x + 131, y, 64, 20).build();
        stop.setTooltip(Tooltip.create(MonitorScreen.text("stop_hint")));
        var pair = new Controls(open, stop);
        current = screen;
        controls = pair;
        update(pair);
        event.addListener(open);
        event.addListener(stop);
    }

    @SubscribeEvent public static void render(ScreenEvent.Render.Pre event) {
        if (event.getScreen() == current && controls != null) update(controls);
    }

    private static void update(Controls pair) {
        boolean allowed = MonitorClient.allowed();
        var mix = MonitorClient.view();
        int count = mix.effective().size();
        pair.open.visible = pair.open.active = allowed;
        pair.stop.visible = allowed;
        pair.stop.active = allowed && mix.active();
        pair.open.setMessage(mix.paused() ? MonitorScreen.text("menu_paused")
                : count == 0 ? MonitorScreen.text("title") : MonitorScreen.text("menu_count", count));
    }
}
