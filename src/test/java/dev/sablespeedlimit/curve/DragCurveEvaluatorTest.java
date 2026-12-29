package dev.sablespeedlimit.curve;

import dev.sablespeedlimit.config.SpeedProfile;
import dev.sablespeedlimit.config.SpeedProfile.Segment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static dev.sablespeedlimit.config.SpeedProfile.DEFAULT;
import static dev.sablespeedlimit.curve.DragCurveEvaluator.*;
import static org.junit.jupiter.api.Assertions.*;

class DragCurveEvaluatorTest {
    @ParameterizedTest
    @CsvSource({"0,0", "64,0", "128,0", "234,0.30", "340,0.60",
            "341,0.55", "342.5,0.475", "344,0.40", "345,0.35",
            "684.5,0.675", "1024,1", "1500,1"})
    void interpolatesDefaultCurveIncludingSonicDip(double speed, double expected) {
        assertEquals(expected, resistance(DEFAULT, speed), 1e-14);
    }

    @Test
    void knotsAreExactAndContinuousFromBothSides() {
        for (Segment point : DEFAULT.segments()) {
            double s = point.speed();
            double r = point.resistancePercent() / 100;
            assertEquals(r, resistance(DEFAULT, s));
            assertEquals(r, resistance(DEFAULT, Math.nextDown(s)), 1e-14);
            assertEquals(r, resistance(DEFAULT, Math.nextUp(s)), 1e-14);
        }
    }

    @ParameterizedTest
    @CsvSource({"0,0,0", "0,340,340", "340,340,340", "340,320,320", "340,350,344",
            "345,1400,1024", "1024,1044,1024", "1500,1100,1024", "1500,950,950"})
    void cancelsOnlyPositiveNetGainThenCaps(double start, double candidate, double expected) {
        assertEquals(expected, targetSpeed(DEFAULT, start, candidate), 1e-12);
        assertEquals(candidate - expected, deceleration(DEFAULT, start, candidate), 1e-12);
    }

    @Test
    void eachWindowUsesItsOwnStartingSpeedEvenWhenCrossingKnots() {
        double first = targetSpeed(DEFAULT, 340, 345);
        assertEquals(342, first);
        assertEquals(344.5, targetSpeed(DEFAULT, first, first + 5));
    }

    @Test
    void singleSegmentStartsAtOriginAndExtendsItsLastPercentage() {
        var ramp = new SpeedProfile(List.of(new Segment(200, 0.6)));
        assertEquals(0.003, resistance(ramp, 100), 1e-15);
        assertEquals(0.006, resistance(ramp, 201), 1e-15);
        assertEquals(199.7, targetSpeed(ramp, 100, 200), 1e-12);
        var zero = new SpeedProfile(List.of(new Segment(200, 0)));
        assertEquals(200, targetSpeed(zero, 50, 900));
    }

    @Test
    void fullResistancePreservesBaselineEvenForExtremeGainsAndCanDropAgain() {
        var profile = new SpeedProfile(List.of(new Segment(10, 100), new Segment(20, 0)));
        assertEquals(10, targetSpeed(profile, 10, Double.MAX_VALUE));
        assertEquals(17.5, targetSpeed(profile, 15, 20));
        assertEquals(1024, targetSpeed(DEFAULT, 345, Double.MAX_VALUE));
        assertEquals(1e-6, targetSpeed(new SpeedProfile(List.of(new Segment(1e-6, 0))), 0, 340));
    }

    @Test
    void noWindowReversesOrIntroducesSpeedAndSoftLossNeverExceedsGain() {
        var profile = new SpeedProfile(List.of(new Segment(1, 100), new Segment(20, 35), new Segment(90, 60)));
        double[] speeds = {0, Double.MIN_VALUE, 0.5, 1, 20, 75, 90, Math.nextUp(90.0), Float.MAX_VALUE, Double.MAX_VALUE};
        for (double start : speeds) {
            for (double candidate : speeds) {
                double target = targetSpeed(profile, start, candidate);
                double loss = deceleration(profile, start, candidate);
                assertTrue(target >= 0 && target <= Math.min(candidate, profile.hardLimit()));
                assertTrue(loss >= 0 && loss <= candidate);
                if (candidate <= profile.hardLimit()) {
                    assertTrue(target >= Math.min(candidate, start));
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsInvalidSamplesInsteadOfInventingAStop(double invalid) {
        assertThrows(IllegalArgumentException.class, () -> resistance(DEFAULT, invalid));
        assertThrows(IllegalArgumentException.class, () -> targetSpeed(DEFAULT, invalid, 100));
        assertThrows(IllegalArgumentException.class, () -> deceleration(DEFAULT, 100, invalid));
    }
}
