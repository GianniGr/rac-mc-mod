package com.github.giannigr.racmc.client.swingshot;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotTargetRenderingTest {
    @Test void onlyPlacedTargetsSuppressChunkGeometryAndKeepTheirOwnFallback() {
        var models = new HashMap<ModelResourceLocation, BakedModel>();
        var pull = ResourceLocation.parse("racmc:swingshot_pull_target");
        var swing = ResourceLocation.parse("racmc:swingshot_swing_target");
        var pullWorld = new ModelResourceLocation(pull, "");
        var swingWorld = new ModelResourceLocation(swing, "");
        var pullItem = ModelResourceLocation.inventory(pull);
        var swingItem = ModelResourceLocation.inventory(swing);
        var pullBaked = model();
        var swingBaked = model();
        models.put(pullWorld, pullBaked);
        models.put(swingWorld, swingBaked);
        models.put(pullItem, pullBaked);
        models.put(swingItem, swingBaked);

        SwingshotTargetRendering.baked(new ModelEvent.ModifyBakingResult(models, null, null));
        assertSame(pullBaked, models.get(pullItem));
        assertSame(swingBaked, models.get(swingItem));
        assertNotSame(pullBaked, models.get(pullWorld));
        assertNotSame(swingBaked, models.get(swingWorld));
        assertTrue(models.get(pullWorld).getQuads(null, null, null).isEmpty());
        assertTrue(models.get(swingWorld).getQuads(null, null, null, null, null).isEmpty());
        assertSame(pullBaked, SwingshotTargetRendering.fallbackModel(models.get(pullWorld)));
        assertSame(swingBaked, SwingshotTargetRendering.fallbackModel(models.get(swingWorld)));
    }

    private static BakedModel model() {
        return (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(), new Class<?>[] {BakedModel.class},
                (proxy, method, args) -> { throw new AssertionError("Unexpected fallback lookup " + method.getName()); });
    }
}
