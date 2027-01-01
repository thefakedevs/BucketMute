package ru.lavafrai.svocraft.voice.mixin;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Only inspect line count and timestamps. Leave chat position, mouse targets and wrapping to Minecraft. */
@Mixin(ChatComponent.class)
public interface ChatLayoutAccessor {
    @Accessor("trimmedMessages") List<GuiMessage.Line> svovoice$lines();
    @Invoker("getLineHeight") int svovoice$lineHeight();
    @Invoker("isChatHidden") boolean svovoice$hidden();
}
