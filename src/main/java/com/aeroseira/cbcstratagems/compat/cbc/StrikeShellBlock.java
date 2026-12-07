package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBlockEntity;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedProjectileBlock;

final class StrikeShellBlock extends FuzedProjectileBlock<FuzedBlockEntity, StrikeShellProjectile> {
    // Only the entity's render-state factory selects the pre-centered mesh.
    static final BooleanProperty IN_FLIGHT = BooleanProperty.create("in_flight");
    private static final VoxelShape INVERTED_HELLBOMB = Block.box(0, 0, 0, 16, 24, 16);
    private final CbcStrikeShells.Shell shell;
    private final MapCodec<StrikeShellBlock> codec;

    StrikeShellBlock(Properties properties, CbcStrikeShells.Shell shell) {
        super(properties);
        this.shell = shell;
        this.codec = simpleCodec(props -> new StrikeShellBlock(props, shell));
        registerDefaultState(defaultBlockState().setValue(IN_FLIGHT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(IN_FLIGHT);
    }

    @Override
    protected MapCodec<StrikeShellBlock> codec() {
        return codec;
    }

    boolean isRaisedHellbomb(BlockState state) {
        return shell.preset == StrikeImpactVfxPreset.FISSION && state.getValue(FACING) == Direction.DOWN
                && !state.getValue(IN_FLIGHT);
    }

    int fuzeRenderExtension() {
        return switch (shell.preset) {
            case SUPER_HEAVY, FISSION, FUSION -> 2;
            default -> 1;
        };
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return isRaisedHellbomb(state) ? INVERTED_HELLBOMB : super.getShape(state, level, pos, context);
    }

    @Override
    public EntityType<StrikeShellProjectile> getAssociatedEntityType() {
        return shell.entity.get();
    }

    @Override
    public boolean isBaseFuze() {
        return CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE
                .getPropertiesOf(getAssociatedEntityType()).fuze().baseFuze();
    }

    @Override
    public Class<FuzedBlockEntity> getBlockEntityClass() {
        return FuzedBlockEntity.class;
    }

    @Override
    public BlockEntityType<FuzedBlockEntity> getBlockEntityType() {
        return CbcStrikeShells.FUZED_SHELL.get();
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, getBlockEntityType(), StrikeShellBlock::tickBlockEntity);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Component.translatable(getDescriptionId() + ".tooltip").withStyle(ChatFormatting.GRAY));
    }
}
