package com.aeroseira.cbcstratagems.client.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class IrisCompatTest {
    public static final class Api {
        static final Api INSTANCE = new Api();
        boolean shadow, pack;
        public static Api getInstance() { return INSTANCE; }
        public boolean isRenderingShadowPass() { return shadow; }
        public boolean isShaderPackInUse() { return pack; }
    }

    @Test
    void pollsLiveStateAndShadowsTakePriority() {
        var query = IrisCompat.resolve(Api.class.getName());
        for (boolean pack : new boolean[] {false, true, false}) {
            Api.INSTANCE.pack = pack;
            Api.INSTANCE.shadow = true;
            assertEquals(IrisCompat.Pass.SKIP, query.get());
            Api.INSTANCE.shadow = false;
            assertEquals(pack ? IrisCompat.Pass.SHADER : IrisCompat.Pass.VANILLA, query.get());
        }
    }

    @Test
    void distinguishesAbsentAndIncompatibleApis() {
        assertEquals(IrisCompat.Pass.VANILLA, IrisCompat.resolve("absent.IrisApi").get());
        assertEquals(IrisCompat.Pass.SKIP, IrisCompat.resolve(String.class.getName()).get());
    }
}
