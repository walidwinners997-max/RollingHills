package com.lembanss.rollinghills.mixin;

import com.lembanss.rollinghills.RollingHillsClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow protected abstract void setPos(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow public abstract Vec3d getPos();
    @Shadow public abstract float getYaw();
    @Shadow public abstract float getPitch();

    @Inject(method = "update", at = @At("TAIL"))
    private void rollinghills$applySlopeCamera(BlockView area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (focusedEntity == null) return;
        float yOffset = RollingHillsClient.getSmoothCameraYOffset();
        float pitchOffset = RollingHillsClient.getSmoothCameraPitchOffset();
        if (Math.abs(yOffset) > 0.001f) {
            Vec3d p = this.getPos();
            this.setPos(p.x, p.y + yOffset, p.z);
        }
        if (Math.abs(pitchOffset) > 0.01f) {
            this.setRotation(this.getYaw(), this.getPitch() + pitchOffset);
        }
    }
}
