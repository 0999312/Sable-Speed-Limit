package dev.sablespeedlimit.physics;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePostPhysicsTickEvent;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.sablespeedlimit.config.NeoForgeConfig;
import dev.sablespeedlimit.config.SpeedProfile;
import dev.sablespeedlimit.physics.SubstepHistory.Point;
import dev.sablespeedlimit.physics.SubstepHistory.Sample;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.IdentityHashMap;
import java.util.OptionalDouble;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Sable 2.0.7 可选桥。世界表和结构状态只由逻辑服线程持有，异线程只能触发停用。 */
public final class SablePhysics {
    private static final Logger LOGGER = LoggerFactory.getLogger(SablePhysics.class);
    private static final IdentityHashMap<ServerLevel, SablePhysics> WORLDS = new IdentityHashMap<>();
    private static final AtomicBoolean STOPPED = new AtomicBoolean();

    private final SubLevelPhysicsSystem system;
    private final PhysicsPipeline pipeline;
    private final String dimension;
    private final SubstepHistory<ServerSubLevel> history = new SubstepHistory<>();
    private Point expected = Point.A;
    private long lastErrorNanos;

    private SablePhysics(SubLevelPhysicsSystem system) {
        this.system = system;
        pipeline = system.getPipeline();
        dimension = system.getLevel().dimension().location().toString();
        if (pipeline.getClass() != RapierPhysicsPipeline.class) {
            LOGGER.warn("Speed limit disabled in {}: unsupported backend {}", dimension, pipeline.getClass().getName());
        } else {
            LOGGER.debug("Speed limit: dimension={} backend={} thread={}", dimension, pipeline.getClass().getName(),
                    Thread.currentThread().getName());
        }
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(SablePhysics::unload);
        NeoForge.EVENT_BUS.addListener(SablePhysics::stop);
        // 事件只提供 dt 诊断，不在此处操作刚体或推进子步号。
        NeoForge.EVENT_BUS.addListener(ForgeSablePrePhysicsTickEvent.class,
                e -> traceTime(e.getPhysicsSystem(), "Pre", e.getTimeStep()));
        NeoForge.EVENT_BUS.addListener(ForgeSablePostPhysicsTickEvent.class,
                e -> traceTime(e.getPhysicsSystem(), "Post", e.getTimeStep()));
    }

