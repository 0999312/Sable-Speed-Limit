package dev.sablespeedlimit.physics;

import dev.sablespeedlimit.config.SpeedProfile;
import dev.sablespeedlimit.dimension.DimensionProfileResolver.Resolution;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static dev.sablespeedlimit.physics.SubstepHistory.Point.*;
import static org.junit.jupiter.api.Assertions.*;

class SubstepHistoryTest {
    private record Body(int id) {}

    private static final Resolution ON = new Resolution(1, Optional.of(SpeedProfile.DEFAULT));
    private final SubstepHistory<Body> history = new SubstepHistory<>();
    private final Body body = new Body(1);

    @Test
    void onlyAdjacentCToAAndAToBHaveSoftBaselines() {
        history.begin(ON);
        var sample = history.acquire(body);
        assertTrue(sample.baseline(A, history.step()).isEmpty());
        sample.record(A, history.step(), 340);
        assertEquals(340, sample.baseline(B, history.step()).orElseThrow());
        sample.record(B, history.step(), 344);
        assertTrue(sample.baseline(C, history.step()).isEmpty());
        sample.record(C, history.step(), 343.5);
        history.end();
        history.begin(ON);
        assertEquals(343.5, history.acquire(body).baseline(A, history.step()).orElseThrow());
        assertTrue(history.acquire(new Body(2)).baseline(B, history.step()).isEmpty());
        history.end();
        history.begin(ON);
        assertTrue(history.acquire(body).baseline(A, history.step()).isEmpty());
    }

    @Test
    void betweenStepsTeleportSkipsOneFullStepThenRestartsAtHardOnly() {
        history.begin(ON);
        history.acquire(body).record(C, history.step(), 340);
        history.end();
        history.skipUntilEnd(body);
        history.skipUntilEnd(body);
        history.begin(ON);
        assertNull(history.acquire(body));
        history.end();
        history.begin(ON);
        var restored = history.acquire(body);
        assertTrue(restored.baseline(A, history.step()).isEmpty());
        restored.record(A, history.step(), 1024);
        assertEquals(1024, restored.baseline(B, history.step()).orElseThrow());
    }

    @Test
    void midStepSignalInvalidatesCurrentAccessAndRenewsOnlyOnANewSignal() {
        history.begin(ON);
        var sample = history.acquire(body);
        sample.record(A, history.step(), 340);
        history.skipUntilEnd(body);
        assertFalse(history.current(body, sample));
        assertNull(history.acquire(body));
        history.end();
        history.skipUntilEnd(body);
        history.begin(ON);
        assertNull(history.acquire(body));
        history.end();
        history.begin(ON);
        assertNotNull(history.acquire(body));
    }

    @Test
    void generationsInvalidateOnlySpeedAndDisabledStepsStillConsumeSignals() {
        Body other = new Body(2);
        history.begin(ON);
        history.acquire(body).record(C, history.step(), 340);
        history.end();
        history.skipUntilEnd(other);
        history.begin(new Resolution(2, ON.profile()));
        assertTrue(history.acquire(body).baseline(A, history.step()).isEmpty());
        assertNull(history.acquire(other));
        history.end();
        history.skipUntilEnd(body);
        history.begin(new Resolution(3, Optional.empty()));
        assertNull(history.acquire(other));
        history.end();
        history.begin(new Resolution(4, ON.profile()));
        assertNotNull(history.acquire(body));
    }

    @Test
    void identityRemovalAndOtherWorldCannotResurrectOrExpireSamples() {
        var otherWorld = new SubstepHistory<Body>();
        history.begin(ON);
        history.skipUntilEnd(body);
        otherWorld.begin(ON);
        assertNotNull(otherWorld.acquire(body));
        otherWorld.end();
        assertNull(history.acquire(body));
        assertNotNull(history.acquire(new Body(body.id())));
        history.remove(body);
        var old = history.acquire(body);
        old.record(A, history.step(), 340);
        history.remove(body);
        assertFalse(history.current(body, old));
        assertTrue(history.acquire(body).baseline(B, history.step()).isEmpty());
    }
}
