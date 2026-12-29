package dev.sablespeedlimit.physics.mixin;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sablespeedlimit.physics.MassShiftGuard;
import dev.sablespeedlimit.physics.SablePhysics;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RapierPhysicsPipeline.class, remap = false)
abstract class RapierPhysicsPipelineMixin {
    @Inject(method = "teleport(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
            + "Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)V", at = @At("HEAD"),
            require = 1, allow = 1, remap = false)
    private void ssl$teleport(PhysicsPipelineBody body, Vector3dc position, Quaterniondc orientation, CallbackInfo ci) {
        if (body instanceof ServerSubLevel structure && !MassShiftGuard.consume(this, body)) {
            SablePhysics.teleport((PhysicsPipeline) (Object) this, structure);
        }
    }

    @Inject(method = "remove(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V", at = @At("HEAD"),
            require = 1, allow = 1, remap = false)
    private void ssl$remove(ServerSubLevel body, CallbackInfo ci) {
        SablePhysics.remove((PhysicsPipeline) (Object) this, body);
    }
}
