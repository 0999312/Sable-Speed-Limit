package dev.sablespeedlimit.physics;

import dev.sablespeedlimit.config.SpeedProfile;
import dev.sablespeedlimit.curve.DragCurveEvaluator;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.OptionalDouble;

/** 同一个同步回调内的读、加法写入与双向验收。不缓存引擎句柄。 */
final class VelocityCorrection {
    interface Body {
        boolean valid();
        void read(Vector3d dest);
        void add(Vector3dc linear, Vector3dc angular);
    }

    record Result(double candidate, double target, double actual, int writes) {}

    private VelocityCorrection() {}

    static Result apply(Body body, SpeedProfile profile, OptionalDouble baseline) {
        Vector3d velocity = new Vector3d();
        double candidate = read(body, velocity);
        double limit = profile.hardLimit();
        double target = baseline.isPresent()
                ? DragCurveEvaluator.targetSpeed(profile, baseline.getAsDouble(), candidate)
                : Math.min(candidate, limit);
        if (candidate == 0 || target == candidate
                || (baseline.isEmpty() && candidate - limit <= epsilon(limit))) {
            return new Result(candidate, target, candidate, 0);
        }

        // 回读会覆盖 velocity。单精度相消可能把它清零，第二次仍对原目标做差。
        Vector3d desired = new Vector3d(velocity).mul(target / candidate);
        Vector3d delta = new Vector3d();
        Vector3d zeroAngular = new Vector3d();
        for (int writes = 1; writes <= 2; writes++) {
            desired.sub(velocity, delta);
            requireFinite(delta);
            requireValid(body);
            body.add(delta, zeroAngular);
            double actual = read(body, velocity);
            double error = velocity.distance(desired);
            if (error <= epsilon(target) && actual <= limit + epsilon(limit)) {
                return new Result(candidate, target, actual, writes);
            }
        }
        throw new IllegalStateException("Velocity readback outside 4 ulp32 after two writes: target="
                + desired + ", read=" + velocity + ", limit=" + limit);
    }

    private static double read(Body body, Vector3d dest) {
        requireValid(body);
        body.read(dest);
        requireFinite(dest);
        return dest.length();
    }

    private static void requireValid(Body body) {
        if (!body.valid()) {
            throw new IllegalStateException("Body invalidated during speed correction");
        }
    }

    private static void requireFinite(Vector3dc vector) {
        // Rapier 分量最终转成 f32；该范围内三个分量的平方和在 double 中也不会溢出。
        if (!Float.isFinite((float) vector.x()) || !Float.isFinite((float) vector.y())
                || !Float.isFinite((float) vector.z())) {
            throw new IllegalStateException("Non-finite Rapier vector: " + vector);
        }
    }

    private static double epsilon(double speed) {
        return 4.0 * Math.ulp((float) speed);
    }
}
