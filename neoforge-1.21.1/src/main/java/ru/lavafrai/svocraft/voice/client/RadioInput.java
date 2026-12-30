package ru.lavafrai.svocraft.voice.client;

import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.KeyEvents;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;
import ru.lavafrai.svocraft.voice.RadioFrame;
import ru.lavafrai.svocraft.voice.RadioSelector;
import ru.lavafrai.svocraft.voice.SvoVoice;
import ru.lavafrai.svocraft.voice.VoiceIcons;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.CLIENT)
public final class RadioInput {
    private static final RadioSelector selector = new RadioSelector();
    private static volatile RadioFrame requested;

    private RadioInput() {}

    /** Read on the SVC microphone thread. No game or input objects are touched here. */
    public static RadioFrame requested() {
        var frame = requested;
        return frame != null && frame.session() == VoiceIcons.view().session() ? frame : null;
    }

    public static void clear() {
        requested = null;
        selector.update(0, false);
        selector.cancel();
        VoiceHud.clear();
    }

    private static void cancel() {
        selector.cancel();
        requested = null;
    }

    private static boolean available(Minecraft mc) {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.isWindowActive() && mc.screen == null && mc.getOverlay() == null;
    }

    private static void refresh() {
        var view = VoiceIcons.view();
        if (selector.update(view.session(), view.squad())) {
            requested = null;
            VoiceHud.clear();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ClientTickEvent.Post event) {
        VoiceKeys.migrateMenu();
        while (VoiceKeys.RADIO.consumeClick()) { /* Use physical press/release edges. */ }
        while (VoiceKeys.SWITCH.consumeClick()) { }
        refresh();
        var mc = Minecraft.getInstance();
        if (!available(mc)) cancel();
        if (requested != null && (VoiceIcons.ownMute() || ClientManager.getPlayerStateManager().isMuted()
                || ClientManager.getPlayerStateManager().isDisabled() || ClientManager.getPlayerStateManager().isDisconnected()))
            requested = null;
        VoiceHud.tick(mc);
    }

    private static boolean edge(KeyMapping key, int action, int modifiers) {
        long now = Util.getMillis();
        if (action == GLFW.GLFW_RELEASE) {
            if (key == VoiceKeys.RADIO) {
                boolean wasTalking = requested != null;
                requested = null;
                return wasTalking;
            }
            boolean wasHeld = selector.held();
            if (available(Minecraft.getInstance())) {
                refresh();
                var choice = selector.release(now);
                if (choice != null) VoiceHud.notice(VoiceHud.title(choice), now);
            } else cancel();
            return wasHeld;
        }
        if (action != GLFW.GLFW_PRESS || !available(Minecraft.getInstance())) return false;
        if (!key.getKeyModifier().isActive(key.getKeyConflictContext())) return false;
        // Respect other mods' chords (e.g. Alt+O) while still allowing PTT during sprint and sneak.
        if (key.getKeyModifier() == KeyModifier.NONE && modifiers != 0) {
            for (var binding : Minecraft.getInstance().options.keyMappings) {
                if (binding.getKeyModifier() != KeyModifier.NONE && binding.isActiveAndMatches(key.getKey()))
                    return false;
            }
        }
        refresh();
        if (selector.channels().isEmpty()) return false;
        if (key == VoiceKeys.SWITCH) return requested == null && selector.press(now);
        var voice = ClientManager.getPlayerStateManager();
        if (selector.held() || voice.isDisabled() || voice.isDisconnected() || VoiceIcons.ownMute()) return false;
        if (voice.isMuted()) {
            muteHint(now);
            return true;
        }
        requested = new RadioFrame(selector.selected(), VoiceIcons.view().session());
        return true;
    }

    private static void muteHint(long now) {
        VoiceHud.notice(Component.translatable("svovoice.muted", KeyEvents.KEY_MUTE.getTranslatedKeyMessage()), now);
    }

    @SubscribeEvent
    public static void keyboard(InputEvent.Key event) {
        int key = event.getKey(), scan = event.getScanCode();
        if (VoiceKeys.RADIO.matches(key, scan)) edge(VoiceKeys.RADIO, event.getAction(), event.getModifiers());
        else if (VoiceKeys.SWITCH.matches(key, scan)) edge(VoiceKeys.SWITCH, event.getAction(), event.getModifiers());
        else if (event.getAction() == GLFW.GLFW_PRESS && VoiceIcons.ready() && KeyEvents.KEY_PTT.matches(key, scan)
                && available(Minecraft.getInstance()) && ClientManager.getPlayerStateManager().isMuted())
            muteHint(Util.getMillis());
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Pre event) {
        for (KeyMapping key : new KeyMapping[]{VoiceKeys.RADIO, VoiceKeys.SWITCH}) {
            if (key.matchesMouse(event.getButton()) && edge(key, event.getAction(), event.getModifiers())) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (!selector.open(Util.getMillis()) || event.getScrollDeltaY() == 0) return;
        selector.scroll(event.getScrollDeltaY() < 0 ? 1 : -1);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void screen(ScreenEvent.Opening event) {
        if (event.getNewScreen() != null) cancel();
    }

    public static boolean steer(double dx, double dy) {
        if (!selector.open(Util.getMillis())) return false;
        var mc = Minecraft.getInstance();
        if (!available(mc)) { cancel(); return false; }
        double scale = mc.getWindow().getGuiScale();
        selector.move(dx / scale, dy / scale);
        return true;
    }

    @SubscribeEvent
    public static void backdrop(RenderGuiEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (selector.open(Util.getMillis()) && available(mc) && !mc.options.hideGui)
            RadioWheel.backdrop(event.getGuiGraphics(), event.getPartialTick().getGameTimeDeltaTicks());
    }

    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!available(mc) || mc.options.hideGui) return;
        long now = Util.getMillis();
        if (selector.open(now)) RadioWheel.render(event.getGuiGraphics(), selector);
        else VoiceHud.renderNotice(event.getGuiGraphics(), now);
    }
}
