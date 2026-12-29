package dev.sablespeedlimit.curve;

import dev.sablespeedlimit.config.SpeedProfile;

/** 纯标量运算：速率单位为格/模拟秒。非法读数不能当作零速参与结算。 */
public final class DragCurveEvaluator {
    private DragCurveEvaluator() {}

    /** 入口速率处的抵消比例（0～1）。最后一段之后保持末点比例，允许负斜率。 */
    public static double resistance(SpeedProfile profile, double speed) {
        requireSpeed(speed);
        double leftSpeed = 0;
        double leftPercent = 0;
        for (SpeedProfile.Segment point : profile.segments()) {
            if (speed == point.speed()) {
                return point.resistancePercent() / 100;
            }
            if (speed < point.speed()) {
                double t = (speed - leftSpeed) / (point.speed() - leftSpeed);
                double percent = leftPercent + t * (point.resistancePercent() - leftPercent);
                return Math.clamp(percent / 100, 0.0, 1.0);
            }
            leftSpeed = point.speed();
            leftPercent = point.resistancePercent();
        }
        return leftPercent / 100;
    }

    /** 只抵消本窗口的正净增速；独立硬顶不受软减速预算限制。 */
    public static double targetSpeed(SpeedProfile profile, double start, double candidate) {
        requireSpeed(start);
        requireSpeed(candidate);
        double ceiling = Math.min(candidate, profile.hardLimit());
        if (ceiling <= start) {
            return ceiling;
        }
        double ratio = resistance(profile, start);
        if (ratio == 0) {
            return ceiling;
        }
        // 保留存量再加剩余增量，避免极大候选值减去近等大的减速量而丢失基线。
        double soft = start + (1 - ratio) * (candidate - start);
        return Math.min(ceiling, soft);
    }

    /** 本窗口合计减速量（含硬顶），始终在 [0, candidate]。不要再乘 dt 或质量。 */
    public static double deceleration(SpeedProfile profile, double start, double candidate) {
        return candidate - targetSpeed(profile, start, candidate);
    }

    private static void requireSpeed(double speed) {
        if (!Double.isFinite(speed) || speed < 0) {
            throw new IllegalArgumentException("Expected a finite non-negative speed: " + speed);
        }
    }
}
