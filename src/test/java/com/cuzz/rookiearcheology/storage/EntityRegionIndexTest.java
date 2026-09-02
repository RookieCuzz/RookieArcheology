package com.cuzz.rookiearcheology.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.io.IOException;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

final class EntityRegionIndexTest {
    @TempDir Path temp;
    @Test void readsOnlyAllocatedEntityChunksIncludingNegativeRegions() throws Exception {
        Path entities = Files.createDirectories(temp.resolve("DIM-1/entities"));
        ByteBuffer header = ByteBuffer.allocate(8192);
        header.putInt(0, (2 << 8) | 1);
        header.putInt(1023 * 4, (3 << 8) | 1);
        Files.write(entities.resolve("r.-2.3.mca"), header.array());
        Files.createDirectories(temp.resolve("region"));
        Files.write(temp.resolve("region/r.9.9.mca"), header.array());
        assertEquals(Set.of(new EntityRegionIndex.ChunkPosition(-64,96), new EntityRegionIndex.ChunkPosition(-33,127)), EntityRegionIndex.scan(temp));
    }
    @Test void emptyEntityHeadersNeverRequestNewChunks() throws Exception {
        Files.createDirectories(temp.resolve("entities"));
        Files.write(temp.resolve("entities/r.0.0.mca"), new byte[8192]);
        assertTrue(EntityRegionIndex.scan(temp).isEmpty());
    }
    @Test void truncatedHeadersFailWithoutWritingRegionData() throws Exception {
        Path file = Files.createDirectories(temp.resolve("entities")).resolve("r.0.0.mca");
        byte[] original = new byte[]{1,2,3};
        Files.write(file, original);
        assertThrows(IOException.class, () -> EntityRegionIndex.scan(temp));
        assertArrayEquals(original, Files.readAllBytes(file));
    }
}