    private static void traceTime(SubLevelPhysicsSystem system, String event, double dt) {
        if (LOGGER.isTraceEnabled() && onServerThread(system.getLevel())) {
            SablePhysics world = WORLDS.get(system.getLevel());
            if (world != null && world.system == system) {
                LOGGER.trace("dimension={} step={} event={} dt={}", world.dimension, world.history.step(), event, dt);
            }
        }
    }

    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && onServerThread(level)) {
            WORLDS.remove(level);
        }
    }

    private static void stop(ServerStoppedEvent event) {
        if (event.getServer().isSameThread()) {
            WORLDS.keySet().removeIf(level -> level.getServer() == event.getServer());
            STOPPED.set(false);
        } else {
            disable("ServerStopped off the server thread");
        }
    }

    private static boolean onServerThread(ServerLevel level) {
        if (!level.getServer().isSameThread()) {
            disable("Sable callback off the server thread");
            return false;
        }
        return true;
    }

    private static void disable(String reason) {
        if (STOPPED.compareAndSet(false, true)) {
            LOGGER.error("Speed limit disabled for this server session: {} (thread={})", reason,
                    Thread.currentThread().getName());
        }
    }

    private static SablePhysics world(SubLevelPhysicsSystem system) {
        ServerLevel level = system.getLevel();
        SablePhysics current = WORLDS.get(level);
        if (current == null || current.system != system || current.pipeline != system.getPipeline()) {
            current = new SablePhysics(system);
            WORLDS.put(level, current);
        }
        return current;
    }

    public static void beforeActors(SubLevelPhysicsSystem system, ServerSubLevelContainer container) {
        checkpoint(system, container, Point.A);
    }

    public static void beforeIntegration(SubLevelPhysicsSystem system, ServerSubLevelContainer container) {
        checkpoint(system, container, Point.B);
    }

    public static void afterPost(SubLevelPhysicsSystem system, ServerSubLevelContainer container) {
        checkpoint(system, container, Point.C);
    }

    private static void checkpoint(SubLevelPhysicsSystem system, ServerSubLevelContainer container, Point point) {
        ServerLevel level = system.getLevel();
        if (!onServerThread(level) || STOPPED.get()) {
            return;
        }
        if (SubLevelPhysicsSystem.IN_PHYSICS_STEP || SubLevelContainer.getContainer(level) != container
                || container.physicsSystem() != system) {
            disable("Unsafe Sable step or mismatched container at " + point);
            return;
        }
        SablePhysics world = world(system);
        if (world.pipeline.getClass() != RapierPhysicsPipeline.class) {
            return;
        }
        if (point != world.expected) {
            disable("Invalid checkpoint order in " + world.dimension + ": expected " + world.expected + ", got " + point);
            return;
        }
        world.visit(container, point);
    }

    private void visit(ServerSubLevelContainer container, Point point) {
        if (point == Point.A) {
            history.begin(NeoForgeConfig.resolve(dimension));
        }
        var rule = history.rule();
        if (LOGGER.isTraceEnabled()) {
            LOGGER.trace("dimension={} step={} point={} generation={} enabled={}", dimension, history.step(),
                    point, rule.generation(), rule.enabled());
        }
        if (rule.enabled()) {
            SpeedProfile profile = rule.profile().orElseThrow();
            for (ServerSubLevel body : container.getAllSubLevels()) {
                if (body.isRemoved() || body.getLevel() != system.getLevel()) {
                    history.remove(body);
                    continue;
                }
                Sample sample = history.acquire(body);
                if (sample != null) {
                    correct(body, sample, point, profile);
                }
            }
        }
        if (point == Point.C) {
            history.end();
        }
        expected = switch (point) {
            case A -> Point.B;
            case B -> Point.C;
            case C -> Point.A;
        };
    }

    private void correct(ServerSubLevel body, Sample sample, Point point, SpeedProfile profile) {
        try {
            OptionalDouble baseline = sample.baseline(point, history.step());
            var access = new HandleAccess(body, sample, system.getPhysicsHandle(body));
            var result = VelocityCorrection.apply(access, profile, baseline);
            if (history.current(body, sample)) {
                sample.record(point, history.step(), result.actual());
            }
            if (LOGGER.isTraceEnabled()) {
                LOGGER.trace("dimension={} step={} point={} body={} baseline={} candidate={} target={} actual={} writes={}",
                        dimension, history.step(), point, body.getUniqueId(), baseline, result.candidate(),
                        result.target(), result.actual(), result.writes());
            }
        } catch (RuntimeException failure) {
            if (history.current(body, sample)) {
                history.skipUntilEnd(body);
            }
            long now = System.nanoTime();
            if (lastErrorNanos == 0 || now - lastErrorNanos >= TimeUnit.SECONDS.toNanos(5)) {
                lastErrorNanos = now;
                LOGGER.error("Speed correction failed: dimension={} step={} point={} body={}; skipping rest of step",
                        dimension, history.step(), point, body.getUniqueId(), failure);
            }
        }
    }

    private final class HandleAccess implements VelocityCorrection.Body {
        private final ServerSubLevel body;
        private final Sample sample;
        private final RigidBodyHandle handle;

        HandleAccess(ServerSubLevel body, Sample sample, RigidBodyHandle handle) {
            this.body = body;
            this.sample = sample;
            this.handle = handle;
        }

        @Override
        public boolean valid() {
            if (STOPPED.get() || SubLevelPhysicsSystem.IN_PHYSICS_STEP || !history.current(body, sample)
                    || handle == null || !handle.isValid() || body.getLevel() != system.getLevel()
                    || system.getPipeline() != pipeline) {
                return false;
            }
            MassData data = body.getMassTracker();
            if (data == null) {
                return false;
            }
            double mass = data.getMass();
            Vector3dc center = data.getCenterOfMass();
            return mass > 0 && Double.isFinite(mass) && center != null && center.isFinite();
        }

        @Override
        public void read(Vector3d dest) {
            handle.getLinearVelocity(dest);
        }

        @Override
        public void add(Vector3dc linear, Vector3dc angular) {
            handle.addLinearAndAngularVelocity(linear, angular);
        }
    }

    /** 传送可以早于第一步；只标记当前世界真实管线，不读写引擎。 */
    public static void teleport(PhysicsPipeline receiver, ServerSubLevel body) {
        ServerLevel level = body.getLevel();
        if (!onServerThread(level) || STOPPED.get() || body.isRemoved()) {
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        SubLevelPhysicsSystem system = container.physicsSystem();
        if (system != null && system.getLevel() == level && system.getPipeline() == receiver) {
            SablePhysics world = world(system);
            world.history.skipUntilEnd(body);
            if (LOGGER.isTraceEnabled()) {
                LOGGER.trace("dimension={} body={} exempt=teleport until next C", world.dimension, body.getUniqueId());
            }
        }
    }

    public static void remove(PhysicsPipeline receiver, ServerSubLevel body) {
        ServerLevel level = body.getLevel();
        if (onServerThread(level)) {
            SablePhysics world = WORLDS.get(level);
            if (world != null && world.pipeline == receiver) {
                world.history.remove(body);
            }
        }
    }
}
