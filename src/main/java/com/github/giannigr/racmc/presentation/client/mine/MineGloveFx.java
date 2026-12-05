package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponClient;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveAction;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveCast;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Reuses locally decoded retail cards, with bounded Minecraft world-space sizes and lifetimes. */
final class MineGloveFx {
    private static final int LIMIT = 512;
    private static final int AIR_PUFF = -1;
    private static final List<Card> CARDS = new ArrayList<>();
    private static final int[] DRY_SLOTS = {30, 31, 29, 30};
    private static long generation = -0x4d0000000000L;
    private static EffectGpuCatalog gpu;

    private record Card(int texture, Vec3 point, Vec3 motion, float size, int tint, int lifetime,
                        long start, float gravity, boolean additive) {}

    private MineGloveFx() {}

    static void accept(MineGloveAction action, long tick, MineGloveArt.Media media) {
        var random = new Random(action.actor().getLeastSignificantBits() ^ tick);
        var point = action.point().add(0, .22, 0);
        switch (action.kind()) {
            case BLAST -> {
                float spread = action.gold() ? 1.5f : 1;
                for (int i = 0; i < 32; i++) {
                    int kind = i & 3;
                    var move = drift(random, .065, .04, kind == 1 ? .24 : .13).scale(spread);
                    float radius = kind == 2 ? .27f : .23f + .27f * random.nextFloat();
                    int tint = switch (kind) {
                        case 0 -> 0x85685445;
                        case 1 -> 0xd8ffc05f;
                        case 2 -> 0xfafff7e8;
                        default -> 0x91453d37;
                    };
                    if (action.gold()) tint = (tint & 0xff0000ff) | (tint & 0xff00) << 8 | (tint >>> 8 & 0xff00);
                    add(DRY_SLOTS[kind], point, move, radius * spread, tint, kind == 2 ? 8 : 32 + random.nextInt(20),
                            tick, kind == 1 ? .012f : -.001f, kind == 1 || kind == 2);
                }
            }
            case WATER_ENTRY -> {
                for (int i = 0; i < 16; i++)
                    add(35, point, drift(random, .13, .15, .31), .065f, 0xd2c7eeff, 18, tick, .035f, false);
            }
            case AIR_BLAST -> {
                for (int i = 0; i < 5; i++)
                    add(AIR_PUFF, point, drift(random, .09, .04, .18), .42f, 0xd5ffbe72, 18, tick, 0, true);
                for (int i = 0; i < 9; i++)
                    add(media.spark(), point, drift(random, .17, -.08, .22), .12f, 0xcbffdcaf, 12, tick, .016f, true);
            }
            case WATER_BURST -> {
                for (int i = 0; i < 150; i++)
                    add(34, point, drift(random, .13, -.09, .12), .04f + .05f * random.nextFloat(),
                            0xb5c7eeff, 12 + random.nextInt(16), tick, -.003f, false);
                for (int i = 0; i < 20; i++)
                    add(media.spark(), point, drift(random, .08, .03, .15), .10f, 0x95b6eaff, 16, tick, .008f, true);
            }
            case RETIRE -> {
                for (int i = 0; i < 6; i++)
                    add(media.spark(), point, drift(random, .09, .02, .10), .12f, 0xe9ffbd7f, 9, tick, .006f, true);
            }
            default -> { }
        }
    }

    private static Vec3 drift(Random random, double lateral, double minY, double maxY) {
        return new Vec3(random.nextDouble(-lateral, lateral), random.nextDouble(minY, maxY),
                random.nextDouble(-lateral, lateral));
    }

    private static void add(int texture, Vec3 point, Vec3 motion, float size, int tint, int lifetime, long start,
                            float gravity, boolean additive) {
        if (CARDS.size() < LIMIT) CARDS.add(new Card(texture, point, motion, size, tint, lifetime, start, gravity, additive));
    }

    static void tick(long tick) { CARDS.removeIf(card -> tick - card.start() >= card.lifetime()); }
    static void clear() { CARDS.clear(); }
    static void invalidate() {
        if (gpu != null) gpu.close();
        gpu = null;
    }

