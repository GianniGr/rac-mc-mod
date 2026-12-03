package com.github.giannigr.racmc.loot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Class 13 rows on the dry landing slab, where the measured collision supports the idle pickup. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisLooseBolts {
    public static final List<Site> SITES = List.of(
            site(4, new Vec3(2.572479, 65, -4.877785)),
            site(5, new Vec3(-2.145405, 65, -4.043946)),
            site(6, new Vec3(.135037, 65, -3.609654)),
            site(11, new Vec3(.405117, 65, 4.032837)));

    private NovalisLooseBolts() {}

    public record Site(int row, Vec3 origin, UUID receipt) {
        Vec3 idlePosition() {
            return origin.add(0, .30, 0);
        }

        AABB idleClearance() {
            var idle = idlePosition();
            return new AABB(idle, idle).inflate(.52, .26, .52);
        }
    }

    private static Site site(int row, Vec3 origin) {
        return new Site(row, origin,
                UUID.nameUUIDFromBytes(("racmc:novalis/1/moby/" + row).getBytes(StandardCharsets.UTF_8)));
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(NovalisLevel.LEVEL)) return;
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null || level.players().isEmpty()) return;
        var ledger = Rac1BoltLedger.get(level);
        for (var site : SITES) {
            var id = site.receipt();
            if (ledger.rewarded(id)) continue;
            var idle = site.idlePosition();
            var clearance = site.idleClearance();
            if (!Rac1AuthoredObjects.clearOriginal(level, clearance)
                    || level.players().stream().anyMatch(player -> !player.isSpectator()
                            && player.getBoundingBox().intersects(clearance))
                    || !level.getEntitiesOfClass(Entity.class, clearance, entity -> !entity.isSpectator()).isEmpty()
                    || mesh.clip(idle, site.origin().add(0, -.05, 0))
                            .filter(hit -> hit.normal().y > .7).isEmpty()) continue;
            ledger.enrollLoose(id, level, idle);
        }
    }

    static boolean idleObstructed(ServerLevel level, Rac1BoltLedger.Pickup pickup) {
        if (!level.dimension().equals(NovalisLevel.LEVEL) || pickup.motion() == null
                || pickup.motion().phase() != Rac1BoltMotion.Phase.IDLE) return false;
        for (var site : SITES) {
            if (!site.receipt().equals(pickup.id())) continue;
            var idle = site.idlePosition();
            return pickup.motion().rest().equals(new Rac1BoltMotion.V(idle.x, idle.y, idle.z))
                    && !Rac1AuthoredObjects.clearOriginal(level, site.idleClearance());
        }
        return false;
    }
}
