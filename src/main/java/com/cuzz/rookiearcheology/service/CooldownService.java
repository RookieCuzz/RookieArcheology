package com.cuzz.rookiearcheology.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class CooldownService {
    private static final long NANOS_PER_TICK = 50_000_000L;
    private final Map<UUID, Long> deadlines = new HashMap<>();

    public boolean acquire(UUID key, long cooldownTicks) {
        long now = System.nanoTime();
        long deadline = deadlines.getOrDefault(key, 0L);
        if (now < deadline) {
            return false;
        }
        if (cooldownTicks <= 0L) {
            deadlines.remove(key);
        } else {
            deadlines.put(key, now + cooldownTicks * NANOS_PER_TICK);
        }
        return true;
    }

    public long remainingTicks(UUID key) {
        long remaining = deadlines.getOrDefault(key, 0L) - System.nanoTime();
        if (remaining <= 0L) {
            deadlines.remove(key);
            return 0L;
        }
        return Math.max(1L, (remaining + NANOS_PER_TICK - 1L) / NANOS_PER_TICK);
    }

    public void forget(UUID key) {
        deadlines.remove(key);
    }

    public void clear() {
        deadlines.clear();
    }
}
