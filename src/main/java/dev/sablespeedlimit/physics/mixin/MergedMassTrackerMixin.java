package dev.sablespeedlimit.physics.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.mass.MergedMassTracker;
import dev.sablespeedlimit.physics.MassShiftGuard;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = MergedMassTracker.class, remap = false)
abstract class MergedMassTrackerMixin {
    @WrapOperation(method = "uploadData()V", require = 1, allow = 1, remap = false,
            at = @At(value = "INVOKE", remap = false,
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;teleport("
                            + "Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;"
                            + "Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)V"))
    private void ssl$shiftCenter(PhysicsPipeline receiver, PhysicsPipelineBody body, Vector3dc position,
                                 Quaterniondc orientation, Operation<Void> original) {
        try (MassShiftGuard ignored = new MassShiftGuard(receiver, body)) {
            original.call(receiver, body, position, orientation);
        }
    }
}