    static void draw(RenderLevelStageEvent event, MineGloveArt.Media media, long tick) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var preview = player != null && player.getMainHandItem().getItem() instanceof MineGloveItem glove
                && glove.hasAmmo(player) && !player.getCooldowns().isOnCooldown(glove) && !mc.options.hideGui
                ? landing(player) : null;
        if (CARDS.isEmpty() && preview == null) return;
        if (gpu == null) gpu = new EffectGpuCatalog(++generation, media.sprites().stream()
                .map(sprite -> new EffectGpuCatalog.CpuTexture(sprite.source(), sprite.texture())).toList(), List.of());
        var buffers = mc.renderBuffers().bufferSource();
        var used = new java.util.LinkedHashSet<RenderType>();
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var rotation = event.getCamera().rotation();
        for (var card : CARDS) {
            float age = tick - card.start() + partial;
            if (age >= card.lifetime() || card.point().distanceToSqr(camera) > 48 * 48) continue;
            float fade = Math.min(1, (card.lifetime() - age) / 6);
            int argb = card.tint() & 0x00ffffff | (int) ((card.tint() >>> 24) * fade) << 24;
            var center = card.point().add(card.motion().scale(age))
                    .add(0, -.5 * card.gravity() * age * age, 0).subtract(camera);
            float size = card.size() * (1 + age / card.lifetime() * .3f);
            var right = rotation.transform(new Vector3f(size, 0, 0));
            var up = rotation.transform(new Vector3f(0, size, 0));
            int texture = card.texture() == AIR_PUFF
                    ? media.airPuffFrames().get(Math.clamp((int) (age * 11 / card.lifetime()), 0, 10)) : card.texture();
            var type = gpu.type(ref(media, EffectAssetRef.Bank.PARTICLE, texture),
                    card.additive() ? EffectMaterial.ADDITIVE : EffectMaterial.NORMAL);
            used.add(type);
            quad(buffers.getBuffer(type), center, vector(right), vector(up), argb);
        }
        if (preview != null) {
            var normal = TriangleRays.normal(preview);
            var axis = Math.abs(normal.y) > .5 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            var other = axis.cross(normal).normalize();
            var basis = normal.cross(other);
            Vec3 center = preview.getLocation().add(normal.scale(.018)).subtract(camera);
            double angle = (tick + partial) * .17;
            for (int id : new int[]{17, 18}) {
                var type = gpu.type(ref(media, EffectAssetRef.Bank.FX, id), EffectMaterial.ADDITIVE);
                used.add(type);
                double size = id == 17 ? .26 : .4;
                var right = basis.scale(Math.cos(angle) * size).add(other.scale(Math.sin(angle) * size));
                var up = basis.scale(-Math.sin(angle) * size).add(other.scale(Math.cos(angle) * size));
                quad(buffers.getBuffer(type), center, right, up, 0xb3ffffff);
                angle = -angle;
            }
        }
        used.forEach(buffers::endBatch);
    }

    private static HitResult landing(net.minecraft.world.entity.player.Player player) {
        var cast = MineGloveCast.resolve(player,
                Rac1GoldWeaponClient.isGold(player, InteractionHand.MAIN_HAND, player.getMainHandItem()));
        if (cast == null) return null;
        var level = player.level();
        var from = cast.origin();
        var movement = cast.velocity();
        for (int i = 0; i < 40; i++) {
            var to = from.add(movement);
            if (!MineGloveCast.loaded(level, new AABB(from, to))) return null;
            var hit = TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, player));
            if (hit.getType() != HitResult.Type.MISS) return hit;
            from = to;
            movement = movement.add(0, -MineGloveCast.GRAVITY, 0);
        }
        return null;
    }

    private static EffectAssetRef ref(MineGloveArt.Media media, EffectAssetRef.Bank bank, int slot) {
        return new EffectAssetRef(media.sha1(), 1, bank, slot);
    }

    private static Vec3 vector(Vector3f point) { return new Vec3(point.x, point.y, point.z); }

    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer out, Vec3 center, Vec3 right, Vec3 up, int argb) {
        vertex(out, center.subtract(right).add(up), 0, 0, argb);
        vertex(out, center.add(right).add(up), 1, 0, argb);
        vertex(out, center.add(right).subtract(up), 1, 1, argb);
        vertex(out, center.subtract(right).subtract(up), 0, 1, argb);
    }

    private static void vertex(com.mojang.blaze3d.vertex.VertexConsumer out, Vec3 point, float u, float v, int argb) {
        out.addVertex((float) point.x, (float) point.y, (float) point.z).setUv(u, v).setColor(argb);
    }
}
