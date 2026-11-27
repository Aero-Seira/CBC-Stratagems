package com.aeroseira.cbcstratagems.stratagem.input;

import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import java.util.ArrayList;
import java.util.List;

final class PlayerStratagemInputSession {
    private final List<StratagemCommand> input = new ArrayList<>();
    private boolean inputBlocked;
    private int expectedSequence;
    private long lastInputGameTime;
    private int tickInputCount;

    PlayerStratagemInputSession(boolean inputBlocked) {
        this.inputBlocked = inputBlocked;
    }

    void add(StratagemCommand command) {
        input.add(command);
    }

    void clear() {
        input.clear();
    }

    List<StratagemCommand> input() {
        return List.copyOf(input);
    }

    boolean inputBlocked() {
        return inputBlocked;
    }

    void setInputBlocked(boolean inputBlocked) {
        this.inputBlocked = inputBlocked;
    }

    int expectedSequence() {
        return expectedSequence;
    }

    void setExpectedSequence(int expectedSequence) {
        this.expectedSequence = expectedSequence;
    }

    void advanceSequence() {
        expectedSequence++;
    }

    long lastInputGameTime() {
        return lastInputGameTime;
    }

    void setLastInputGameTime(long gameTime) {
        this.lastInputGameTime = gameTime;
    }

    int tickInputCount() {
        return tickInputCount;
    }

    void incrementTickInputCount() {
        tickInputCount++;
    }

    void resetTickInputCount() {
        tickInputCount = 0;
    }
}
