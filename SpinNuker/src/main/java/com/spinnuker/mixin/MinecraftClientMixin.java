package com.spinnuker.mixin;

import com.spinnuker.SpinNuker;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Без этого игра каждый тик сбрасывает копание, если не зажата кнопка мыши. */
@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void spinnuker$keepBreaking(boolean breaking, CallbackInfo ci) {
        if (SpinNuker.isBreaking()) ci.cancel();
    }
}
