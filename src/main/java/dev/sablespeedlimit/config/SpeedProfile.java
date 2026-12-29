package dev.sablespeedlimit.config;

import java.util.ArrayList;
import java.util.List;

/** 不含隐式原点；百分数保持 0～100，供曲线层插值。 */
public record SpeedProfile(List<Segment> segments) {
    public static final int MAX_SEGMENTS = 4;
    public static final SpeedProfile DEFAULT = new SpeedProfile(List.of(
            new Segment(128, 0), new Segment(340, 60),
            new Segment(345, 35), new Segment(1024, 100)));

    public record Segment(double speed, double resistancePercent) {}

    public SpeedProfile {
        segments = List.copyOf(segments);
        if (segments.isEmpty() || segments.size() > MAX_SEGMENTS) {
            throw new IllegalArgumentException("segments: expected 1-4 pairs");
        }
        float previous = 0;
        for (int i = 0; i < segments.size(); i++) {
            Segment point = segments.get(i);
            double speed = point.speed();
            // 即使 double 可区分，Rapier 的单精度也不能把相邻速度压成同一点。
            float engineSpeed = (float) speed;
            if (!Float.isFinite(engineSpeed) || engineSpeed <= previous) {
                throw new IllegalArgumentException("segments[" + i + "][0]: expected a positive, finite,"
                        + " strictly increasing speed (including float precision), got " + speed);
            }
            double percent = point.resistancePercent();
            if (!Double.isFinite(percent) || percent < 0 || percent > 100) {
                throw new IllegalArgumentException("segments[" + i + "][1]: expected 0-100, got " + percent);
            }
            previous = engineSpeed;
        }
    }

    public double hardLimit() {
        return segments.getLast().speed();
    }

    /** NightConfig 可在同一张表中返回不同的 Number 子类型。 */
    static SpeedProfile fromRows(Object value) {
        if (!(value instanceof List<?> rows) || rows.size() > MAX_SEGMENTS) {
            throw new IllegalArgumentException("segments: expected 1-4 pairs");
        }
        List<Segment> points = new ArrayList<>(rows.size());
        for (Object row : rows) {
            if (!(row instanceof List<?> pair) || pair.size() != 2
                    || !(pair.get(0) instanceof Number speed) || !(pair.get(1) instanceof Number percent)) {
                throw new IllegalArgumentException("segments[" + points.size() + "]: expected two numbers");
            }
            points.add(new Segment(speed.doubleValue(), percent.doubleValue()));
        }
        return new SpeedProfile(points);
    }
}
