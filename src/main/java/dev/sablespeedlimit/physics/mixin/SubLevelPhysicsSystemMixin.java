package dev.sablespeedlimit.physics.mixin;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.sablespeedlimit.physics.SablePhysics;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
abstract class SubLevelPhysicsSystemMixin {
    @Unique
    private static final String SSL_STEP =
            "tickPipelinePhysics(Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;)V";

    // A：循环体内第一次取列表，早于 actor 和质量更新。
    @Inject(method = SSL_STEP, require = 1, allow = 1, remap = false,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;getAllSubLevels()Ljava/util/List;"))
    private void ssl$beforeActors(ServerSubLevelContainer container, CallbackInfo ci) {
        SablePhysics.beforeActors((SubLevelPhysicsSystem) (Object) this, container);
    }

    // B：全部队列提交之后、置 IN_PHYSICS_STEP=true 之前。
    @Inject(method = SSL_STEP, require = 1, allow = 1, remap = false,
            at = @At(value = "FIELD", opcode = Opcodes.PUTSTATIC, ordinal = 0, remap = false,
                    target = "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;IN_PHYSICS_STEP:Z"))
    private void ssl$beforeIntegration(ServerSubLevelContainer container, CallbackInfo ci) {
        SablePhysics.beforeIntegration((SubLevelPhysicsSystem) (Object) this, container);
    }

    // C：同步分发完整个 Post 之后，非每刻一次的方法尾。
    @Inject(method = SSL_STEP, require = 1, allow = 1, remap = false,
            at = @At(value = "INVOKE", shift = At.Shift.AFTER, remap = false,
                    target = "Ldev/ryanhcode/sable/platform/SableEventPublishPlatform;postPhysicsTick("
                            + "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;D)V"))
    private void ssl$afterPost(ServerSubLevelContainer container, CallbackInfo ci) {
        SablePhysics.afterPost((SubLevelPhysicsSystem) (Object) this, container);
    }
}
