package dev.sablespeedlimit.physics;

import dev.sablespeedlimit.config.SpeedProfile;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.OptionalDouble;

import static dev.sablespeedlimit.config.SpeedProfile.DEFAULT;
import static dev.sablespeedlimit.physics.VelocityCorrection.apply;
import static org.junit.jupiter.api.Assertions.*;

class VelocityCorrectionTest {
    private static final SpeedProfile TINY = new SpeedProfile(List.of(new SpeedProfile.Segment(1e-6, 0)));

    /** 仅模拟 f32 逐分量加法；不替代 Rapier 或测试实际 Mixin 注入。 */
    private static class FloatBody implements VelocityCorrection.Body {
        final Vector3d speed;
        int writes;
        int reads;

        FloatBody(double x, double y, double z) {
            speed = new Vector3d(x, y, z);
        }

        @Override
        public boolean valid() {
            return true;
        }

        @Override
        public void read(Vector3d dest) {
            reads++;
            dest.set(speed);
        }

        @Override
        public void add(Vector3dc delta, Vector3dc angular) {
            assertTrue(delta.isFinite());
            assertEquals(0, angular.length());
            speed.set((float) speed.x + (float) delta.x(), (float) speed.y + (float) delta.y(),
                    (float) speed.z + (float) delta.z());
            writes++;
        }
    }

    @Test
    void scalesTheCandidateDirectionIncludingVerticalAndReversedComponents() {
        FloatBody body = new FloatBody(-210, 280, 0);
        var result = apply(body, DEFAULT, OptionalDouble.of(340));
        assertEquals(350, result.candidate());
        assertEquals(344, result.target());
        assertEquals(-206.4, body.speed.x, 1e-4);
        assertEquals(275.2, body.speed.y, 1e-4);
        assertEquals(body.speed.length(), result.actual());
        assertEquals(1, body.writes);
    }

    @Test
    void neverWakesStationaryTurningOrBrakingBodies() {
        for (double y : new double[]{0, -340, 320}) {
            var body = new FloatBody(0, y, 0);
            apply(body, DEFAULT, OptionalDouble.of(340));
            assertEquals(y, body.speed.y);
            assertEquals(0, body.writes);
        }
    }

    @Test
    void withoutBaselineAppliesOnlyTheIndependentHardCap() {
        var body = new FloatBody(0, 0, -1100);
        assertEquals(1024, apply(body, DEFAULT, OptionalDouble.empty()).actual());
        assertEquals(-1024, body.speed.z);
        body.speed.z = 700;
        assertEquals(0, apply(body, DEFAULT, OptionalDouble.empty()).writes());
    }

    @Test
    void f32CancellationToZeroGetsOneResidualAgainstTheOriginalVector() {
        var body = new FloatBody(-340, 0, 0);
        var result = apply(body, TINY, OptionalDouble.empty());
        assertEquals(2, body.writes);
        assertEquals(3, body.reads);
        assertEquals(-1e-6, body.speed.x, 4.0 * Math.ulp(1e-6f));
        assertEquals(-body.speed.x, result.actual());
    }

    @Test
    void aWrongDirectionFailsEvenAtTheRightSpeedAndNeverLoops() {
        var body = new FloatBody(340, 0, 0) {
            @Override
            public void add(Vector3dc delta, Vector3dc angular) {
                writes++;
                speed.set(0, 1e-6, 0);
            }
        };
        assertThrows(IllegalStateException.class, () -> apply(body, TINY, OptionalDouble.empty()));
        assertEquals(2, body.writes);
    }

    @Test
    void invalidationDuringReadbackPreventsTheResidualWrite() {
        var body = new FloatBody(340, 0, 0) {
            @Override
            public boolean valid() {
                return reads < 2;
            }
        };
        assertThrows(IllegalStateException.class, () -> apply(body, TINY, OptionalDouble.empty()));
        assertEquals(1, body.writes);
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE})
    void badInputsNeverReachTheWriter(double value) {
        var body = new FloatBody(value, 0, 0);
        assertThrows(IllegalStateException.class, () -> apply(body, DEFAULT, OptionalDouble.empty()));
        assertEquals(0, body.writes);
    }

    @Test
    void badReadbackAbortsRatherThanPropagatingNonFiniteValues() {
        var body = new FloatBody(1200, 0, 0) {
            @Override
            public void add(Vector3dc delta, Vector3dc angular) {
                writes++;
                speed.x = Double.NaN;
            }
        };
        assertThrows(IllegalStateException.class, () -> apply(body, DEFAULT, OptionalDouble.empty()));
        assertEquals(1, body.writes);
    }
}
