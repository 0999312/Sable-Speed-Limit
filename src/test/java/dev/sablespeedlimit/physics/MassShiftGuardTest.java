package dev.sablespeedlimit.physics;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class MassShiftGuardTest {
    private final Object pipeline = new Object();
    private final Object body = new Object();

    @Test
    void onlyOneMatchingTeleportIsExcludedEvenInsideTheSameCall() {
        try (var ignored = new MassShiftGuard(pipeline, body)) {
            assertFalse(MassShiftGuard.consume(new Object(), body));
            assertFalse(MassShiftGuard.consume(pipeline, new Object()));
            assertTrue(MassShiftGuard.consume(pipeline, body));
            assertFalse(MassShiftGuard.consume(pipeline, body));
        }
        assertFalse(MassShiftGuard.consume(pipeline, body));
    }

    @Test
    void nestedScopeIsThreadLocalAndRestoresItsParentOnFailure() {
        try (var outer = new MassShiftGuard(pipeline, body)) {
            assertFalse(CompletableFuture.supplyAsync(() -> MassShiftGuard.consume(pipeline, body)).join());
            assertThrows(IllegalStateException.class, () -> {
                try (var inner = new MassShiftGuard(pipeline, new Object())) {
                    assertFalse(MassShiftGuard.consume(pipeline, body));
                    throw new IllegalStateException("simulated failed mass upload");
                }
            });
            assertTrue(MassShiftGuard.consume(pipeline, body));
        }
    }
}
