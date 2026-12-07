package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.AudioObserver;
import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.createmod.catnip.levelWrappers.WrappedLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.CBCTags;
import rbasamoyai.createbigcannons.effects.particles.explosions.ShellBlastWaveEffectParticleData;
import rbasamoyai.createbigcannons.effects.particles.explosions.ShellExplosionCloudParticleData;
import rbasamoyai.createbigcannons.index.CBCBlocks;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.index.CBCSoundEvents;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;
import rbasamoyai.createbigcannons.network.CBCNeoForgePacket;
import rbasamoyai.createbigcannons.network.ClientboundCBCExplodePacket;
import rbasamoyai.ritchiesprojectilelib.RPLTags;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class He120mmShellGameTests {
    private static final String EMPTY = "bastion/mobs/empty";

    @GameTest(template = EMPTY)
    public static void he120mmPropertiesAndLoading(GameTestHelper test) {
        var level = test.getLevel();
        var block = CbcStrikeShells.HE_120MM_BLOCK.get();
        var original = CBCBlocks.HE_SHELL.get();
        var type = block.getAssociatedEntityType();
        var handler = CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE;
        test.assertTrue(handler.getPropertiesOf(type).equals(handler.getPropertiesOf(original.getAssociatedEntityType())),
                "complete datapack properties match CBC HE");
        test.assertTrue(block.isBaseFuze() == original.isBaseFuze() && type.is(RPLTags.PRECISE_MOTION)
                && CbcStrikeShells.HE_120MM_ITEM.toStack().is(CBCTags.CBCItemTags.BIG_CANNON_PROJECTILES)
                && CbcProjectileCatalog.projectileItemIds().contains(CbcStrikeShells.HE_120MM_ITEM.getId()), "fuze mount, tags and editor catalog");
        var player = test.makeMockPlayer(GameType.CREATIVE);
        var pos = test.absolutePos(BlockPos.ZERO).above(30);
        var state = block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlockAndUpdate(pos, state);
        try {
            var reference = original.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            test.assertTrue(state.getShape(level, pos).toAabbs().equals(reference.getShape(level, pos).toAabbs())
                    && state.getDestroySpeed(level, pos) == reference.getDestroySpeed(level, pos)
                    && state.getSoundType() == reference.getSoundType() && state.canOcclude() == reference.canOcclude()
                    && state.is(BlockTags.MINEABLE_WITH_AXE) && state.is(BlockTags.MINEABLE_WITH_PICKAXE), "block parity");
            var be = level.getBlockEntity(pos, CbcStrikeShells.FUZED_SHELL.get()).orElseThrow();
            test.assertTrue(be.getType().isValid(state) && block.getTicker(level, state, be.getType()) != null, "fuze ticker");
            var nose = new BlockHitResult(pos.getCenter().add(.5, 0, 0), Direction.EAST, pos, false);
            block.useItemOn(CBCItems.TRACER_TIP.asStack(), state, level, pos, player, InteractionHand.MAIN_HAND, nose);
            for (var fuze : List.of(CBCItems.IMPACT_FUZE.get(), CBCItems.DELAYED_IMPACT_FUZE.get())) {
                block.useItemOn(new ItemStack(fuze), state, level, pos, player, InteractionHand.MAIN_HAND, nose);
                test.assertTrue(be.getFuze().is(fuze) && be.getTracer().is(CBCItems.TRACER_TIP.get()), "placed components");
                var drop = Block.getDrops(state, level, pos, be).getFirst();
                test.assertTrue(drop.is(block.asItem()), "shell drops itself");
                var load = block.getHandloadingInfo(drop, BlockPos.ZERO, Direction.EAST, level.registryAccess());
                var shot = (He120mmShellProjectile) block.getProjectile(level, List.of(load));
                test.assertTrue(block.canBeLoaded(load.state(), Direction.Axis.X) && !block.canBeLoaded(load.state(), Direction.Axis.Y)
                        && shot.getTracer().is(CBCItems.TRACER_TIP.get())
                        && ItemStack.parseOptional(level.registryAccess(), shot.saveWithoutId(new CompoundTag()).getCompound("Fuze")).is(fuze),
                        "loot and cannon loading preserve fuze and tracer");
                test.assertTrue(shot.getRenderedBlockState().equals(state.setValue(BlockStateProperties.FACING, Direction.NORTH)), "flight state");
                be.setFuze(ItemStack.EMPTY);
            }
        } finally {
            level.removeBlock(pos, false);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void he120mmWaveAndCloudParity(GameTestHelper test) {
        var particles = new ArrayList<ParticleOptions>();
        var capture = new WrappedLevel(test.getLevel()) {
            @Override
            public void addParticle(ParticleOptions particle, boolean forced, double x, double y, double z,
                    double dx, double dy, double dz) {
                particles.add(particle);
            }
        };
        var p = test.absolutePos(BlockPos.ZERO).above(30);
        var packet = new ClientboundCBCExplodePacket(p.getX(), p.getY(), p.getZ(), 8, 12, List.of(), 0, 0, 0,
                ClientboundCBCExplodePacket.ExplosionType.SHELL);
        // Interleave a native blast at the same coordinates to catch position-based or global suppression.
        new He120mmExplosionPacket.Effects(capture, packet).finalizeExplosion(true);
        new ShellExplosion(capture, packet).finalizeExplosion(true);
        test.assertTrue(particles.size() == 4 && particles.get(0) instanceof ShellBlastWaveEffectParticleData muted
                && particles.get(2) instanceof ShellBlastWaveEffectParticleData nativeWave
                && muted.volume() == 0 && nativeWave.volume() > 0
                && nativeWave.soundEvent().value() == CBCSoundEvents.SHELL_EXPLOSION.getMainEvent()
                && muted.blastRadius() == nativeWave.blastRadius() && muted.power() == nativeWave.power()
                && particles.get(1) instanceof ShellExplosionCloudParticleData && particles.get(1).equals(particles.get(3)),
                "only the 120 mm wave is silent, both clouds and blast radii match");
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "he120mm_detonations")
    public static void he120mmDetonationPacketsAndDamage(GameTestHelper test) {
        verifyBlast(test, true, false, Optional.empty());
        verifyBlast(test, false, false, Optional.empty());
        verifyBlast(test, false, false, Optional.of(CBCStratagems.id("impact_railcannon")));
        verifyBlast(test, true, true, Optional.empty());
        test.succeed();
    }

    private static void verifyBlast(GameTestHelper test, boolean cannon, boolean vanilla, Optional<ResourceLocation> override) {
        var level = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(50);
        var origin = pos.getCenter();
        var glass = pos.below();
        var block = vanilla ? CBCBlocks.HE_SHELL.get() : CbcStrikeShells.HE_120MM_BLOCK.get();
        var stack = block.asItem().getDefaultInstance();
        var timed = CBCItems.TIMED_FUZE.asStack();
        timed.set(CBCDataComponents.FUZE_TIMER, 2);
        stack.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(timed)));
        var observer = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ShellObserver"));
        observer.setPos(origin.add(0, 6, 0));
        var packets = new ArrayList<CustomPacketPayload>();
        AudioObserver.capture(observer, packets::add);
        var target = EntityType.RAVAGER.create(level);
        target.setPos(origin.add(2, 0, 0));
        level.addFreshEntity(target);
        level.players().add(observer);
        FuzedBigCannonProjectile shot = null;
        try {
            level.setBlockAndUpdate(glass, Blocks.GLASS.defaultBlockState());
            if (cannon) {
                var load = block.getHandloadingInfo(stack, BlockPos.ZERO, Direction.UP, level.registryAccess());
                shot = (FuzedBigCannonProjectile) block.getProjectile(level, List.of(load));
                shot.setPos(origin);
                shot.setChargePower(1);
                shot.shoot(0, 1, 0, 1, 0);
                level.addFreshEntity(shot);
            } else {
                var launch = StratagemLaunchSpec.DEFAULT.withLaunchParameters(32, 0, 1, 0).withExplosionSound(override);
                test.assertTrue(CbcProjectileLauncher.launch(level, stack, origin, origin.add(0, 8, 0), launch, null)
                        == CbcProjectileLaunchResult.SUCCESS, "stratagem launch");
                shot = level.getEntitiesOfClass(He120mmShellProjectile.class, AABB.ofSize(origin, 1, 1, 1)).getFirst();
            }
            for (int i = 0; i < 5 && !shot.isRemoved(); ++i) shot.tick();
            test.assertTrue(shot.isRemoved() && level.isEmptyBlock(glass) && target.getHealth() < target.getMaxHealth(),
                    "CBC timed detonation, crater and entity damage");
            var sounds = packets.stream().filter(ClientboundStratagemWorldSoundPacket.class::isInstance)
                    .map(ClientboundStratagemWorldSoundPacket.class::cast).toList();
            var nativeBlasts = packets.stream().filter(p -> p instanceof CBCNeoForgePacket c
                    && c.pkt() instanceof ClientboundCBCExplodePacket blast && blast.explosionType() == ClientboundCBCExplodePacket.ExplosionType.SHELL).count();
            var effects = packets.stream().filter(He120mmExplosionPacket.class::isInstance).map(He120mmExplosionPacket.class::cast).toList();
            if (vanilla) {
                test.assertTrue(sounds.isEmpty() && effects.isEmpty() && nativeBlasts == 1, "vanilla uses CBC's audible SHELL packet");
            } else {
                test.assertTrue(sounds.size() == 1 && sounds.getFirst().sound().equals(override.orElse(CBCStratagems.id("impact_120mm")))
                        && sounds.getFirst().profile() == WorldSoundCurve.HEAVY, "one matching HEAVY cue: " + sounds);
                test.assertTrue(nativeBlasts == 0 && effects.size() == 1
                        && effects.getFirst().explosion().explosionType() == ClientboundCBCExplodePacket.ExplosionType.SHELL
                        && effects.getFirst().explosion().toBlow().contains(glass), "one full shell effect, no audible CBC packet");
            }
        } finally {
            if (shot != null) shot.discard();
            target.discard();
            level.players().remove(observer);
            level.removeBlock(glass, false);
        }
    }
}
