package com.github.giannigr.racmc.gold;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.block.RacMcBlockEntities;
import java.util.Comparator;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.FullChunkStatus;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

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
        boolean inRange = Rac1GoldBoltPlacement.inRange(Rac1GoldBoltPlacement.anchor(worldPosition),
                player.position());
        assign(Rac1GoldBoltPlacement.fresh(level.dimension().location(), worldPosition),
                inRange ? player.getUUID() : null,
                inRange ? level.getGameTime() + Rac1GoldBoltPlacement.PLACER_GATE_TICKS : 0);
    }

    private void assign(Rac1GoldBoltPlacement fresh, UUID placer, long gateEnd) {
        placement = fresh;
        quarantined = false;
        this.placer = placer;
        this.gateEnd = gateEnd;
        publish = true;
        setChanged();
    }

    static void tick(Level level, BlockPos pos, BlockState state, Rac1GoldBoltBlockEntity bolt) {
        if (!(level instanceof ServerLevel server) || bolt.quarantined) return;
        var blocks = new LoadedBlocks(server);
        var chunk = blocks.chunk(pos);
        if (chunk == null || chunk.getBlockState(pos) != state || chunk.getBlockEntity(pos) != bolt) return;
        var dimension = server.dimension().location();
        var here = bolt.placement == null ? Rac1GoldBoltPlacement.fresh(dimension, pos)
                : bolt.placement.hereOrFresh(dimension, pos);
        if (here != bolt.placement) bolt.assign(here, null, 0);
        var progress = Rac1GoldBoltProgress.get(server);
        try (var reservation = progress.reserve(here.id())) {
            if (reservation == null || !bolt.current(chunk, blocks, here, state)) return;
            if (progress.consumed(here.id())) {
                bolt.retire(server, chunk, state);
                return;
            }
            if (bolt.publish) {
                bolt.publish = false;
                server.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            }
            if (server.players().isEmpty() || !canChangeBlocks(server)) return;
            Vec3 anchor = Rac1GoldBoltPlacement.anchor(pos);
            bolt.updatePlacerGate(server, anchor);
            // Copy before invoking other code; a synchronous event can change the level's player list.
            var candidates = server.players().stream().sorted(
                    Comparator.comparingDouble((ServerPlayer p) -> p.distanceToSqr(anchor))
                            .thenComparing(ServerPlayer::getUUID)).toList();
            for (ServerPlayer player : candidates) {
                if (!bolt.current(chunk, blocks, here, state) || !canChangeBlocks(server)) return;
                try (var collector = progress.reserveCollector(player.getUUID())) {
                    if (collector == null || !bolt.eligible(blocks, player, anchor)) continue;
                    var result = attempt(() -> bolt.permitted(server, state, player),
                            () -> bolt.current(chunk, blocks, here, state) && canChangeBlocks(server)
                                    && bolt.eligible(blocks, player, anchor)
                                    && bolt.current(chunk, blocks, here, state) && canChangeBlocks(server),
                            () -> bolt.remove(server, chunk, state, false));
                    if (result == null) continue;
                    try {
                        if (result.removed() && reservation.commit(player.getUUID())) {
                            // Settle the durable winner before any further callback or packet send.
                            long count = progress.count(player.getUUID());
                            if (Rac1GoldBoltStage.present(player, server)) {
                                var stage = bolt.stage(blocks, player, anchor, here);
                                if (Rac1GoldBoltStage.present(player, server)) {
                                    Rac1GoldBoltNetwork.pickup(player, count, dimension, stage);
                                    if (stage != null) {
                                        Rac1GoldBoltStage.cancelHeldActions(player, stage);
                                        Rac1GoldBoltStage.publish(player, stage);
                                    }
                                }
                            }
                        }
                    } finally {
                        bolt.finishRemoval(server, chunk, result, false);
                    }
                    return; // A rejected mutation may be retried on a later tick.
                }
            }
        }
    }

    private boolean eligible(LoadedBlocks blocks, ServerPlayer player, Vec3 anchor) {
        return eligibleActor(blocks.level(), player, anchor)
                && Rac1GoldBoltPlacement.clearPath(blocks, player.getEyePosition(), anchor, CollisionContext.of(player))
                && eligibleActor(blocks.level(), player, anchor);
    }

    private boolean eligibleActor(ServerLevel level, ServerPlayer player, Vec3 anchor) {
        return Rac1GoldBoltStage.present(player, level)
                && !Rac1GoldBoltStage.defersPickup(player)
                && Rac1GoldBoltPlacement.eligible(player.isAlive(), player.isSpectator(),
                        player.getUUID().equals(placer), anchor, player.position())
                && level.mayInteract(player, worldPosition);
    }

    private boolean permitted(ServerLevel level, BlockState state, ServerPlayer player) {
        try {
            // Use the ordinary block-protection event without manual tool/Adventure mining restrictions.
            return !NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, worldPosition, state, player)).isCanceled();
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.error("Gold Bolt protection failed at {}", worldPosition, failure);
            return false;
        }
    }

    @Nullable
    private Rac1GoldBoltNetwork.StagedPickup stage(LoadedBlocks blocks, ServerPlayer player, Vec3 anchor,
                                                  Rac1GoldBoltPlacement placement) {
        try {
            return eligible(blocks, player, anchor) ? Rac1GoldBoltStage.begin(player, placement) : null;
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.error("Gold Bolt stage admission failed at {}", worldPosition, failure);
            return null;
        }
    }

    @Nullable
    static Removal attempt(BooleanSupplier permission, BooleanSupplier recheck, Supplier<Removal> removal) {
        return permission.getAsBoolean() && recheck.getAsBoolean() ? removal.get() : null;
    }

    /** Reconcile a consumed legacy block when a fully loaded chunk may not be ticking. */
    void reconcile(ServerLevel level, LevelChunk chunk, BlockState state) {
        if (quarantined || placement == null || !placement.at(level.dimension().location(), worldPosition)) return;
        var progress = Rac1GoldBoltProgress.get(level);
        if (!progress.consumed(placement.id())) return;
        try (var reservation = progress.reserve(placement.id())) {
            if (reservation != null && current(chunk, new LoadedBlocks(level), placement, state)) {
                retire(level, chunk, state);
            }
        }
    }

    private void retire(ServerLevel level, LevelChunk chunk, BlockState state) {
        if (canChangeBlocks(level)) {
            finishRemoval(level, chunk, remove(level, chunk, state, true), true);
        }
    }

    private boolean current(LevelChunk chunk, LoadedBlocks blocks, Rac1GoldBoltPlacement here, BlockState state) {
        return blocks.chunk(worldPosition) == chunk && placement == here
                && chunk.getBlockState(worldPosition) == state && chunk.getBlockEntity(worldPosition) == this;
    }

    private static boolean canChangeBlocks(ServerLevel level) {
        return !level.captureBlockSnapshots && !level.restoringBlockSnapshots;
    }

    private Removal remove(ServerLevel level, LevelChunk chunk, BlockState state, boolean silent) {
        // Avoid a native neighbor lookup into an unloaded chunk at a chunk edge. Gold is
        // collisionless and has no support, physics, inventory, signal, drops or game event.
        boolean loadedNeighbors = !silent && new LoadedBlocks(level).hasNeighbors(worldPosition);
        int flags = loadedNeighbors ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        return mutate(
                () -> level.setBlock(worldPosition, state.getFluidState().createLegacyBlock(), flags),
                () -> chunk.getBlockState(worldPosition) == state && chunk.getBlockEntity(worldPosition) == this);
    }

    static Removal mutate(BooleanSupplier mutation, BooleanSupplier exactOriginalRemains) {
        boolean notified = false;
        RuntimeException failure = null;
        try {
            notified = mutation.getAsBoolean();
        } catch (RuntimeException exception) {
            failure = exception;
        }
        // NeoForge can decline the operation after the section write, or a later callback
        // can replace that cell. Inspect the prior chunk/BE, never remove by position again.
        return new Removal(!exactOriginalRemains.getAsBoolean(), notified, failure);
    }

    private void finishRemoval(ServerLevel level, LevelChunk chunk, Removal result, boolean silent) {
        if (result.failure() != null) {
            RacMcMod.LOGGER.error("Gold Bolt block removal failed at {}", worldPosition, result.failure());
        }
        if (!result.removed()) return;
        chunk.setUnsaved(true);
        if (new LoadedBlocks(level).chunk(worldPosition) != chunk) return;
        if (!result.notified() || (silent && (chunk.getFullStatus() == null
                || !chunk.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING)))) {
            // Native world packet also covers loaded, tracked chunks outside simulation distance.
            var packet = new ClientboundBlockUpdatePacket(worldPosition, chunk.getBlockState(worldPosition));
            for (var player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
                try {
                    player.connection.send(packet);
                } catch (RuntimeException failure) {
                    RacMcMod.LOGGER.error("Gold Bolt block update failed at {}", worldPosition, failure);
                }
            }
        }
    }

    record Removal(boolean removed, boolean notified, RuntimeException failure) {}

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

        private boolean hasNeighbors(BlockPos pos) {
            // Shape updates and their diagonal notification paths stay in loaded chunks.
            for (int x = -1; x <= 1; x += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    if (chunk(pos.offset(x, 0, z)) == null) return false;
                }
            }
            return true;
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
