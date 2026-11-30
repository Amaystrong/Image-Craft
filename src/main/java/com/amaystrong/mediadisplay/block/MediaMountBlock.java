package com.amaystrong.mediadisplay.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Niewidzialny blok mocujący. Nie ma kolizji ani kształtu (zwykłe celowanie przez niego przechodzi),
 * jest odporny na eksplozje, ogień, ciecze i tłoki. Wskazywanie i usuwanie obsługuje wyłącznie
 * Media Item przez własny raycast (zasięg 64 bloki).
 * <p>
 * Może stać w wodzie jak schody czy płot (WATERLOGGED): postawiony w wodzie zostaje w wodzie, przyjmuje wodę
 * z wiadra, a otoczony źródłami wypełnia się sam. Płynąca woda do środka nie wpływa (jak w grze bez modów),
 * inne ciecze w ogóle. Po usunięciu mocowania woda zostaje.
 */
public class MediaMountBlock extends BaseEntityBlock implements SimpleWaterloggedBlock {
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    public MediaMountBlock() {
        super(Properties.of()
                .mapColor(MapColor.NONE)
                .noCollission()
                .noOcclusion()
                // „Wolne miejsce” dla spadających bloków – piasek nie zawisa na niewidzialnym mocowaniu.
                // Stawianie bloków i ciecze nadal nie mogą go zastąpić (nadpisane canBeReplaced niżej).
                .replaceable()
                .strength(-1.0F, 3600000.0F)
                .noLootTable()
                .pushReaction(PushReaction.BLOCK)
                .isValidSpawn((s, l, p, e) -> false)
                .isRedstoneConductor((s, l, p) -> false)
                .isSuffocating((s, l, p) -> false)
                .isViewBlocking((s, l, p) -> false));
        registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
    }

    /** Stan dla nowego mocowania: zalany, gdy w tym miejscu jest woda (źródło albo płynąca). */
    public BlockState stateFor(FluidState existing) {
        return defaultBlockState().setValue(WATERLOGGED, existing.is(FluidTags.WATER));
    }

    /** Czy w tym miejscu można postawić mocowanie: powietrze albo woda. */
    public static boolean canPlaceAt(BlockState existing) {
        return existing.isAir() || (existing.getBlock() instanceof LiquidBlock
                && existing.getFluidState().is(FluidTags.WATER));
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (!state.getValue(WATERLOGGED) && surroundedByWater(level, pos)) {
            state = state.setValue(WATERLOGGED, true); // jak nowe źródło wody między dwoma innymi
        }
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return state;
    }

    /** Zasada „nieskończonej wody”: co najmniej dwa źródła obok i pod spodem coś stałego albo źródło. */
    private static boolean surroundedByWater(LevelAccessor level, BlockPos pos) {
        if (!(level instanceof Level lvl) || lvl.isClientSide()
                || !lvl.getGameRules().getBoolean(GameRules.RULE_WATER_SOURCE_CONVERSION)) return false;
        int sources = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            FluidState f = level.getFluidState(pos.relative(d));
            if (f.isSource() && f.is(FluidTags.WATER)) sources++;
        }
        if (sources < 2) return false;
        BlockPos below = pos.below();
        BlockState under = level.getBlockState(below);
        FluidState underFluid = under.getFluidState();
        return under.isFaceSturdy(level, below, Direction.UP) || (underFluid.isSource() && underFluid.is(FluidTags.WATER));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !state.getValue(WATERLOGGED);
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos, PathComputationType type) {
        return true;
    }

    @Override
    public boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        return false;
    }

    @Override
    public boolean canBeReplaced(BlockState state, Fluid fluid) {
        return false;
    }

    // --- Woda: tylko źródło (wiadro, zasada nieskończonej wody); inne ciecze i płynąca woda nie wpływają ---

    @Override
    public boolean canPlaceLiquid(BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        return !state.getValue(WATERLOGGED) && fluid == Fluids.WATER;
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        if (state.getValue(WATERLOGGED) || fluid.getType() != Fluids.WATER) return false;
        if (!level.isClientSide()) {
            level.setBlock(pos, state.setValue(WATERLOGGED, true), 3);
            level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
        }
        return true;
    }

    // --- Odporność: gracze, eksplozje ---

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        // Zwykłe niszczenie (także w trybie kreatywnym) nie usuwa mocowania; robi to tylko Media Item przez pakiet.
        return false;
    }

    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
        // celowo nic
    }

    @Override
    public boolean canDropFromExplosion(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        return false;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MediaMountBlockEntity(pos, state);
    }
}
