package org.haruyq.mediasystems.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import org.haruyq.mediasystems.platform.MsPlatform;
import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

/** Whether an Iris shader pack is on, asked through Iris' API by reflection: no dependency, and false without Iris. */
public final class IrisCompat {
    private static final boolean LOADED = MsPlatform.isModLoaded("iris");
    @Nullable
    private static final MethodHandle IN_USE = LOADED ? api("isShaderPackInUse") : null;
    @Nullable
    private static final MethodHandle SHADOW_PASS = LOADED ? api("isRenderingShadowPass") : null;
    private static volatile boolean failed;

    private IrisCompat() {
    }

    /** Whether Iris is installed, with a shader pack on or not. */
    public static boolean loaded() {
        return LOADED;
    }

    public static boolean shaderPackInUse() {
        return ask(IN_USE);
    }

    /** Whether the pack is drawing its shadow map now, from the sun rather than the player's eyes. */
    public static boolean shadowPass() {
        return ask(SHADOW_PASS);
    }

    private static boolean ask(@Nullable MethodHandle question) {
        if (question == null || failed) {
            return false;
        }
        try {
            return (boolean) question.invoke();
        } catch (Throwable e) {
            failed = true;
            LogUtils.getLogger().warn("Iris's API failed; CMS draws as without a shader pack", e);
            return false;
        }
    }

    @Nullable
    private static MethodHandle api(String method) {
        try {
            Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api.getClass(), method,
                    MethodType.methodType(boolean.class)).bindTo(api);
        } catch (ReflectiveOperationException | LinkageError e) {
            LogUtils.getLogger().warn("Iris is installed but its API changed; CMS draws as without a shader pack", e);
            return null;
        }
    }
}
