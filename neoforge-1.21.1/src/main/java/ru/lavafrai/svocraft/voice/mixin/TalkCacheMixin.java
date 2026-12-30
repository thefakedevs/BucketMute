package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.voice.client.TalkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.client.VoiceHud;

import java.util.UUID;

@Mixin(value = TalkCache.class, remap = false)
abstract class TalkCacheMixin {
    // At playback time SVC still has both the sender and the volume category. No PCM is retained.
    @Inject(method = "updateLevel", at = @At("TAIL"))
    private void svovoice$hear(UUID sender, String category, boolean whisper, short[] samples, CallbackInfo ci) {
        if (samples.length > 0) VoiceHud.heard(sender, category);
    }
}
