package com.cuzz.rookiearcheology.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CooldownServiceTest {
    @Test
    void blocksRepeatedAcquisitionUntilForgotten() {
        CooldownService cooldowns = new CooldownService();
        UUID furnitureId = UUID.randomUUID();

        assertTrue(cooldowns.acquire(furnitureId, 10));
        assertFalse(cooldowns.acquire(furnitureId, 10));
        assertTrue(cooldowns.remainingTicks(furnitureId) > 0);

        cooldowns.forget(furnitureId);
        assertEquals(0, cooldowns.remainingTicks(furnitureId));
        assertTrue(cooldowns.acquire(furnitureId, 10));
    }

    @Test
    void zeroTickCooldownNeverBlocks() {
        CooldownService cooldowns = new CooldownService();
        UUID furnitureId = UUID.randomUUID();

        assertTrue(cooldowns.acquire(furnitureId, 0));
        assertTrue(cooldowns.acquire(furnitureId, 0));
        assertEquals(0, cooldowns.remainingTicks(furnitureId));
    }
}
