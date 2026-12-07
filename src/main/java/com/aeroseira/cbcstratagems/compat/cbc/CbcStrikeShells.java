package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import rbasamoyai.createbigcannons.index.CBCBlocks;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.FuzedProjectileBlockItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBlockEntity;
import rbasamoyai.createbigcannons.munitions.config.MunitionPropertiesHandler;

public final class CbcStrikeShells {
    public static final double PROJECTILE_RENDER_RANGE = 640.0D;
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CBCStratagems.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CBCStratagems.MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, CBCStratagems.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CBCStratagems.MOD_ID);

    static final List<Shell> SHELLS = List.of(
            new Shell("heavy_he_shell", StrikeImpactVfxPreset.HEAVY),
            new Shell("super_heavy_bomb", StrikeImpactVfxPreset.SUPER_HEAVY),
            new Shell("fission_shell", StrikeImpactVfxPreset.FISSION),
            new Shell("fusion_shell", StrikeImpactVfxPreset.FUSION),
            new Shell("cluster_bomb", StrikeImpactVfxPreset.CLUSTER),
            new Shell("airburst_shell", StrikeImpactVfxPreset.AIRBURST),
            new Shell("railcannon_apfsds", StrikeImpactVfxPreset.RAILCANNON));

    static final String HE_120MM_ID = "he_shell_120mm";
    static final DeferredBlock<He120mmShellBlock> HE_120MM_BLOCK = BLOCKS.register(HE_120MM_ID,
            () -> new He120mmShellBlock(BlockBehaviour.Properties.ofFullCopy(CBCBlocks.HE_SHELL.get())));
    static final DeferredItem<FuzedProjectileBlockItem> HE_120MM_ITEM = ITEMS.register(HE_120MM_ID,
            () -> new FuzedProjectileBlockItem(HE_120MM_BLOCK.get(), new Item.Properties()));
    static final DeferredHolder<EntityType<?>, EntityType<He120mmShellProjectile>> HE_120MM_ENTITY =
            ENTITIES.register(HE_120MM_ID, key -> EntityType.Builder.of(He120mmShellProjectile::new, MobCategory.MISC)
                    .sized(.8f, .8f).fireImmune().clientTrackingRange(64).updateInterval(1)
                    .setShouldReceiveVelocityUpdates(false).build(key.toString()));

    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuzedBlockEntity>> FUZED_SHELL =
            BLOCK_ENTITIES.register("fuzed_strike_shell", () -> BlockEntityType.Builder.of(
                    CbcStrikeShells::newBlockEntity, Stream.concat(Stream.of(HE_120MM_BLOCK.get()),
                            SHELLS.stream().map(shell -> shell.block.get())).toArray(Block[]::new)).build(null));

    static final String STRAFE_ID = "strafe_autocannon_round";
    static final DeferredItem<StrafeAutocannonRoundItem> STRAFE_ITEM =
            ITEMS.register(STRAFE_ID, () -> new StrafeAutocannonRoundItem(new Item.Properties()));
    static final DeferredHolder<EntityType<?>, EntityType<StrafeAutocannonProjectile>> STRAFE_ENTITY =
            ENTITIES.register(STRAFE_ID, key -> EntityType.Builder.of(StrafeAutocannonProjectile::new, MobCategory.MISC)
                    .sized(.2f, .2f).fireImmune().clientTrackingRange(64).updateInterval(1)
                    .setShouldReceiveVelocityUpdates(false).build(key.toString()));

    private CbcStrikeShells() {}

    static final class Shell {
        final StrikeImpactVfxPreset preset;
        final DeferredBlock<StrikeShellBlock> block;
        final DeferredItem<FuzedProjectileBlockItem> item;
        final DeferredHolder<EntityType<?>, EntityType<StrikeShellProjectile>> entity;

        Shell(String path, StrikeImpactVfxPreset preset) {
            this.preset = preset;
            block = BLOCKS.register(path, () -> new StrikeShellBlock(
                    BlockBehaviour.Properties.of().strength(2, 3).sound(SoundType.STONE).noOcclusion(), this));
            item = ITEMS.register(path, () -> new FuzedProjectileBlockItem(block.get(), new Item.Properties()));
            entity = ENTITIES.register(path, key -> EntityType.Builder.<StrikeShellProjectile>of(
                    (type, level) -> new StrikeShellProjectile(type, level, this), MobCategory.MISC)
                    .sized(.8f, .8f).fireImmune().clientTrackingRange(64).updateInterval(1)
                    .setShouldReceiveVelocityUpdates(false).build(key.toString()));
        }
    }

    private static FuzedBlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FuzedBlockEntity(FUZED_SHELL.get(), pos, state);
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(CbcStrikeShells::commonSetup);
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            MunitionPropertiesHandler.registerProjectileHandler(STRAFE_ENTITY.get(), CBCMunitionPropertiesHandlers.INERT_AUTOCANNON_PROJECTILE);
            MunitionPropertiesHandler.registerProjectileHandler(HE_120MM_ENTITY.get(), CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE);
            SHELLS.forEach(shell -> MunitionPropertiesHandler.registerProjectileHandler(
                shell.entity.get(), CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE));
        });
    }

    public static void addCreativeItems(CreativeModeTab.Output output) {
        SHELLS.forEach(shell -> output.accept(shell.item.get()));
        output.accept(HE_120MM_ITEM.get());
        output.accept(STRAFE_ITEM.get());
    }
}
