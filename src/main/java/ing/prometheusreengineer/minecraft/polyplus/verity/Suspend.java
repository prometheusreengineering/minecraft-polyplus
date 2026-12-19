package ing.prometheusreengineer.minecraft.polyplus.verity;

import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Calls PolyPlus's Kotlin functions from the checks: suspend functions through a continuation of our own, and the
 * {@code Result} they return unwrapped. Functions returning a {@code Result} have a hashed JVM name
 * ({@code equip-BWLJW6A}), which Java can't call by name, so they're called reflectively.
 */
final class Suspend {
    private Suspend() {}

    interface Call {
        Object start(Continuation<Object> continuation) throws Exception;
    }

    /** Runs a suspend call to the end, waiting at most {@code timeoutSeconds}, and returns what it returned. */
    static @Nullable Object run(@NotNull Call call, long timeoutSeconds) throws Exception {
        final CompletableFuture<Object> done = new CompletableFuture<>();
        Continuation<Object> continuation = new Continuation<Object>() {
            @Override
            public @NotNull CoroutineContext getContext() {
                return EmptyCoroutineContext.INSTANCE;
            }

            @Override
            public void resumeWith(@NotNull Object result) {
                done.complete(result);
            }
        };
        Object returned = call.start(continuation);
        if (returned != IntrinsicsKt.getCOROUTINE_SUSPENDED()) return returned;
        Object resumed = done.get(timeoutSeconds, TimeUnit.SECONDS);
        Throwable thrown = failure(resumed);
        if (thrown != null) throw new IllegalStateException("the call threw", thrown);
        return unbox(resumed);
    }

    /** The error a {@code Result} holds, or null when it's a success. Accepts a boxed or an unboxed one. */
    static @Nullable Throwable failure(@Nullable Object result) {
        Object value = unbox(result);
        if (value == null || !"kotlin.Result$Failure".equals(value.getClass().getName())) return null;
        try {
            return (Throwable) value.getClass().getField("exception").get(value);
        } catch (ReflectiveOperationException e) {
            return new IllegalStateException("a failed Result: " + value);
        }
    }

    /** A boxed {@code kotlin.Result}'s value; anything else as is. */
    static @Nullable Object unbox(@Nullable Object result) {
        if (result == null || !"kotlin.Result".equals(result.getClass().getName())) return result;
        try {
            Method unbox = result.getClass().getMethod("unbox-impl");
            return unbox.invoke(result);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot unbox " + result, e);
        }
    }

    /** {@code owner}'s method whose name starts with {@code name} followed by Kotlin's hash: {@code equip-BWLJW6A}. */
    static @NotNull Method hashed(@NotNull Class<?> owner, @NotNull String name, @NotNull String suffix) throws NoSuchMethodException {
        for (Method m : owner.getMethods()) {
            if (m.getName().startsWith(name + "-") && m.getName().endsWith(suffix)) return m;
        }
        throw new NoSuchMethodException(owner.getName() + "." + name + "-*" + suffix);
    }
}
