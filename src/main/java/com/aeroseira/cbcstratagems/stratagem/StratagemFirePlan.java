package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * 火力计划：统一时间线模型，仅由一组齐射（volley）组成。
 * 开火时刻由 {@link StratagemFireSchedule} 唯一展开，服务端执行与客户端预览共用同一语义。
 *
 * JSON 规范格式为 {"volleys": [...]}；旧格式 {"type": ..., "phases": [...]} 与顶层 legacy "artillery"
 * 在 decode 时按旧执行语义逐 tick 等价转换（见 {@link JsonPlan#toPlan}）。
 */
public record StratagemFirePlan(List<StratagemFireEntry> volleys) {
    public static final Codec<StratagemFirePlan> CODEC = JsonPlan.CODEC.flatXmap(
            JsonPlan::toPlan,
            plan -> DataResult.success(JsonPlan.fromPlan(plan))
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemFirePlan> STREAM_CODEC =
            StratagemFireEntry.STREAM_CODEC.apply(ByteBufCodecs.list()).map(StratagemFirePlan::new, StratagemFirePlan::volleys);

    public StratagemFirePlan {
        volleys = List.copyOf(volleys);
    }

    public static StratagemFirePlan empty() {
        return new StratagemFirePlan(List.of());
    }

    /**
     * legacy "artillery" 列表转换：与旧 INSTANT 执行语义一致，
     * start_v = cursor；cursor += count * interval。
     */
    public static StratagemFirePlan legacy(List<StratagemArtilleryEntry> artillery) {
        List<StratagemFireEntry> volleys = new ArrayList<>();
        int cursor = 0;
        for (StratagemArtilleryEntry entry : artillery) {
            volleys.add(StratagemFireEntry.legacy(entry, cursor));
            cursor += Math.max(0, entry.count() * entry.intervalTicks());
        }
        return new StratagemFirePlan(volleys);
    }

    public StratagemFirePlan normalized() {
        return new StratagemFirePlan(volleys.stream().map(StratagemFireEntry::normalized).toList());
    }

    private record JsonPlan(
            Optional<List<StratagemFireEntry>> volleys,
            Optional<String> type,
            Optional<List<LegacyPhase>> phases
    ) {
        private static final Codec<JsonPlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StratagemFireEntry.CODEC.listOf().optionalFieldOf("volleys").forGetter(JsonPlan::volleys),
                Codec.STRING.optionalFieldOf("type").forGetter(JsonPlan::type),
                LegacyPhase.CODEC.listOf().optionalFieldOf("phases").forGetter(JsonPlan::phases)
        ).apply(instance, JsonPlan::new));

        private static JsonPlan fromPlan(StratagemFirePlan plan) {
            return new JsonPlan(Optional.of(plan.volleys()), Optional.empty(), Optional.empty());
        }

        private DataResult<StratagemFirePlan> toPlan() {
            if (volleys.isPresent() && phases.isPresent()) {
                return DataResult.error(() -> "fire_plan must not define both volleys and legacy phases");
            }
            if (volleys.isPresent()) {
                return DataResult.success(new StratagemFirePlan(volleys.get()));
            }
            if (phases.isPresent()) {
                return DataResult.success(expandLegacyPhases("fire_grid".equals(type.orElse("instant")), phases.get()));
            }
            return DataResult.error(() -> "fire_plan must define volleys or legacy phases");
        }

        /**
         * 旧 phases 格式按旧执行语义展开：
         * - fire_grid：iteration r 的基础时刻为 delay + r*iterationInterval，entry 在 iteration 内按局部游标顺序排布。
         *   折叠为每 entry 一个 volley：start = delay + 局部游标，repeat = iterations，repeatInterval = iterationInterval。
         * - instant（旧语义忽略 delay/iterations）：所有 entry 用单一全局游标顺序排布，start = 游标值。
         * 两种情况下游标都按 shots * shotIntervalTicks 推进，与旧实现逐 tick 一致。
         */
        private static StratagemFirePlan expandLegacyPhases(boolean fireGrid, List<LegacyPhase> phases) {
            List<StratagemFireEntry> expanded = new ArrayList<>();
            if (fireGrid) {
                for (LegacyPhase phase : phases) {
                    double localCursor = phase.delayTicks();
                    for (StratagemFireEntry entry : phase.entries()) {
                        expanded.add(entry.withTiming(
                                StratagemFireSchedule.dispatchTick(localCursor),
                                entry.shots(),
                                entry.shotIntervalTicks(),
                                Math.max(1, phase.iterations()),
                                phase.iterationIntervalTicks()
                        ));
                        localCursor += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                    }
                }
            } else {
                double cursor = 0;
                for (LegacyPhase phase : phases) {
                    for (StratagemFireEntry entry : phase.entries()) {
                        expanded.add(entry.withTiming(StratagemFireSchedule.dispatchTick(cursor), entry.shots(), entry.shotIntervalTicks(), 1, 0));
                        cursor += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                    }
                }
            }
            return new StratagemFirePlan(expanded);
        }
    }

    private record LegacyPhase(
            int delayTicks,
            int iterations,
            int iterationIntervalTicks,
            List<StratagemFireEntry> entries
    ) {
        private static final Codec<LegacyPhase> CODEC = JsonLegacyPhase.CODEC.flatXmap(
                JsonLegacyPhase::toPhase,
                phase -> DataResult.success(JsonLegacyPhase.fromPhase(phase))
        );

        private record JsonLegacyPhase(
                int delayTicks,
                int iterations,
                int iterationIntervalTicks,
                Optional<List<StratagemFireEntry>> elements,
                Optional<List<StratagemFireEntry>> entries
        ) {
            private static final Codec<JsonLegacyPhase> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.INT.optionalFieldOf("delay_ticks", 0).forGetter(JsonLegacyPhase::delayTicks),
                    Codec.INT.optionalFieldOf("iterations", 1).forGetter(JsonLegacyPhase::iterations),
                    Codec.INT.optionalFieldOf("iteration_interval_ticks", 0).forGetter(JsonLegacyPhase::iterationIntervalTicks),
                    StratagemFireEntry.CODEC.listOf().optionalFieldOf("elements").forGetter(JsonLegacyPhase::elements),
                    StratagemFireEntry.CODEC.listOf().optionalFieldOf("entries").forGetter(JsonLegacyPhase::entries)
            ).apply(instance, JsonLegacyPhase::new));

            private static JsonLegacyPhase fromPhase(LegacyPhase phase) {
                return new JsonLegacyPhase(
                        phase.delayTicks(),
                        phase.iterations(),
                        phase.iterationIntervalTicks(),
                        Optional.of(phase.entries()),
                        Optional.empty()
                );
            }

            private DataResult<LegacyPhase> toPhase() {
                if (elements.isPresent() && entries.isPresent()) {
                    return DataResult.error(() -> "fire phase must not define both elements and legacy entries");
                }
                if (elements.isEmpty() && entries.isEmpty()) {
                    return DataResult.error(() -> "fire phase must define elements or legacy entries");
                }
                return DataResult.success(new LegacyPhase(
                        delayTicks,
                        iterations,
                        iterationIntervalTicks,
                        elements.orElseGet(entries::orElseThrow)
                ));
            }
        }
    }
}
