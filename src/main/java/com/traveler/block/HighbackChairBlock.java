package com.traveler.block;

import com.mojang.serialization.MapCodec;
import com.traveler.entity.ChairSeatEntity;
import com.traveler.item.CommandScepterItem;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class HighbackChairBlock extends Block {
    public static final MapCodec<HighbackChairBlock> CODEC = simpleCodec(HighbackChairBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    private static final Map<Direction, VoxelShape> LOWER_SHAPES = rotatedShapes(Shapes.or(
            box(-1, 0, -0.5, 2, 3.5, 3), box(14, 0, -0.5, 17, 3.5, 3),
            box(-1, 0, 12, 2, 3.5, 16), box(14, 0, 12, 17, 3.5, 16),
            box(2, 1, 1, 14, 3.5, 15), box(0, 3.5, -1, 16, 5.5, 16),
            box(1, 5.5, -1, 15, 8.5, 13),
            box(-1.5, 3.5, 1, 0.5, 8, 14), box(15.5, 3.5, 1, 17.5, 8, 14),
            box(-1.5, 3.5, 0, 0.5, 12, 2.5), box(15.5, 3.5, 0, 17.5, 12, 2.5),
            box(-3, 11.5, -1.5, 2, 15, 13), box(14, 11.5, -1.5, 19, 15, 13),
            box(0, 3.5, 12.5, 2, 16, 16), box(14, 3.5, 12.5, 16, 16, 16),
            box(2, 3.5, 13, 14, 16, 15.5), box(3, 9, 12, 13, 16, 13)));
    private static final Map<Direction, VoxelShape> UPPER_SHAPES = rotatedShapes(Shapes.or(
            box(0, 0, 12.5, 2, 10, 16), box(14, 0, 12.5, 16, 10, 16),
            box(2, 0, 13, 14, 9.5, 15.5), box(3, 0, 12, 13, 8, 13),
            box(2, 9.5, 12.5, 14, 12, 16.5)));

    public HighbackChairBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER));
    }

    @Override
    public MapCodec<HighbackChairBlock> codec() {
        return CODEC;
    }

    @Nullable
    public static BlockPos basePos(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof HighbackChairBlock)) {
            return null;
        }
        BlockPos base = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
        if (level.isOutsideBuildHeight(base) || level.isOutsideBuildHeight(base.above())
                || !level.hasChunkAt(base) || !level.hasChunkAt(base.above())) {
            return null;
        }
        BlockState lower = level.getBlockState(base);
        BlockState upper = level.getBlockState(base.above());
        return lower.is(state.getBlock()) && upper.is(state.getBlock())
                && lower.getValue(HALF) == DoubleBlockHalf.LOWER && upper.getValue(HALF) == DoubleBlockHalf.UPPER
                && lower.getValue(FACING) == upper.getValue(FACING) ? base.immutable() : null;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (pos.getY() >= level.getMaxBuildHeight() - 1 || !level.hasChunkAt(pos.above())
                || !level.getBlockState(pos.above()).canBeReplaced(context)) {
            return null;
        }
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        if (!level.hasChunkAt(below)) {
            return false;
        }
        BlockState support = level.getBlockState(below);
        return state.getValue(HALF) == DoubleBlockHalf.LOWER
                ? support.isFaceSturdy(level, below, Direction.UP)
                : support.is(this) && support.getValue(HALF) == DoubleBlockHalf.LOWER
                        && support.getValue(FACING) == state.getValue(FACING);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        DoubleBlockHalf half = state.getValue(HALF);
        Direction partnerDirection = half == DoubleBlockHalf.LOWER ? Direction.UP : Direction.DOWN;
        if (direction == partnerDirection) {
            return neighbor.is(this) && neighbor.getValue(HALF) != half
                    && neighbor.getValue(FACING) == state.getValue(FACING) ? state : Blocks.AIR.defaultBlockState();
        }
        if (half == DoubleBlockHalf.LOWER && direction == Direction.DOWN && !state.canSurvive(level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative() && state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockPos base = pos.below();
            if (level.hasChunkAt(base)) {
                BlockState lower = level.getBlockState(base);
                if (lower.is(this) && lower.getValue(HALF) == DoubleBlockHalf.LOWER) {
                    level.setBlock(base, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                    level.levelEvent(player, 2001, base, Block.getId(lower));
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            ChairSeatEntity.releaseAt(level, state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown() || player.getMainHandItem().getItem() instanceof CommandScepterItem
                || player.getOffhandItem().getItem() instanceof CommandScepterItem) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel serverLevel) {
            BlockPos base = basePos(level, pos);
            if (base != null && ChairSeatEntity.isOccupied(serverLevel, base)) {
                player.displayClientMessage(Component.translatable("message.traveler.chair.occupied"), true);
            } else if (base == null || !ChairSeatEntity.sit(serverLevel, base, player)) {
                player.displayClientMessage(Component.translatable("message.traveler.chair.blocked"), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return (state.getValue(HALF) == DoubleBlockHalf.LOWER ? LOWER_SHAPES : UPPER_SHAPES).get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF);
    }

    private static Map<Direction, VoxelShape> rotatedShapes(VoxelShape north) {
        Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);
        Direction direction = Direction.NORTH;
        VoxelShape shape = north;
        for (int turn = 0; turn < 4; turn++) {
            shapes.put(direction, shape);
            List<VoxelShape> boxes = new ArrayList<>();
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                    boxes.add(Shapes.box(1.0 - maxZ, minY, minX, 1.0 - minZ, maxY, maxX)));
            shape = Shapes.or(Shapes.empty(), boxes.toArray(VoxelShape[]::new));
            direction = direction.getClockWise();
        }
        return shapes;
    }
}
