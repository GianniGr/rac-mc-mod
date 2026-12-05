package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.*;
import com.github.giannigr.racmc.games.rac1.asset.shop.Rac1ShopKioskPose;
import com.github.giannigr.racmc.content.block.Rac1VendorBlockEntity;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.gameplay.shop.*;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

/** Legacy channel sink plus shopper-local physical motion. Remote occupancy never animates a kiosk. */
@EventBusSubscriber(modid=RacMcConstants.MOD_ID,value=Dist.CLIENT)
public final class Rac1ShopObserverClient {
    public record PhysicalPose(Rac1VendorPose.Mesh mesh,float yaw) {
        public void orient(PoseStack stack) { Rac1ShopFacing.rotateAtAnchor(stack,yaw); }
    }
    private static final class Local {
        final Rac1ShopLocalMotion motion=new Rac1ShopLocalMotion();
        Rac1ShopMotion.Stamp stamp;
        Rac1ShopKioskPose pose;
    }
    private static final Map<Object,Local> poses=new WeakHashMap<>();
    private static Object world,assets;
    private static Rac1VendorAsset failedSource;
    private Rac1ShopObserverClient() {}
    private static void receive(Rac1ShopObserverNetwork.State state) {
        // Compatibility sink only: the owner superseded public observer animation.
    }
    private static void generation(Minecraft mc) {
        Object content=com.github.giannigr.racmc.platform.neoforge.client.RacMcClient.assets().content().orElse(null);
        if (world!=mc.level) { poses.clear(); world=mc.level; }
        if (assets!=content) { poses.clear(); failedSource=null; assets=content; }
    }
    public static PhysicalPose pose(Object vendor,Rac1VendorAsset source,float partialTick) {
        var mc=Minecraft.getInstance(); generation(mc);
        if (source==null || source==failedSource) return null;
        long profile=Rac1ShopFrameProfile.begin();
        try { return sample(vendor,source,partialTick); }
        catch (RuntimeException failure) {
            failedSource=source; poses.clear();
            org.slf4j.LoggerFactory.getLogger(Rac1ShopObserverClient.class)
                    .warn("Physical shop pose unavailable; preserving the normal closed vendor renderer",failure);
            return null;
        }
        finally { Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.KIOSK_POSE,profile); }
    }
    static boolean unfolded(Object vendor,Rac1ShopFacing facing) {
        var local=poses.get(vendor);
        return local!=null && local.motion.openedFor(facing);
    }
    private static PhysicalPose sample(Object vendor,Rac1VendorAsset source,float partialTick) {
        var local=poses.get(vendor);
        if (local==null || local.stamp==null || !present(Minecraft.getInstance(),vendor)) return null;
        var frame=local.motion.display(partialTick);
        if (frame.phase()==Rac1ShopMotion.Phase.CLOSED) return null;
        if (local.pose==null) local.pose=new Rac1ShopKioskPose(source.body());
        var evaluator=local.pose;
        Rac1ShopKioskPose.Pose pose;
        if (frame.phase()==Rac1ShopMotion.Phase.UNFOLD)
            pose=evaluator.stage(Rac1ShopKioskPose.Stage.UNFOLD,frame.seconds(),List.of());
        else if (frame.phase()==Rac1ShopMotion.Phase.FOLD) {
            float weight=Math.min(1,frame.seconds()*60/8);
            pose=evaluator.blend(3,0,4,Math.max(0,evaluator.endTime(4)-frame.seconds()*.5f),weight,List.of());
        } else if (frame.phase()==Rac1ShopMotion.Phase.OPEN && frame.seconds()*60<8)
            pose=evaluator.blend(2,evaluator.endTime(2),3,0,frame.seconds()*60/8,List.of());
        else pose=evaluator.stage(Rac1ShopKioskPose.Stage.OPEN,0,List.of());
        return new PhysicalPose(new Rac1VendorPose.Mesh(pose.positions(),pose.normals()),local.motion.yaw(frame));
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Rac1ShopObserverNetwork.client(Rac1ShopObserverClient::receive);
        var mc=Minecraft.getInstance();
        generation(mc);
        if (mc.level==null) return;
        var shop=mc.screen instanceof Rac1ShopPreviewScreen screen ? screen:null;
        var target=shop==null ? null:shop.animationTarget();
        Rac1ShopFrameProfile.phase(target==null ? "OBSERVER_IDLE":"LOADING");
        if (target!=null) poses.computeIfAbsent(target,key -> new Local());
        var entries=poses.entrySet().iterator();
        while (entries.hasNext()) {
            var entry=entries.next();
            var vendor=entry.getKey();
            if (!present(mc,vendor)) { entries.remove(); continue; }
            var local=entry.getValue();
            local.stamp=local.motion.tick(vendor==target ? shop.facing():null);
            if (vendor==target || target==null) Rac1ShopFrameProfile.phase(local.stamp.phase(),vendor!=target);
            if (local.stamp.phase()==Rac1ShopMotion.Phase.CLOSED) entries.remove();
        }
    }
    private static boolean present(Minecraft mc,Object target) {
        if (mc.level==null) return false;
        if (target instanceof NovalisNpc actor) {
            return !actor.isRemoved() && actor.level()==mc.level && mc.level.getEntity(actor.getId())==actor;
        }
        var block=(Rac1VendorBlockEntity)target;
        return !block.isRemoved() && block.getLevel()==mc.level && mc.level.hasChunkAt(block.getBlockPos())
                && mc.level.getBlockEntity(block.getBlockPos())==block;
    }
    @SubscribeEvent public static void unload(ChunkEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        if (event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk)
            for (var block:chunk.getBlockEntities().values()) if (block instanceof Rac1VendorBlockEntity vendor) {
                poses.remove(vendor);
            }
    }
}
