package com.aeroseira.cbcstratagems.compat.cbc;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBlockEntity;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellBlock;

final class He120mmShellBlock extends HEShellBlock {
    private static final MapCodec<He120mmShellBlock> CODEC = simpleCodec(He120mmShellBlock::new);

    He120mmShellBlock(Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<He120mmShellBlock> codec() { return CODEC; }
    @Override public EntityType<He120mmShellProjectile> getAssociatedEntityType() { return CbcStrikeShells.HE_120MM_ENTITY.get(); }
    @Override public BlockEntityType<FuzedBlockEntity> getBlockEntityType() { return CbcStrikeShells.FUZED_SHELL.get(); }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, getBlockEntityType(), He120mmShellBlock::tickBlockEntity);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Component.translatable(getDescriptionId() + ".tooltip").withStyle(ChatFormatting.GRAY));
    }
}
