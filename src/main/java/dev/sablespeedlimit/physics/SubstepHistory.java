package dev.sablespeedlimit.physics;

import dev.sablespeedlimit.dimension.DimensionProfileResolver.Resolution;

import java.util.IdentityHashMap;
import java.util.OptionalDouble;

/** 每个物理系统独占一份；只在其逻辑服线程访问。不会保留句柄、向量或容器列表。 */
final class SubstepHistory<T> {
    enum Point { A, B, C }

    private final IdentityHashMap<T, Sample> samples = new IdentityHashMap<>();
    private long step;
    private Resolution rule;

    void begin(Resolution next) {
        if (rule != null && (next.generation() != rule.generation() || next.enabled() != rule.enabled())) {
            samples.values().removeIf(sample -> !sample.skip);
        }
        rule = next;
        step++;
    }

    long step() {
        return step;
    }

    Resolution rule() {
        return rule;
    }

    /** 传送和本步失效均立即作废旧样本，直到本系统 C 结束。 */
    void skipUntilEnd(T body) {
        samples.computeIfAbsent(body, key -> new Sample()).skip = true;
    }

    void remove(T body) {
        samples.remove(body);
    }

    Sample acquire(T body) {
        if (!rule.enabled()) {
            return null;
        }
        Sample sample = samples.computeIfAbsent(body, key -> new Sample());
        return sample.skip ? null : sample;
    }

    boolean current(T body, Sample sample) {
        return !sample.skip && samples.get(body) == sample;
    }

    /** 无论名单是否放行，均在 C 收尾；没参加本次 C 的结构不续接。 */
    void end() {
        samples.values().removeIf(sample -> sample.skip || sample.step != step || sample.point != Point.C);
    }

    static final class Sample {
        private long step;
        private Point point;
        private double speed;
        private boolean skip;

        OptionalDouble baseline(Point at, long currentStep) {
            boolean continuous = switch (at) {
                case A -> point == Point.C && step == currentStep - 1;
                case B -> point == Point.A && step == currentStep;
                case C -> false;
            };
            return continuous && !skip ? OptionalDouble.of(speed) : OptionalDouble.empty();
        }

        void record(Point at, long currentStep, double actualSpeed) {
            point = at;
            step = currentStep;
            speed = actualSpeed;
        }
    }
}
