package com.aeroseira.cbcstratagems.client;

import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class EditorNumericGameTests {
    @GameTest(template = "bastion/mobs/empty")
    public static void pathSpeedInput(GameTestHelper test) {
        double[] speed = {0};
        var field = EditorNumericField.pathSpeed(() -> speed[0], value -> speed[0] = value);
        test.assertTrue(field.raw().equals("0") && EditorNumericField.formatPathSpeed(0).getString().equals("Auto"), "Auto edits as zero");
        field.commit("12.5");
        test.assertTrue(field.raw().equals("12.5") && EditorNumericField.formatPathSpeed(speed[0]).getString().equals("12.5 b/s"), "speed unit");
        field.step(1);
        test.assertTrue(speed[0] == 13.5, "unit increment");
        field.step(-1);
        test.assertTrue(speed[0] == 12.5, "unit decrement");
        field.commit("12.543210987");
        test.assertTrue(field.raw().equals("12.543210987"), "exact input survives reopening");
        for (String invalid : List.of("-1", "NaN", "1e2")) {
            test.assertTrue(!field.accepts(invalid), "reject " + invalid);
            field.commit(invalid);
            test.assertTrue(speed[0] == 12.543210987, "invalid speed retains the previous value");
        }
        field.commit("512.1");
        field.step(1);
        test.assertTrue(speed[0] == 512, "upper clamp");
        field.commit(".25");
        field.step(-1);
        test.assertTrue(speed[0] == 0, "stepping below zero restores Auto");
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty")
    public static void exactNumericInput(GameTestHelper test) {
        int[] count = {1};
        var integer = EditorNumericField.integer(1, 16, 1, () -> count[0], value -> count[0] = value);
        test.assertTrue(integer.accepts("") && !integer.accepts("-1") && !integer.accepts("1.0"), "integer syntax");
        integer.commit("999999999999999999999999");
        test.assertTrue(count[0] == 16, "overflow clamps to the item's stack limit");
        integer.commit("0");
        test.assertTrue(count[0] == 1, "minimum count");

        float[] spread = {0.05F};
        var decimal = EditorNumericField.decimal(0, 32, 0.05, () -> spread[0], value -> spread[0] = (float) value);
        test.assertTrue(decimal.raw().equals("0.05") && !decimal.accepts("-1"), "float input uses its raw decimal");
        decimal.commit("1.25");
        decimal.step(1);
        test.assertTrue(spread[0] == 1.30F, "step starts from committed value");
        decimal.step(-1);
        test.assertTrue(spread[0] == 1.25F, "reversible decimal step");

        double[] x = {-0.0000123456789};
        var signed = EditorNumericField.decimal(-512, 512, 1, () -> x[0], value -> x[0] = value);
        test.assertTrue(signed.raw().equals("-0.0000123456789"), "exact decimal including sub-display precision");
        for (String invalid : List.of("1e2", "+2", "1-2", "12..3", "NaN", "Infinity", " ")) {
            test.assertTrue(!signed.accepts(invalid), "invalid draft " + invalid);
        }
        for (String partial : List.of("", "-", ".", "-.")) {
            test.assertTrue(signed.accepts(partial), "editable partial " + partial);
            signed.commit(partial);
            test.assertTrue(x[0] == -0.0000123456789, "partial retained old value");
        }
        signed.commit("-1024");
        test.assertTrue(x[0] == -512, "signed lower limit");
        signed.commit("513");
        test.assertTrue(x[0] == 512, "signed upper limit");
        signed.commit("-.125");
        test.assertTrue(x[0] == -0.125, "full precision survives display rounding");
        var bearing = EditorNumericField.bearing(() -> x[0], value -> x[0] = value);
        bearing.commit("-1080.25");
        test.assertTrue(x[0] == 359.75, "negative bearing wraps");
        bearing.commit("720");
        test.assertTrue(x[0] == 0, "full turns wrap to zero");
        test.assertTrue(EditorNumericField.formatDecimal(0.05F).equals("0.05")
                && EditorNumericField.formatDecimal(1.25).equals("1.25")
                && EditorNumericField.formatDecimal(1.5).equals("1.5")
                && EditorNumericField.formatDecimal(12).equals("12"), "two places without padding");
        test.succeed();
    }
}
