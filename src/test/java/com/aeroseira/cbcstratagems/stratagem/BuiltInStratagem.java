package com.aeroseira.cbcstratagems.stratagem;

import java.util.List;

public record BuiltInStratagem(String path, int countdown, int cooldown, StratagemOriginLock origin) {
    public static final List<BuiltInStratagem> ALL = List.of(
            new BuiltInStratagem("orbital_precision_strike", 40, 1800, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("orbital_gatling_barrage", 40, 1400, StratagemOriginLock.NONE),
            new BuiltInStratagem("orbital_airburst_strike", 40, 1800, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("orbital_120mm_he_barrage", 100, 3600, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("orbital_380mm_he_barrage", 120, 4800, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("orbital_gas_strike", 40, 1500, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("orbital_railcannon_strike", 20, 3600, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("eagle_strafing_run", 50, 600, StratagemOriginLock.VOLLEY),
            new BuiltInStratagem("eagle_cluster_bomb", 80, 750, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("eagle_500kg_bomb", 70, 3000, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("hellbomb", 100, 6000, StratagemOriginLock.STRIKE),
            new BuiltInStratagem("shredder_missile_strike", 180, 4200, StratagemOriginLock.STRIKE));
}
