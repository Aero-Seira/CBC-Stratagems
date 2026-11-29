package com.aeroseira.cbcstratagems.destruction;

/** Resumable server-thread work. Each quantum has independent write and scan limits. */
interface StrikeDestructionTask {
    boolean ready(int serverTick);
    record Work(int edits, int probes) {}
    Work advance(int editLimit, int probeLimit);
    void terrainBudget(long deadline, int waterBudget);
    void close();
    boolean finished();
}
