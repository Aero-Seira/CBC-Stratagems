package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/** The stepper and keyboard both write an absolute value through the same bounds and model setter. */
record EditorNumericField(Supplier<Number> read, DoubleConsumer write, double min, double max,
                          double increment, Pattern syntax, boolean wraps, Runnable clear, double emptyStepBase) {
    private static final Pattern INTEGER = Pattern.compile("[0-9]*");
    private static final Pattern SIGNED_INTEGER = Pattern.compile("-?[0-9]*");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]*(?:\\.[0-9]*)?");
    private static final Pattern SIGNED = Pattern.compile("-?[0-9]*(?:\\.[0-9]*)?");

    static EditorNumericField integer(int min, int max, int increment, Supplier<Number> read, IntConsumer write) {
        return new EditorNumericField(read, value -> write.accept((int) value), min, max, increment, min < 0 ? SIGNED_INTEGER : INTEGER, false, null, 0);
    }

    static EditorNumericField optionalInteger(int min, int max, int automaticValue, Supplier<Optional<Integer>> read, Consumer<Optional<Integer>> write) {
        return new EditorNumericField(() -> read.get().orElse(null), value -> write.accept(Optional.of((int)value)),
                min, max, 1, SIGNED_INTEGER, false, () -> write.accept(Optional.empty()), automaticValue);
    }

    static EditorNumericField decimal(double min, double max, double increment, Supplier<Number> read, DoubleConsumer write) {
        return new EditorNumericField(read, write, min, max, increment, min < 0 ? SIGNED : DECIMAL, false, null, 0);
    }

    static EditorNumericField ballisticOverride(Supplier<Optional<Float>> read, Consumer<Optional<Float>> write) {
        return new EditorNumericField(() -> read.get().orElse(null), value -> write.accept(Optional.of((float) value)),
                0, StratagemValidator.MAX_BALLISTIC_OVERRIDE, 1, DECIMAL, false, () -> write.accept(Optional.empty()), 0);
    }

    static EditorNumericField pathSpeed(Supplier<Number> read, DoubleConsumer write) {
        return decimal(0, StratagemValidator.MAX_TARGETING_SPEED, 1, read, write);
    }

    static Component formatPathSpeed(double speed) {
        return speed == 0.0D ? Component.translatable("screen.cbc_stratagems.editor.path_speed.auto")
                : Component.translatable("screen.cbc_stratagems.editor.path_speed.unit", formatDecimal(speed));
    }

    static EditorNumericField bearing(Supplier<Number> read, DoubleConsumer write) {
        return new EditorNumericField(read, write, 0, 360, 5, SIGNED, true, null, 0);
    }

    private BigDecimal current() {
        // Use the original Float/Double representation, including very small values in plain notation.
        Number value = read.get();
        return value != null && Double.isFinite(value.doubleValue()) ? new BigDecimal(value.toString()) : BigDecimal.valueOf(emptyStepBase);
    }

    String raw() {
        if (read.get() == null) return "";
        return current().stripTrailingZeros().toPlainString();
    }

    static String formatDecimal(double value) {
        if (!Double.isFinite(value)) return Double.toString(value);
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    boolean accepts(String draft) {
        return syntax.matcher(draft).matches();
    }

    void commit(String draft) {
        if (draft.isEmpty() && clear != null) {
            clear.run();
            return;
        }
        if (!accepts(draft)) return;
        try {
            apply(new BigDecimal(draft));
        } catch (NumberFormatException ignored) {
            // Empty and partial inputs such as "-." leave the model at its previous value.
        }
    }

    void step(int direction) {
        apply(current().add(BigDecimal.valueOf(increment * direction)));
    }

    private void apply(BigDecimal value) {
        if (wraps) {
            BigDecimal period = BigDecimal.valueOf(max);
            BigDecimal remainder = value.remainder(period);
            double degrees = (remainder.signum() < 0 ? remainder.add(period) : remainder).doubleValue();
            write.accept(degrees == max ? 0 : degrees);
        } else {
            write.accept(Math.clamp(value.doubleValue(), min, max));
        }
    }
}
