package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Visible native support for placement 961. Teleporter use and destination are decided by travel. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisExteriorPadBlock extends Block {
    private static final int BASE_Y = 65;
    public static final double TOP = BASE_Y + 3.0 / 16;
    private static final int WEST = -3;
    private static final int NORTH = -3;
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_exterior_pad");
    private static final IntegerProperty SECTION = IntegerProperty.create("section", 0, 5);
    private static final MapCodec<NovalisExteriorPadBlock> CODEC = simpleCodec(NovalisExteriorPadBlock::new);

    // Two cells wide by three long. These six authored pieces also define the six baked block models.
    private static final VoxelShape[] SECTIONS = {
        Shapes.or(strip(7, 8, 16, 12), strip(3, 12, 16, 16)),
        Shapes.or(strip(0, 8, 3, 12), strip(0, 12, 7, 16)),
        Shapes.or(strip(0, 0, 16, 10), strip(3, 10, 16, 14), strip(7, 14, 16, 16)),
        Shapes.or(strip(0, 0, 10, 10), strip(0, 10, 7, 14), strip(0, 14, 3, 16)),
        strip(7, 0, 16, 1),
        strip(0, 0, 3, 1)
    };

    private static VoxelShape strip(int minX, int minZ, int maxX, int maxZ) {
        return box(minX, 0, minZ, maxX, 3, maxZ);
    }

    private NovalisExteriorPadBlock(Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new NovalisExteriorPadBlock(BlockBehaviour.Properties.of()
                .noOcclusion().strength(-1, 3_600_000).noLootTable().pushReaction(PushReaction.BLOCK)));
    }

    private static int section(int x, int z) {
        int dx = x - WEST;
        int dz = z - NORTH;
        return dx >= 0 && dx < 2 && dz >= 0 && dz < 3 ? dz * 2 + dx : -1;
    }

    static void paint(int x, int z, int bottom, BlockState[] column) {
        int part = section(x, z);
        int index = BASE_Y - bottom;
        if (part >= 0 && index >= 0 && index < column.length) {
            column[index] = BuiltInRegistries.BLOCK.getOptional(ID).orElseThrow().defaultBlockState()
                    .setValue(SECTION, part);
        }
    }

    /** Checks an actual state at the original native pad footprint, including its world cell. */
    public static boolean matches(BlockPos pos, BlockState state) {
        return state.getBlock() instanceof NovalisExteriorPadBlock && pos.getY() == BASE_Y
                && section(pos.getX(), pos.getZ()) == state.getValue(SECTION);
    }

    @Override
    protected MapCodec<NovalisExteriorPadBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SECTION);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SECTIONS[state.getValue(SECTION)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }
}
