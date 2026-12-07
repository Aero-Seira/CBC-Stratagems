package com.aeroseira.cbcstratagems.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class EditorNumericFieldTest {
    @Test
    void incomingOffsetStepsFromAutomaticLeadAndAcceptsExplicitZero() {
        var value = new AtomicReference<>(Optional.<Integer>empty());
        var field = EditorNumericField.optionalInteger(-400, 200, -80, value::get, value::set);
        field.step(1);
        assertEquals(Optional.of(-79), value.get());
        field.commit("-16.5");
        assertEquals(Optional.of(-79), value.get());
        field.commit("0");
        assertEquals(Optional.of(0), value.get());
        field.commit("");
        assertTrue(value.get().isEmpty());
    }

    @Test
    void ballisticOverrideCanBeSteppedEditedAndCleared() {
        var value = new AtomicReference<>(Optional.<Float>empty());
        var field = EditorNumericField.ballisticOverride(value::get, value::set);
        assertEquals("", field.raw());
        field.step(1);
        assertEquals(Optional.of(1F), value.get());
        field.commit("0.125");
        assertEquals("0.125", field.raw());
        field.step(-1);
        assertEquals(Optional.of(0F), value.get());
        field.commit("129");
        assertEquals(Optional.of(128F), value.get());
        field.commit("");
        assertEquals(Optional.empty(), value.get());
        assertEquals("", field.raw());
    }
}
