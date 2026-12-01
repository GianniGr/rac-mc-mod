package com.github.giannigr.racmc.gold;

import com.github.giannigr.racmc.block.RacMcBlockEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class Rac1GoldBoltBlockEntity extends BlockEntity {
    private static final String PLACEMENT = "GoldBoltPlacement";
    private Rac1GoldBoltPlacement placement;
    private boolean quarantined;
    private UUID placer;
    private long gateEnd;
    private boolean publish;
    private UUID clientId;

    public Rac1GoldBoltBlockEntity(BlockPos pos, BlockState state) {
        super(RacMcBlockEntities.GOLD_BOLT.get(), pos, state);
    }

    public UUID clientId() {
        return clientId;
    }

    void placedBy(ServerPlayer player) {
        // Runs after BlockItem applies its block-entity data.
        var level = player.serverLevel();
        assign(Rac1GoldBoltPlacement.fresh(level.dimension().location(), worldPosition));
        if (Rac1GoldBoltPlacement.inRange(Rac1GoldBoltPlacement.anchor(worldPosition), player.position())) {
            placer = player.getUUID();
            gateEnd = level.getGameTime() + Rac1GoldBoltPlacement.PLACER_GATE_TICKS;
            setChanged();
        }
    }

    private void assign(Rac1GoldBoltPlacement fresh) {
        placement = fresh;
        quarantined = false;
        placer = null;
        gateEnd = 0;
        publish = true;
        setChanged();
    }

    static void tick(Level level, BlockPos pos, BlockState state, Rac1GoldBoltBlockEntity bolt) {
        if (!(level instanceof ServerLevel server) || bolt.quarantined) return;
        var dimension = server.dimension().location();
        var here = bolt.placement == null ? Rac1GoldBoltPlacement.fresh(dimension, pos)
                : bolt.placement.hereOrFresh(dimension, pos);
        if (here != bolt.placement) bolt.assign(here);
        if (bolt.publish) {
            bolt.publish = false;
            server.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
        if (server.players().isEmpty()) return;
        Vec3 anchor = Rac1GoldBoltPlacement.anchor(pos);
        bolt.updatePlacerGate(server, anchor);
        var progress = Rac1GoldBoltProgress.get(server);
        for (ServerPlayer player : server.players()) {
            UUID profile = player.getUUID();
            UUID id = bolt.placement.id();
            if (!Rac1GoldBoltPlacement.eligible(player.isAlive(), player.isSpectator(),
                    profile.equals(bolt.placer), anchor, player.position())
                    || progress.ownedBy(profile).contains(id)) continue;
            if (Rac1GoldBoltPlacement.clearPath(new LoadedBlocks(server), player.getEyePosition(),
                    anchor, CollisionContext.of(player)) && progress.collect(profile, id)) {
                Rac1GoldBoltNetwork.acquired(player, id, pos);
            }
        }
    }

    private void updatePlacerGate(ServerLevel level, Vec3 anchor) {
        if (placer == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(placer);
        Vec3 feet = player != null && player.level() == level && player.isAlive() ? player.position() : null;
        if (!Rac1GoldBoltPlacement.gateContinues(level.getGameTime(), gateEnd, anchor, feet)) {
            placer = null;
            gateEnd = 0;
            setChanged();
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (level != null) {
            // Native clone/structure/item NBT is applied to an attached instance; it never
            // imports an identity or placement gate. Live /data cannot reset an established ID.
            return;
        }
        if (!tag.contains(PLACEMENT)) return;
        placement = Rac1GoldBoltPlacement.read(tag.getCompound(PLACEMENT));
        quarantined = placement == null;
        if (tag.hasUUID("Placer") && tag.contains("GateEnd", Tag.TAG_LONG)) {
            placer = tag.getUUID("Placer");
            gateEnd = tag.getLong("GateEnd");
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (quarantined) tag.put(PLACEMENT, new CompoundTag());
        if (placement != null) tag.put(PLACEMENT, placement.write());
        if (placer != null) {
            tag.putUUID("Placer", placer);
            tag.putLong("GateEnd", gateEnd);
        }
    }

    @Override
    @SuppressWarnings("deprecation") // Native Ctrl-pick and BlockEntity.saveToItem call this hook.
    public void removeComponentsFromTag(CompoundTag tag) {
        super.removeComponentsFromTag(tag);
        tag.remove(PLACEMENT);
        tag.remove("Placer");
        tag.remove("GateEnd");
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        if (placement != null && !quarantined && level != null
                && placement.at(level.dimension().location(), worldPosition)) {
            tag.putUUID("Id", placement.id());
        }
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        clientId = tag.hasUUID("Id") ? tag.getUUID("Id") : null;
    }

    @Override
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet,
                             HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(), registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private record LoadedBlocks(ServerLevel level) implements BlockGetter {
        private LevelChunk chunk(BlockPos pos) {
            return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                    SectionPos.blockToSectionCoord(pos.getZ()));
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            LevelChunk chunk = chunk(pos);
            return chunk == null ? Blocks.BEDROCK.defaultBlockState() : chunk.getBlockState(pos);
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) {
            LevelChunk chunk = chunk(pos);
            return chunk == null ? null : chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
