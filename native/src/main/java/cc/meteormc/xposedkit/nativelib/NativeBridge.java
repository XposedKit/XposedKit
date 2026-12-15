package cc.meteormc.xposedkit.nativelib;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;

@Keep
@SuppressWarnings({
        "java:S100",
        "JavaJniMissingFunction",
        "NewMethodNamingConvention"
})
public class NativeBridge {
    public static boolean isAvailable = false;
    private static Throwable exception;

    static {
        try {
            System.loadLibrary("xposedkit");
            isAvailable = true;
        } catch (Throwable e) {
            exception = e;
        }
    }

    public static Throwable getException() {
        return exception;
    }

    public static native void Init();

    public static native void Cleanup();

    @NonNull
    public static native <T> T AllocObject(@NonNull Class<T> clazz);

    @Nullable
    public static native Object CallNonvirtualMethod(@NonNull Executable method, @NonNull Object instance, @NonNull Object... args);

    public static native long CreateXmlParseState(@NonNull byte[] axml);

    @Nullable
    public static native Member FindClassInitializer(@NonNull Class<?> clazz);

    @NonNull
    public static native <T> T[] VisitHeapObjects(@NonNull Class<T> clazz, boolean assignable);

    private NativeBridge() {
    }
}