// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/** Resolve the optional client API on first render, but query the live pipeline for every pass. */
final class IrisCompat {
    enum Pass { VANILLA, SHADER, SKIP }

    private static Supplier<Pass> query = resolve("net.irisshaders.iris.api.v0.IrisApi");

    static Pass pass() {
        return query.get();
    }

    static Supplier<Pass> resolve(String name) {
        try {
            Class<?> api = Class.forName(name);
            Object instance = api.getMethod("getInstance").invoke(null);
            Method shadow = api.getMethod("isRenderingShadowPass");
            Method pack = api.getMethod("isShaderPackInUse");
            return () -> {
                try {
                    if ((boolean) shadow.invoke(instance)) return Pass.SKIP;
                    return (boolean) pack.invoke(instance) ? Pass.SHADER : Pass.VANILLA;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                    query = unavailable(ex);
                    return Pass.SKIP;
                }
            };
        } catch (ClassNotFoundException absent) {
            return () -> Pass.VANILLA;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return unavailable(ex);
        }
    }

    private static Supplier<Pass> unavailable(Throwable cause) {
        LogUtils.getLogger().warn("Cannot query the Iris pipeline, skipping impact geometry", cause);
        return () -> Pass.SKIP;
    }
}
