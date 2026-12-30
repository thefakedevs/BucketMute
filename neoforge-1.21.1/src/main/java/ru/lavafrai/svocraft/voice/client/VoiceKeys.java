package ru.lavafrai.svocraft.voice.client;

import com.mojang.blaze3d.platform.InputConstants;
import de.maxhenkel.voicechat.voice.client.KeyEvents;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;
import ru.lavafrai.svocraft.voice.SvoVoice;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.CLIENT)
public final class VoiceKeys {
    static final KeyMapping RADIO = key("radio", GLFW.GLFW_KEY_V);
    static final KeyMapping SWITCH = key("channel", GLFW.GLFW_KEY_O);
    private static boolean checked;

    private VoiceKeys() {}

    private static KeyMapping key(String id, int code) {
        return new KeyMapping("key.svovoice." + id, KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, code, "key.categories.voicechat");
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(RADIO);
        event.register(SWITCH);
    }

    /** Existing profiles keep their saved V menu binding. Resolve only the old V/V collision. */
    static void migrateMenu() {
        var menu = KeyEvents.KEY_VOICE_CHAT;
        if (checked || menu == null) return;
        checked = true;
        var old = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_V);
        if (RADIO.getKeyModifier() == KeyModifier.NONE && menu.getKeyModifier() == KeyModifier.NONE
                && RADIO.getKey().equals(old) && menu.getKey().equals(old)) {
            menu.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F6));
            KeyMapping.resetMapping();
        }
    }
}
