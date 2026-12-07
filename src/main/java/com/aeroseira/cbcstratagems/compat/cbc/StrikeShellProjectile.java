package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.destruction.StrikeDestructionManager;
import com.aeroseira.cbcstratagems.destruction.RailcannonDestruction;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonCommonShellProperties;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonFuzePropertiesComponent;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonProjectilePropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.EntityDamagePropertiesComponent;

final class StrikeShellProjectile extends FuzedBigCannonProjectile {
    private final CbcStrikeShells.Shell shell;
    private boolean spent;

    StrikeShellProjectile(EntityType<? extends StrikeShellProjectile> type, Level level, CbcStrikeShells.Shell shell) {
        super(type, level);
        this.shell = shell;
    }

    @Override
    public void shoot(double x, double y, double z, float velocity, float spread) {
        if (shell.preset == StrikeImpactVfxPreset.RAILCANNON)
            RailcannonDestruction.recordOrigin(this, position());
        super.shoot(x, y, z, velocity, spread);
    }

    @Override
    protected ImpactResult calculateBlockPenetration(ProjectileContext context, BlockState state, BlockHitResult hit) {
        var modifiers = (CbcLaunchModifiers) (Object) this;
        var effect = modifiers.cbcStratagems$impactEffect();
        if (shell.preset == StrikeImpactVfxPreset.RAILCANNON) {
            // The rail impact owns its default particles and sound. A custom volley can opt in.
            stoppedBlockHit(context, state, hit, effect == StratagemImpactEffect.SPARKS);
            detonate(hit.getLocation());
            return new ImpactResult(ImpactResult.KinematicOutcome.STOP, true);
        }
        var ballistics = modifiers.cbcStratagems$ballistics(getBallisticProperties());
        if (ballistics.penetration() > 0 && ballistics.durabilityMass() > 0)
            return super.calculateBlockPenetration(context, state, hit);

        stoppedBlockHit(context, state, hit, effect != StratagemImpactEffect.NONE);
        // A contact shell with CBC's impact fuze fires on its first solid face.
        // Other fuzes still decide whether to fire, including delayed and timed fuzes.
        var stop = new ImpactResult(ImpactResult.KinematicOutcome.STOP, false);
        if (canDetonate(fuze -> fuze == CBCItems.IMPACT_FUZE.get())) {
            detonate(hit.getLocation());
            return new ImpactResult(stop.kinematics(), true);
        }
        return new ImpactResult(stop.kinematics(), onImpact(hit, stop, context));
    }

    private void stoppedBlockHit(ProjectileContext context, BlockState state, BlockHitResult hit, boolean playEffect) {
        var motion = getDeltaMovement();
        CbcStoppedBlockHit.apply(this, context, state, hit, motion.add(getForces(position(), motion)).reverse(), playEffect);
    }

    @Override
    protected boolean onHitEntity(Entity target, ProjectileContext context) {
        if (shell.preset != StrikeImpactVfxPreset.RAILCANNON) return super.onHitEntity(target, context);
        Vec3 here = position();
        Vec3 aim = target.getBoundingBox().getCenter();
        Vec3 direction = getDeltaMovement().normalize();
        detonate(here.add(direction.scale(aim.subtract(here).dot(direction))));
        return true;
    }

    @Override
    protected boolean onImpact(net.minecraft.world.phys.HitResult hit, ImpactResult result, ProjectileContext context) {
        if (shell.preset == StrikeImpactVfxPreset.SUPER_HEAVY && canDetonate(fuze -> fuze == CBCItems.DELAYED_IMPACT_FUZE.get()))
            ProjectileAudio.defaultHeavyContact(this, hit.getLocation());
        else if (shell.preset == StrikeImpactVfxPreset.FISSION && canDetonate(fuze -> fuze == CBCItems.DELAYED_IMPACT_FUZE.get()))
            ProjectileAudio.defaultHellbombContact(this, hit.getLocation());
        return super.onImpact(hit, result, context);
    }

    @Override
    protected void detonate(Position pos) {
        if (!(level() instanceof ServerLevel level)) return;
        if (shell.preset == StrikeImpactVfxPreset.RAILCANNON) {
            if (spent) return;
            spent = true;
        }
        var center = new Vec3(pos.x(), pos.y(), pos.z());
        var preset = shell.preset;
        if (!StrikeDestructionManager.trigger(level, center, preset, this, getOwner())) {
            if (preset.tactical()) {
                StrikeDestructionManager.previewTactical(level, center, preset, this);
                return;
            }
            float clearance = (float) StrikeGroundContact.clearance(level, center, 2 * preset.ring);
            new ClientboundStratagemImpactFxPacket(center.x, center.y, center.z, preset.intensity, preset,
                    -1, 0, 1, 0, clearance, ProjectileAudio.explosion(this)).broadcast(level);
        }
        // CBC owns removal in the impact, clip and tick paths that invoked this callback.
    }

    @Override
    public BlockState getRenderedBlockState() {
        return shell.block.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH)
                .setValue(StrikeShellBlock.IN_FLIGHT, true);
    }

    private BigCannonCommonShellProperties properties() {
        return CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE.getPropertiesOf(this);
    }

    @Override
    protected BigCannonFuzePropertiesComponent getFuzeProperties() {
        return properties().fuze();
    }

    @Override
    protected BigCannonProjectilePropertiesComponent getBigCannonProjectileProperties() {
        return properties().bigCannonProperties();
    }

    @Override
    public EntityDamagePropertiesComponent getDamageProperties() {
        return properties().damage();
    }

    @Override
    protected BallisticPropertiesComponent getBallisticProperties() {
        return properties().ballistics();
    }
}
