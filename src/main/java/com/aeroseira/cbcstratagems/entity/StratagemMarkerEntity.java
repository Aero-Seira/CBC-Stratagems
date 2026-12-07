package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileLaunchResult;
import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileLauncher;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import com.aeroseira.cbcstratagems.player.PlayerStratagemDataManager;
import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemEnvironment;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireSchedule;
import com.aeroseira.cbcstratagems.stratagem.StratagemOriginLock;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingType;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class StratagemMarkerEntity extends Entity {
    // Vanilla delivers entity events before the subsequent tracking removal, even within one client tick.
    private static final byte ARRIVED_EVENT = 64;
    public static final int ARRIVAL_HOLD_TICKS = 20;
    private static final EntityDataAccessor<Integer> DATA_ARRIVAL_TICKS = SynchedEntityData.defineId(
            StratagemMarkerEntity.class, EntityDataSerializers.INT);
    public static final int BEAM_HEIGHT = 256;
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER = SynchedEntityData.defineId(
            StratagemMarkerEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Long> DATA_LOCK_STARTED = SynchedEntityData.defineId(
            StratagemMarkerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> DATA_LOCK_SHOT = SynchedEntityData.defineId(
            StratagemMarkerEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<String> DATA_STRATAGEM_ID = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_REMAINING_TICKS = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTIVE_REMAINING_TICKS = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> DATA_LOCKED_ENTITY_ID = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_TOTAL_COUNTDOWN_TICKS = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_AUTO_LOCK_ACTIVE = SynchedEntityData.defineId(StratagemMarkerEntity.class, EntityDataSerializers.BOOLEAN);

    // A single atomic update preserves all three doubles, even near the world border.
    private static final EntityDataAccessor<CompoundTag> DATA_LOCK_ORIGIN = SynchedEntityData.defineId(
            StratagemMarkerEntity.class, EntityDataSerializers.COMPOUND_TAG);

    private static final String STRATAGEM_ID_KEY = "stratagem_id";
    private static final String OWNER_UUID_KEY = "owner_uuid";
    private static final String FIRE_PLAN_SNAPSHOT_KEY = "fire_plan_snapshot";
    private static final String REMAINING_TICKS_KEY = "remaining_ticks";
    private static final String ACTIVE_REMAINING_TICKS_KEY = "active_remaining_ticks";
    private static final String COOLDOWN_STARTED_KEY = "cooldown_started";
    private static final String ENVIRONMENT_CHECKED_KEY = "environment_checked";
    private static final String STRIKE_STARTED_KEY = "strike_started";
    private static final String FIRE_TICK_KEY = "fire_tick";
    private static final String NEXT_SCHEDULED_SHOT_INDEX_KEY = "next_scheduled_shot_index";
    private static final String BEAM_DISCARD_GAME_TIME_KEY = "beam_discard_game_time";

    private ResourceLocation stratagemId;
    private UUID ownerUuid;
    private float throwerYaw;
    private StratagemFirePlan firePlanSnapshot;
    private int remainingTicks;
    private int totalCountdownTicks;
    private List<StratagemFireSchedule.ScheduledShot> scheduledShots;
    private StratagemTargetingSpec trackedSpec;
    private int nextLockIndex;
    private UUID pendingLockTarget;
    private int activeRemainingTicks;
    private int arrivalHold = -1;
    private record SoundCue(int tick, ResourceLocation sound, StratagemFireSchedule.ScheduledShot shot, boolean fire) {
        WorldSoundCurve profile() {
            return fire ? WorldSoundCurve.FIRE : WorldSoundCurve.INCOMING;
        }
    }
    private List<SoundCue> soundCues = List.of();
    private int nextCue;
    // Origins shared across a cue and its launch, including markers saved between them.
    private final Map<Integer, Vec3> firedOrigins = new HashMap<>();
    public long lockStarted() { return entityData.get(DATA_LOCK_STARTED); }
    public int lockShot() { return entityData.get(DATA_LOCK_SHOT); }
    public boolean belongsTo(UUID player) { return entityData.get(DATA_OWNER).filter(player::equals).isPresent(); }
    private boolean cooldownStarted;
    private boolean environmentChecked;
    private boolean strikeStarted;
    // elapsedTicks is the next timeline tick to dispatch. All cursors point at unplayed events.
    private int elapsedTicks;
    private int[] volleyTravel = {};
    // An origin shared across an area or moving path can have a different flight time on every shot.
    private record PlannedPath(Vec3 origin, Vec3 target, int travelTicks) {}
    private final Map<Integer, PlannedPath> plannedPaths = new HashMap<>();
    private int maxImpactTick;
    private int legacyFiredCount;
    private int legacyRemaining = -1;
    private int legacyFireTick;
    private int nextScheduledShotIndex;
    private long beamDiscardGameTime;
    private int preparedShot = -1;
    private Vec3 syncedLockOrigin;
    private Vec3 strikeOrigin;
    private final Map<Integer, Vec3> volleyOrigins = new HashMap<>();
    private long lastSoundTick = Long.MIN_VALUE;
    private record Voice(ResourceLocation sound, WorldSoundCurve profile) {}
    private final Set<Voice> playedSounds = new HashSet<>();

    public StratagemMarkerEntity(EntityType<? extends StratagemMarkerEntity> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public void configure(ResourceLocation stratagemId, UUID ownerUuid, Vec3 position, float throwerYaw) {
        this.stratagemId = stratagemId;
        this.ownerUuid = ownerUuid;
        this.throwerYaw = throwerYaw;
        this.setPos(position.x(), position.y(), position.z());
        // 快照 countdown 与 fire plan，避免信标落地后 /reload 混入新旧配置。
        StratagemRegistry.get(stratagemId).ifPresent(definition -> {
            this.totalCountdownTicks = this.remainingTicks = definition.countdownTicks();
            this.scheduledShots = null;
            this.firePlanSnapshot = definition.firePlan();
            // The spawn packet can reach the client before the first server tick prepares an origin.
            entityData.set(DATA_AUTO_LOCK_ACTIVE, firePlanSnapshot.volleys().stream()
                    .anyMatch(entry -> entry.targeting().type() == StratagemTargetingType.AUTO_LOCK));
        });
        syncData();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_ARRIVAL_TICKS, 0);
        builder.define(DATA_OWNER, Optional.empty());
        builder.define(DATA_LOCK_SHOT, -1);
        builder.define(DATA_LOCK_STARTED, -1L);
        builder.define(DATA_LOCK_ORIGIN, new CompoundTag());
        builder.define(DATA_STRATAGEM_ID, "");
        builder.define(DATA_REMAINING_TICKS, 0);
        builder.define(DATA_LOCKED_ENTITY_ID, -1);
        builder.define(DATA_AUTO_LOCK_ACTIVE, false);
        builder.define(DATA_TOTAL_COUNTDOWN_TICKS, 0);
        builder.define(DATA_ACTIVE_REMAINING_TICKS, 0);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        Optional<StratagemDefinition> definition = stratagemId == null ? Optional.empty() : StratagemRegistry.get(stratagemId);
        if (definition.isEmpty()) {
            this.discard();
            return;
        }
        StratagemFirePlan firePlan = firePlanSnapshot != null ? firePlanSnapshot : definition.get().firePlan();

        if (!validateEnvironment(serverLevel, firePlan)) {
            return;
        }
        if (scheduledShots == null) prepareTimeline(serverLevel, firePlan);
        int timeline = elapsedTicks - firstImpactElapsed();
        remainingTicks = Math.max(0, totalCountdownTicks - elapsedTicks);
        int arrival = remainingTicks == 0 && timeline < 0 ? arrivalHold + timeline + 1 : 0;
        entityData.set(DATA_ARRIVAL_TICKS, arrival);
        activeRemainingTicks = timeline < 0 ? 0 : Math.max(0, maxImpactTick - timeline);
        entityData.set(DATA_TOTAL_COUNTDOWN_TICKS, totalCountdownTicks);
        entityData.set(DATA_REMAINING_TICKS, remainingTicks);
        entityData.set(DATA_ACTIVE_REMAINING_TICKS, activeRemainingTicks);
        restoreLockTarget(serverLevel);
        if (nextLockIndex < scheduledShots.size()) {
            var nextLock = scheduledShots.get(nextLockIndex);
            var target = track(serverLevel, nextLock.entry().targeting(), nextLockIndex);
            prepareShot(serverLevel, nextLock, aimPoint(target), nextLockIndex);
        }
        startCooldownIfNeeded(serverLevel, definition.get());
        if (!strikeStarted) {
            strikeStarted = true;
            notifyStrikeStart(serverLevel, definition.get());
        }
        while (nextScheduledShotIndex < scheduledShots.size()) {
            var shot = scheduledShots.get(nextScheduledShotIndex);
            if (launchTick(shot) > timeline) break;
            fireArtilleryShot(serverLevel, definition.get(), shot);
            nextScheduledShotIndex++;
            if (shot.entry().targeting().type() == StratagemTargetingType.AUTO_LOCK) {
                trackedSpec = null;
                entityData.set(DATA_LOCK_SHOT, -1);
                entityData.set(DATA_LOCK_STARTED, -1L);
                advanceLockIndex();
            }
        }
        while (nextCue < soundCues.size() && soundCues.get(nextCue).tick() <= timeline) {
            var cue = soundCues.get(nextCue++);
            Vec3 at = cuePosition(serverLevel, cue);
            if (at != null) playFireSound(serverLevel, at, cue.sound(), cue.profile());
        }
        beamDiscardGameTime = serverLevel.getGameTime() + maxImpactTick - timeline;
        elapsedTicks++;
        if (arrival == 1 || (arrivalHold == 0 && timeline == 0)) serverLevel.broadcastEntityEvent(this, ARRIVED_EVENT);
        if (timeline >= maxImpactTick) {
            // Positive offsets can outlive the visible beacon, including across a world save.
            record Playback(int tick, Voice voice) {}
            var scheduled = new HashSet<Playback>();
            while (nextCue < soundCues.size()) {
                var cue = soundCues.get(nextCue++);
                Vec3 at = cuePosition(serverLevel, cue);
                if (at != null && scheduled.add(new Playback(cue.tick(), new Voice(cue.sound(), cue.profile()))))
                    DelayedStrikeSounds.enqueue(serverLevel, beamDiscardGameTime + cue.tick() - timeline,
                            at, cue.sound(), cue.profile());
            }
            discard();
        }
    }

    private void advanceLockIndex() {
        nextLockIndex = Math.max(nextLockIndex, nextScheduledShotIndex);
        while (nextLockIndex < scheduledShots.size()
                && scheduledShots.get(nextLockIndex).entry().targeting().type() != StratagemTargetingType.AUTO_LOCK) {
            nextLockIndex++;
        }
        if (nextScheduledShotIndex < scheduledShots.size() && nextLockIndex == scheduledShots.size()) {
            pendingLockTarget = null;
            entityData.set(DATA_AUTO_LOCK_ACTIVE, false);
            entityData.set(DATA_LOCKED_ENTITY_ID, -1);
        }
    }

    private int firstImpactElapsed() {
        return totalCountdownTicks + arrivalHold;
    }

    private Vec3 cuePosition(ServerLevel level, SoundCue cue) {
        if (!cue.fire()) return position();
        var shot = cue.shot();
        if (cue.tick() >= launchTick(shot)) return firedOrigins.remove(shot.order());
        var path = plannedPaths.get(shot.order());
        if (path != null) return path.origin();
        if (nextLockIndex < scheduledShots.size() && scheduledShots.get(nextLockIndex).order() == shot.order()
                && lockOrigin() != null) return lockOrigin();
        // Another lock can still be active when a later shot emits its early cue.
        return firedOrigins.computeIfAbsent(shot.order(), ignored -> spawnForShot(level, shot, position()));
    }

    private StratagemFireSchedule.AudioTicks audioTicks(StratagemFireSchedule.ScheduledShot shot) {
        return StratagemFireSchedule.audioTicks(-firstImpactElapsed(), launchTick(shot), shot.fireTick(), shot.entry().launch());
    }

    private int launchTick(StratagemFireSchedule.ScheduledShot shot) {
        return Math.max(-firstImpactElapsed(), idealLaunchTick(shot));
    }

    private int idealLaunchTick(StratagemFireSchedule.ScheduledShot shot) {
        PlannedPath path = plannedPaths.get(shot.order());
        return shot.fireTick() - (path == null ? volleyTravel[shot.volleyIndex()] : path.travelTicks());
    }

    private static boolean oncePerPass(ResourceLocation id) {
        return id.equals(ModSoundEvents.EAGLE_ENGINE.getId()) || id.equals(ModSoundEvents.EAGLE_FLYBY.getId());
    }

    private void planVariablePaths(ServerLevel level, List<StratagemFireSchedule.ScheduledShot> impacts) {
        // An AUTO_LOCK origin must stay live until acquisition. Other shared origins can be resolved
        // in impact order before launch times are sorted, including the first target's random scatter.
        boolean liveShared = impacts.stream().anyMatch(s -> s.entry().launch().originLock() == StratagemOriginLock.STRIKE
                && s.entry().targeting().type() == StratagemTargetingType.AUTO_LOCK);
        for (var shot : impacts) {
            var entry = shot.entry();
            var lock = entry.launch().originLock();
            if (entry.targeting().type() == StratagemTargetingType.AUTO_LOCK || (liveShared && lock == StratagemOriginLock.STRIKE))
                continue;
            boolean needsSoundOrigin = entry.launch().fireSound().isPresent() && (entry.launch().fireSoundOffsetTicks() < 0 || entry.launch().incomingSound().isPresent());
            if (lock == StratagemOriginLock.NONE && entry.launch().spawnScatter() == 0 && !needsSoundOrigin) continue;
            Vec3 target = entry.targeting().targetPosition(level, position(), shot, owner(level), throwerYaw);
            Vec3 origin = spawnForShot(level, shot, target);
            if (origin == null) continue;
            int travel = CbcProjectileLauncher.estimateTravelTicks(level, entry.projectileStack(), entry.launch(), origin, target);
            plannedPaths.put(shot.order(), new PlannedPath(origin, target, travel));
        }
    }

    private void prepareTimeline(ServerLevel level, StratagemFirePlan plan) {
        var impacts = StratagemFireSchedule.schedule(plan);
        if (volleyTravel.length != plan.volleys().size()) {
            volleyTravel = new int[plan.volleys().size()];
            planVariablePaths(level, impacts);
            Vec3 shared = null;
            for (var shot : impacts) {
                int index = shot.volleyIndex();
                if (volleyTravel[index] != 0 || plannedPaths.containsKey(shot.order())) continue;
                var entry = shot.entry();
                Vec3 origin = resolveOrigin(level, entry, position());
                if (origin == null) origin = position().add(0, entry.launch().spawnHeight(), entry.trajectory().spawnDistance());
                if (entry.launch().originLock() == StratagemOriginLock.STRIKE) {
                    if (shared == null) shared = origin;
                    origin = shared;
                }
                volleyTravel[index] = CbcProjectileLauncher.estimateTravelTicks(level, entry.projectileStack(), entry.launch(), origin, position());
            }
        }
        maxImpactTick = impacts.isEmpty() ? 0 : impacts.getLast().fireTick();
        if (arrivalHold < 0) arrivalHold = totalCountdownTicks == 0 ? 0 : ARRIVAL_HOLD_TICKS;
        if (arrivalHold == 0) {
            // Instant definitions launch their earliest shot immediately and track its actual travel.
            int requiredLead = impacts.stream().mapToInt(shot -> -idealLaunchTick(shot)).max().orElse(0);
            totalCountdownTicks = Math.max(totalCountdownTicks, requiredLead);
        }
        boolean migrating = legacyRemaining >= 0;
        if (migrating) {
            legacyFiredCount = Math.clamp(nextScheduledShotIndex, 0, impacts.size());
            nextScheduledShotIndex = 0;
            preparedShot = -1;
            elapsedTicks = Math.max(0, totalCountdownTicks - legacyRemaining + legacyFireTick);
            legacyRemaining = -1;
        }
        var launches = new ArrayList<>(impacts.subList(Math.min(legacyFiredCount, impacts.size()), impacts.size()));
        // Stable ordering preserves sub-tick ordering when launches coincide.
        launches.sort(Comparator.comparingInt(this::launchTick));
        scheduledShots = launches;
        nextLockIndex = nextScheduledShotIndex;
        advanceLockIndex();
        var cues = new ArrayList<SoundCue>();
        int start = -firstImpactElapsed();
        for (var shot : launches) {
            var launch = shot.entry().launch();
            var ticks = audioTicks(shot);
            launch.fireSound().filter(id -> shot.shotIndex() == 0 || !oncePerPass(id)).ifPresent(id ->
                    cues.add(new SoundCue(ticks.fire(), id, shot, true)));
            launch.incomingSound().filter(id -> !oncePerPass(id) || (shot.shotIndex() == 0
                    && launch.fireSound().filter(id::equals).isEmpty())).ifPresent(id ->
                    cues.add(new SoundCue(ticks.incoming(), id, shot, false)));
        }
        cues.sort(Comparator.comparingInt(SoundCue::tick));
        soundCues = cues;
        nextCue = 0;
        while (nextCue < cues.size() && cues.get(nextCue).tick() < elapsedTicks + start) nextCue++;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        ResourceLocation.read(compound.getString(STRATAGEM_ID_KEY)).result().ifPresent(id -> stratagemId = id);
        if (compound.hasUUID(OWNER_UUID_KEY)) {
            ownerUuid = compound.getUUID(OWNER_UUID_KEY);
        }
        throwerYaw = compound.getFloat(StratagemBeaconProjectile.THROWER_YAW_KEY);
        firePlanSnapshot = null;
        if (compound.contains(FIRE_PLAN_SNAPSHOT_KEY)) {
            var decoded = StratagemFirePlan.CODEC.parse(NbtOps.INSTANCE, compound.get(FIRE_PLAN_SNAPSHOT_KEY));
            decoded.error().ifPresent(error -> CBCStratagems.LOGGER.warn("Failed to decode fire plan snapshot for {}: {}", stratagemId, error.message()));
            firePlanSnapshot = decoded.result().orElse(null);
        }
        remainingTicks = compound.getInt(REMAINING_TICKS_KEY);
        totalCountdownTicks = compound.contains("total_countdown_ticks") ? compound.getInt("total_countdown_ticks")
                : stratagemId == null ? remainingTicks : StratagemRegistry.get(stratagemId).map(StratagemDefinition::countdownTicks).orElse(remainingTicks);
        plannedPaths.clear();
        for (Tag tag : compound.getList("planned_paths", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag)tag;
            var origin = readOrigin(saved, "origin");
            var target = readOrigin(saved, "target");
            if (origin.isPresent() && target.isPresent())
                plannedPaths.put(saved.getInt("order"), new PlannedPath(origin.get(), target.get(), saved.getInt("travel")));
        }
        scheduledShots = null;
        activeRemainingTicks = compound.getInt(ACTIVE_REMAINING_TICKS_KEY);
        entityData.set(DATA_LOCK_STARTED, compound.contains("lock_started") ? compound.getLong("lock_started") : -1L);
        entityData.set(DATA_LOCK_SHOT, compound.contains("lock_shot") ? compound.getInt("lock_shot") : -1);
        // In-flight pre-R12 markers keep their established impact clock.
        arrivalHold = compound.contains("arrival_hold") ? compound.getInt("arrival_hold")
                : compound.getInt("elapsed_ticks") > 0 ? 0 : -1;
        entityData.set(DATA_ARRIVAL_TICKS, compound.getInt("arrival_ticks"));
        firedOrigins.clear();
        for (Tag tag : compound.getList("pending_fire_origins", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag)tag;
            readOrigin(saved, "pos").ifPresent(pos -> firedOrigins.put(saved.getInt("order"), pos));
        }
        cooldownStarted = compound.getBoolean(COOLDOWN_STARTED_KEY);
        environmentChecked = compound.getBoolean(ENVIRONMENT_CHECKED_KEY);
        strikeStarted = compound.getBoolean(STRIKE_STARTED_KEY);
        volleyTravel = compound.getIntArray("volley_travel_ticks");
        elapsedTicks = compound.getInt("elapsed_ticks");
        legacyRemaining = compound.contains("elapsed_ticks") ? -1 : remainingTicks;
        legacyFireTick = compound.getInt(FIRE_TICK_KEY);
        legacyFiredCount = compound.getInt("legacy_fired_count");
        nextScheduledShotIndex = compound.getInt(NEXT_SCHEDULED_SHOT_INDEX_KEY);
        beamDiscardGameTime = compound.getLong(BEAM_DISCARD_GAME_TIME_KEY);
        strikeOrigin = readOrigin(compound, "strike_origin").orElse(null);
        preparedShot = compound.contains("prepared_shot") ? compound.getInt("prepared_shot") : -1;
        entityData.set(DATA_LOCK_ORIGIN, compound.getCompound("lock_origin").copy());
        volleyOrigins.clear();
        ListTag origins = compound.getList("volley_origins", Tag.TAG_COMPOUND);
        for (int i = 0; i < origins.size(); i++) {
            CompoundTag saved = origins.getCompound(i);
            readOrigin(saved, "origin").ifPresent(origin -> volleyOrigins.put(saved.getInt("volley"), origin));
        }
        trackedSpec = null;
        entityData.set(DATA_LOCKED_ENTITY_ID, -1);
        pendingLockTarget = compound.hasUUID("lock_target") ? compound.getUUID("lock_target") : null;
        if (level() instanceof ServerLevel serverLevel) restoreLockTarget(serverLevel);
        if (compound.contains("auto_lock_active")) {
            entityData.set(DATA_AUTO_LOCK_ACTIVE, compound.getBoolean("auto_lock_active"));
        } else if (firePlanSnapshot != null && level() instanceof ServerLevel serverLevel) {
            // Older saves contain the prepared origin and launch cursor, but no visual-mode flag.
            if (volleyTravel.length == firePlanSnapshot.volleys().size() && arrivalHold >= 0) {
                prepareTimeline(serverLevel, firePlanSnapshot);
                entityData.set(DATA_AUTO_LOCK_ACTIVE, nextLockIndex < scheduledShots.size()
                        || (preparedShot >= 0 && preparedShot == scheduledShots.size() - 1 && lockOrigin() != null));
            } else {
                entityData.set(DATA_AUTO_LOCK_ACTIVE, firePlanSnapshot.volleys().stream()
                        .anyMatch(entry -> entry.targeting().type() == StratagemTargetingType.AUTO_LOCK));
            }
        }
        syncData();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        if (stratagemId != null) {
            compound.putString(STRATAGEM_ID_KEY, stratagemId.toString());
        }
        if (ownerUuid != null) {
            compound.putUUID(OWNER_UUID_KEY, ownerUuid);
        }
        compound.putFloat(StratagemBeaconProjectile.THROWER_YAW_KEY, throwerYaw);
        if (firePlanSnapshot != null) {
            var encoded = StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, firePlanSnapshot);
            encoded.error().ifPresent(error -> CBCStratagems.LOGGER.warn("Failed to encode fire plan snapshot for {}: {}", stratagemId, error.message()));
            encoded.result().ifPresent(tag -> compound.put(FIRE_PLAN_SNAPSHOT_KEY, tag));
        }
        compound.putInt("total_countdown_ticks", totalCountdownTicks);
        compound.putInt(REMAINING_TICKS_KEY, remainingTicks);
        compound.putInt(ACTIVE_REMAINING_TICKS_KEY, activeRemainingTicks);
        compound.putInt("arrival_hold", arrivalHold);
        compound.putInt("arrival_ticks", arrivalTicks());
        if (!firedOrigins.isEmpty()) {
            var origins = new ListTag();
            firedOrigins.forEach((order, pos) -> {
                var saved = new CompoundTag();
                saved.putInt("order", order);
                saved.put("pos", newDoubleList(pos.x, pos.y, pos.z));
                origins.add(saved);
            });
            compound.put("pending_fire_origins", origins);
        }
        var target = lockedEntity();
        if (target != null) compound.putUUID("lock_target", target.getUUID());
        else if (pendingLockTarget != null) compound.putUUID("lock_target", pendingLockTarget);
        compound.putBoolean("auto_lock_active", isAutoLockActive());
        compound.putLong("lock_started", lockStarted());
        compound.putInt("lock_shot", lockShot());
        compound.putBoolean(COOLDOWN_STARTED_KEY, cooldownStarted);
        compound.putBoolean(ENVIRONMENT_CHECKED_KEY, environmentChecked);
        compound.putBoolean(STRIKE_STARTED_KEY, strikeStarted);
        if (legacyRemaining < 0) {
            compound.putInt("elapsed_ticks", elapsedTicks);
            compound.putIntArray("volley_travel_ticks", volleyTravel);
            compound.putInt("legacy_fired_count", legacyFiredCount);
        } else {
            compound.putInt(FIRE_TICK_KEY, legacyFireTick);
        }
        compound.putInt(NEXT_SCHEDULED_SHOT_INDEX_KEY, nextScheduledShotIndex);
        compound.putLong(BEAM_DISCARD_GAME_TIME_KEY, beamDiscardGameTime);
        if (preparedShot >= 0 && lockOrigin() != null) {
            compound.putInt("prepared_shot", preparedShot);
            compound.put("lock_origin", entityData.get(DATA_LOCK_ORIGIN).copy());
        }
        if (!plannedPaths.isEmpty()) {
            var paths = new ListTag();
            plannedPaths.forEach((order, path) -> {
                var saved = new CompoundTag();
                saved.putInt("order", order);
                saved.putInt("travel", path.travelTicks());
                saved.put("origin", newDoubleList(path.origin.x, path.origin.y, path.origin.z));
                saved.put("target", newDoubleList(path.target.x, path.target.y, path.target.z));
                paths.add(saved);
            });
            compound.put("planned_paths", paths);
        }
        if (strikeOrigin != null) compound.put("strike_origin", newDoubleList(strikeOrigin.x, strikeOrigin.y, strikeOrigin.z));
        if (!volleyOrigins.isEmpty()) {
            ListTag origins = new ListTag();
            volleyOrigins.forEach((index, origin) -> {
                CompoundTag saved = new CompoundTag();
                saved.putInt("volley", index);
                saved.put("origin", newDoubleList(origin.x, origin.y, origin.z));
                origins.add(saved);
            });
            compound.put("volley_origins", origins);
        }
    }

    private static Optional<Vec3> readOrigin(CompoundTag tag, String key) {
        ListTag coords = tag.getList(key, Tag.TAG_DOUBLE);
        return coords.size() == 3 ? Optional.of(new Vec3(coords.getDouble(0), coords.getDouble(1), coords.getDouble(2)))
                : Optional.empty();
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        var bounds = getBoundingBox().inflate(1, 0, 1);
        var target = lockedEntity();
        if (target != null) bounds = bounds.minmax(target.getBoundingBox().inflate(1));
        var origin = lockOrigin();
        if (isAutoLockActive() && origin != null) return bounds.minmax(new AABB(origin, origin).inflate(1));
        return bounds.expandTowards(0, BEAM_HEIGHT, 0);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        var target = lockedEntity();
        double range = BEAM_HEIGHT + (target == null ? 0 : target.distanceTo(this));
        if (isAutoLockActive() && lockOrigin() != null)
            range = Math.max(range, BEAM_HEIGHT + position().distanceTo(lockOrigin()));
        return distance < range * range;
    }

    private void startCooldownIfNeeded(ServerLevel level, StratagemDefinition definition) {
        if (cooldownStarted) {
            return;
        }
        cooldownStarted = true;

        ServerPlayer owner = owner(level);
        if (owner != null) {
            PlayerStratagemDataManager.applyCooldown(owner, definition.id(), definition.cooldownTicks());
        }
    }

    private boolean validateEnvironment(ServerLevel level, StratagemFirePlan firePlan) {
        if (environmentChecked) {
            return true;
        }
        environmentChecked = true;

        if (!StratagemEnvironment.allowsExternalStrike(level)) {
            denyStrike(level, Component.translatable("message.cbc_stratagems.input.no_sky"));
            return false;
        }

        StratagemEnvironment.ObstructionResult result = StratagemEnvironment.validateObstructions(level, this.position(), firePlan, throwerYaw);
        if (!result.terrainLoaded()) {
            denyStrike(level, Component.translatable("message.cbc_stratagems.strike.unloaded_area"));
            return false;
        }
        if (!result.clear()) {
            denyStrike(level, Component.translatable(
                    "message.cbc_stratagems.strike.obstructed",
                    result.obstructionBlocks(),
                    result.maxObstructionBlocks()
            ));
            return false;
        }

        return true;
    }

    private void denyStrike(ServerLevel level, Component message) {
        ServerPlayer owner = owner(level);
        if (owner != null) {
            owner.displayClientMessage(message, true);
            ClientboundStratagemUiSoundPacket.send(owner, ModSoundEvents.STRIKE_DENIED.getId(), .8F);
        }
        this.discard();
    }

    private void notifyStrikeStart(ServerLevel level, StratagemDefinition definition) {
        ServerPlayer owner = owner(level);
        if (owner != null) {
            owner.displayClientMessage(Component.translatable("message.cbc_stratagems.strike.started", definition.name()), true);
        }
    }

    private void fireArtilleryShot(ServerLevel level, StratagemDefinition definition, StratagemFireSchedule.ScheduledShot shot) {
        StratagemFireEntry entry = shot.entry();
        Vec3 targetPos, spawnPos;
        var launch = entry.launch();
        if (entry.targeting().type() == StratagemTargetingType.AUTO_LOCK) {
            targetPos = aimPoint(track(level, entry.targeting(), nextScheduledShotIndex));
            spawnPos = prepareShot(level, shot, targetPos, nextScheduledShotIndex);
            firedOrigins.remove(shot.order());
            // Positional scatter was sampled during countdown. An accurate lock has no angular jitter.
            if (launch.spread() != 0) launch = launch.withLaunchParameters(launch.spawnHeight(),
                    launch.spawnScatter(), launch.power(), 0);
        } else if (plannedPaths.containsKey(shot.order())) {
            var path = plannedPaths.get(shot.order());
            targetPos = path.target();
            spawnPos = path.origin();
        } else {
            targetPos = entry.targeting().targetPosition(level, position(), shot, owner(level), throwerYaw);
            spawnPos = firedOrigins.remove(shot.order());
            if (spawnPos == null) spawnPos = spawnForShot(level, shot, targetPos);
        }
        if (spawnPos == null || !StratagemEnvironment.loadedBetween(level, targetPos, spawnPos)) return;

        CbcProjectileLaunchResult result = CbcProjectileLauncher.launch(
                level,
                entry.projectileStack(),
                spawnPos,
                targetPos,
                launch,
                owner(level)
        );
        if (result != CbcProjectileLaunchResult.SUCCESS) {
            failLaunch(level, definition, entry, result);
            return;
        }

        if (launch.fireSound().isPresent() && (shot.shotIndex() == 0 || !oncePerPass(launch.fireSound().get()))
                && audioTicks(shot).fire() >= launchTick(shot))
            firedOrigins.put(shot.order(), spawnPos);

    }

    private Vec3 aimPoint(LivingEntity target) {
        return target == null ? position() : target.position().add(0, target.getBbHeight() * .5, 0);
    }

    @Override
    public void handleEntityEvent(byte event) {
        if (event == ARRIVED_EVENT) entityData.set(DATA_REMAINING_TICKS, 0);
        else super.handleEntityEvent(event);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> field) {
        super.onSyncedDataUpdated(field);
        if (field == DATA_LOCK_ORIGIN)
            syncedLockOrigin = readOrigin(entityData.get(DATA_LOCK_ORIGIN), "pos").orElse(null);
    }

    public Vec3 lockOrigin() {
        return syncedLockOrigin;
    }

    private Vec3 prepareShot(ServerLevel level, StratagemFireSchedule.ScheduledShot shot, Vec3 target, int index) {
        if (preparedShot == index && lockOrigin() != null) return lockOrigin();
        Vec3 spawn = firedOrigins.get(shot.order());
        if (spawn == null) spawn = spawnForShot(level, shot, target);
        var data = new CompoundTag();
        if (spawn != null) data.put("pos", newDoubleList(spawn.x, spawn.y, spawn.z));
        entityData.set(DATA_LOCK_ORIGIN, data);
        preparedShot = spawn == null ? -1 : index;
        return spawn;
    }

    private Vec3 spawnForShot(ServerLevel level, StratagemFireSchedule.ScheduledShot shot, Vec3 targetPos) {
        var entry = shot.entry();
        Vec3 baseOrigin = switch (entry.launch().originLock()) {
            case NONE -> resolveOrigin(level, entry, targetPos);
            case VOLLEY -> volleyOrigins.computeIfAbsent(shot.volleyIndex(), ignored -> resolveOrigin(level, entry, targetPos));
            case STRIKE -> {
                if (strikeOrigin == null) strikeOrigin = resolveOrigin(level, entry, targetPos);
                yield strikeOrigin;
            }
        };
        return baseOrigin == null ? null : baseOrigin.add(randomHorizontalOffset(level, entry.launch().spawnScatter()));
    }

    private Vec3 resolveOrigin(ServerLevel level, StratagemFireEntry entry, Vec3 target) {
        var path = StratagemEnvironment.resolveFirePath(level, target, entry, throwerYaw);
        if (!path.terrainLoaded()) return null;
        Vec3 offset = path.horizontalOffset();
        double y = Mth.clamp(target.y + entry.launch().spawnHeight(), level.getMinBuildHeight() + 1.0, level.getMaxBuildHeight() - 1.0);
        return new Vec3(target.x + offset.x, y, target.z + offset.z);
    }

    private void playFireSound(ServerLevel level, Vec3 spawn, ResourceLocation id, WorldSoundCurve profile) {
        if (lastSoundTick != level.getGameTime()) {
            lastSoundTick = level.getGameTime();
            playedSounds.clear();
        }
        if (playedSounds.add(new Voice(id, profile))) {
            DelayedStrikeSounds.play(level, spawn, id, profile);
        }
    }

    private Vec3 randomHorizontalOffset(ServerLevel level, double radius) {
        if (radius <= 0.0D) {
            return Vec3.ZERO;
        }

        double angle = level.random.nextDouble() * Math.PI * 2.0D;
        double distance = Math.sqrt(level.random.nextDouble()) * radius;
        return new Vec3(Math.cos(angle) * distance, 0.0D, Math.sin(angle) * distance);
    }

    private void failLaunch(
            ServerLevel level,
            StratagemDefinition definition,
            StratagemFireEntry entry,
            CbcProjectileLaunchResult result
    ) {
        CBCStratagems.LOGGER.warn("Failed to launch stratagem projectile for {} using {}: {}", definition.id(), entry.projectileStack().id(), result);
        ServerPlayer owner = owner(level);
        if (owner != null) {
            owner.displayClientMessage(Component.translatable("message.cbc_stratagems.strike.launch_failed", definition.name(), result.name()), true);
        }
    }

    private ServerPlayer owner(ServerLevel level) {
        return ownerUuid == null ? null : level.getServer().getPlayerList().getPlayer(ownerUuid);
    }

    public ResourceLocation stratagemId() {
        String encoded = this.getEntityData().get(DATA_STRATAGEM_ID);
        return encoded.isEmpty() ? null : ResourceLocation.parse(encoded);
    }

    public int arrivalTicks() { return entityData.get(DATA_ARRIVAL_TICKS); }

    public int remainingTicks() {
        return this.getEntityData().get(DATA_REMAINING_TICKS);
    }

    public int activeRemainingTicks() {
        return this.getEntityData().get(DATA_ACTIVE_REMAINING_TICKS);
    }

    public int totalCountdownTicks() { return entityData.get(DATA_TOTAL_COUNTDOWN_TICKS); }
    public int lockedEntityId() { return entityData.get(DATA_LOCKED_ENTITY_ID); }
    public boolean isAutoLockActive() { return entityData.get(DATA_AUTO_LOCK_ACTIVE); }

    public LivingEntity lockedEntity() {
        int id = lockedEntityId();
        return id >= 0 && level().getEntity(id) instanceof LivingEntity target && target.isAlive() ? target : null;
    }

    private void restoreLockTarget(ServerLevel level) {
        // A target can load after its marker and receive a different runtime ID.
        if (pendingLockTarget != null && level.getEntity(pendingLockTarget) instanceof LivingEntity target) {
            entityData.set(DATA_LOCKED_ENTITY_ID, target.isAlive() ? target.getId() : -1);
            pendingLockTarget = null;
        }
    }

    private LivingEntity track(ServerLevel level, StratagemTargetingSpec spec, int shot) {
        var current = spec.equals(trackedSpec) ? lockedEntity() : null;
        var target = spec.lockTarget(level, position(), ownerUuid, current);
        pendingLockTarget = null;
        trackedSpec = spec;
        entityData.set(DATA_AUTO_LOCK_ACTIVE, true);
        if (shot != lockShot()) entityData.set(DATA_LOCK_STARTED, -1L);
        entityData.set(DATA_LOCK_SHOT, shot);
        if (target != null && lockStarted() < 0) entityData.set(DATA_LOCK_STARTED, level.getGameTime());
        entityData.set(DATA_LOCKED_ENTITY_ID, target == null ? -1 : target.getId());
        return target;
    }

    private void syncData() {
        entityData.set(DATA_OWNER, Optional.ofNullable(ownerUuid));
        entityData.set(DATA_TOTAL_COUNTDOWN_TICKS, totalCountdownTicks);
        this.getEntityData().set(DATA_STRATAGEM_ID, stratagemId == null ? "" : stratagemId.toString());
        this.getEntityData().set(DATA_REMAINING_TICKS, remainingTicks);
        this.getEntityData().set(DATA_ACTIVE_REMAINING_TICKS, activeRemainingTicks);
    }
}
