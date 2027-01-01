package ru.lavafrai.svocraft.voice.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.lavafrai.svocraft.voice.client.RadioInput;

@Mixin(MouseHandler.class)
abstract class WheelMouseMixin {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    // Vanilla clears both deltas after turnPlayer. No GLFW cursor mode or window focus changes.
    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void svovoice$steer(double delta, CallbackInfo ci) {
        if (RadioInput.steer(accumulatedDX, accumulatedDY)) ci.cancel();
    }
}
