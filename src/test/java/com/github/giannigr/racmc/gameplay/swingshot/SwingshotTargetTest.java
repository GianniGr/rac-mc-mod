package com.github.giannigr.racmc.gameplay.swingshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SwingshotTargetTest {
    @Test
    void snapshotKeepsAnImmutablePositionAndNativeClassNumbers() {
        var mutable = new BlockPos.MutableBlockPos(-16, 95, 31);
        var dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.withDefaultNamespace("overworld"));
        var id = new SwingshotTarget.Identity(dimension, mutable, UUID.randomUUID());
        mutable.move(1, 0, 0);

        assertEquals(new BlockPos(-16, 95, 31), id.pos());
        assertEquals(new Vec3(-15.5, 95.5, 31.5), SwingshotTargetBlockEntity.anchorAt(id.pos()));
        assertEquals(758, SwingshotTarget.Kind.PULL.classId());
        assertEquals(803, SwingshotTarget.Kind.SWING.classId());
    }

    @Test
    void bothRegisteredIdsHaveNativeBlockAndInventoryFallbacks() throws Exception {
        for (SwingshotTarget.Kind kind : SwingshotTarget.Kind.values()) {
            String name = "swingshot_" + kind.getSerializedName() + "_target";
            String model = "racmc:block/" + name;
            assertEquals(model, json("blockstates/" + name).getAsJsonObject("variants")
                    .getAsJsonObject("").get("model").getAsString());
            assertEquals(model, json("models/item/" + name).get("parent").getAsString());
            JsonObject block = json("models/block/" + name);
            assertTrue(block.getAsJsonArray("elements").size() >= 2);
            for (var texture : block.getAsJsonObject("textures").entrySet()) {
                assertTrue(texture.getValue().getAsString().startsWith("minecraft:block/"));
            }
        }
    }

    private static JsonObject json(String path) throws Exception {
        var stream = SwingshotTargetTest.class.getResourceAsStream("/assets/racmc/" + path + ".json");
        assertNotNull(stream, path);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
