package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Separate new-world proof; the selected native/original collision identity is never changed. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCrankWorld {
    private static final String FILE = "racmc_novalis_cranks";
    private static final String RECORD = "racmc-novalis-cranks-v1\n";
    private static final Set<MinecraftServer> ACTIVE =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private NovalisCrankWorld() {}

    public static boolean active(MinecraftServer server) {
        return ACTIVE.contains(server);
    }

    /** Called under the world storage lock and before any Novalis chunk generation. */
    public static void launch(MinecraftServer server, Path world, boolean fresh) throws IOException {
        if (eligible(world, fresh)) ACTIVE.add(server);
    }

    static boolean eligible(Path world, boolean fresh) throws IOException {
        Path marker = world.resolve(FILE);
        if (!Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) {
            return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.size(marker) == RECORD.length()
                    && Files.readString(marker, StandardCharsets.US_ASCII).equals(RECORD);
        }
        if (!fresh) return false;
        Path staged = Files.createTempFile(world, FILE, ".tmp");
        try {
            try (var channel = FileChannel.open(staged, StandardOpenOption.WRITE)) {
                var bytes = StandardCharsets.US_ASCII.encode(RECORD);
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(staged, marker, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        ACTIVE.remove(event.getServer());
    }
}
