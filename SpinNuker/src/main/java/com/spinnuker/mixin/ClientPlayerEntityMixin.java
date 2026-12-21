package com.spinnuker.mixin;

import com.spinnuker.SpinNuker;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Сервер и другие игроки видят поворот к блоку, а твоя камера остаётся на месте. */
@Mixin(ClientPlayerEntity.class)
public class ClientPlayerEntityMixin {
    @Unique private float spinnuker$yaw;
    @Unique private float spinnuker$pitch;
    @Unique private boolean spinnuker$swapped;

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void spinnuker$before(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        spinnuker$swapped = SpinNuker.isRotating();
        if (!spinnuker$swapped) return;
        spinnuker$yaw = self.getYaw();
        spinnuker$pitch = self.getPitch();
        self.setYaw(SpinNuker.serverYaw);
        self.setPitch(SpinNuker.serverPitch);
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void spinnuker$after(CallbackInfo ci) {
        if (!spinnuker$swapped) return;
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        self.setYaw(spinnuker$yaw);
        self.setPitch(spinnuker$pitch);
    }
}
