package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.config.VolumeConfigBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.lavafrai.svocraft.voice.Channel;

@Mixin(value = VolumeConfigBase.class, remap = false)
abstract class TeamVolumeDefaultMixin {
    @Shadow
    public abstract double getVolume(Object key, double defaultVolume);

    @Inject(method = "getVolume(Ljava/lang/Object;)D", at = @At("HEAD"), cancellable = true)
    private void svovoice$defaultTeamGain(Object key, CallbackInfoReturnable<Double> result) {
        // Category keys are strings. Individual player volumes use UUID keys.
        if (Channel.TEAM.id.equals(key) || Channel.SQUAD.id.equals(key)) {
            result.setReturnValue(getVolume(key, 0.4));
        }
    }
}
