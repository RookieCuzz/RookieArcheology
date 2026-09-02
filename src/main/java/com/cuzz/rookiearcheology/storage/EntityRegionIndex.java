package com.cuzz.rookiearcheology.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Read only the Anvil location headers; never rewrite region data or invent ungenerated chunks. */
public final class EntityRegionIndex {
    private EntityRegionIndex() { }
    public record ChunkPosition(int x, int z) { }
    private static final Pattern NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    public static Set<ChunkPosition> scan(Path worldFolder) throws IOException {
        Set<ChunkPosition> chunks = new LinkedHashSet<>();
        Path root = worldFolder.toRealPath();
        try (Stream<Path> paths = Files.walk(root, 4)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                if (!path.getParent().getFileName().toString().equals("entities")) continue;
                var match = NAME.matcher(path.getFileName().toString());
                if (!match.matches()) continue;
                if (!path.toRealPath().startsWith(root)) throw new IOException("Entity region outside world: " + path);
                int rx = Integer.parseInt(match.group(1)), rz = Integer.parseInt(match.group(2));
                ByteBuffer header = ByteBuffer.allocate(4096);
                try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
                    while (header.hasRemaining()) if (channel.read(header) < 0) throw new IOException("Truncated region header: " + path);
                }
                header.flip();
                for (int i = 0; i < 1024; i++) {
                    int location = header.getInt();
                    if ((location >>> 8) >= 2 && (location & 255) > 0)
                        chunks.add(new ChunkPosition(Math.addExact(Math.multiplyExact(rx, 32), i & 31),
                                Math.addExact(Math.multiplyExact(rz, 32), i >> 5)));
                }
            }
        }
        return chunks;
    }
}
