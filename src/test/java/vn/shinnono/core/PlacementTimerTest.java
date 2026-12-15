package vn.shinnono.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PlacementTimerTest {
    @Test
    void allowsFirstPlacement() {
        assertTrue(new PlacementTimer().canPlace(1L));
    }

    @Test
    void respectsDelay() {
        PlacementTimer t = new PlacementTimer();
        t.markPlaced(1L, 2, 0);
        assertFalse(t.canPlace(2L));
        t.tick();
        assertFalse(t.canPlace(2L));
        t.tick();
        assertTrue(t.canPlace(2L));
    }

    @Test
    void preventsDuplicatesInWindowOnly() {
        PlacementTimer t = new PlacementTimer();
        t.markPlaced(5L, 0, 3);
        assertFalse(t.canPlace(5L));
        assertTrue(t.canPlace(6L));
        t.tick();
        t.tick();
        assertFalse(t.canPlace(5L));
        t.tick();
        assertTrue(t.canPlace(5L));
    }

    @Test
    void backoffGrowsAndIsCapped() {
        PlacementTimer t = new PlacementTimer();
        t.markFailed(1L);
        assertEquals(2, t.cooldown());
        for (int i = 0; i < 50; i++) t.markFailed(1L);
        assertEquals(PlacementTimer.MAX_BACKOFF, t.cooldown());
    }

    @Test
    void successResetsFailures() {
        PlacementTimer t = new PlacementTimer();
        t.markFailed(1L);
        t.markPlaced(1L, 0, 0);
        assertEquals(0, t.failures());
    }

    @Test
    void resetClearsState() {
        PlacementTimer t = new PlacementTimer();
        t.markPlaced(1L, 10, 10);
        t.reset();
        assertTrue(t.canPlace(1L));
    }
}
