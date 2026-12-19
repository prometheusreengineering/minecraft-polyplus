package ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.websocket;

import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.util.Replies;
import kotlin.Unit;
import org.polyfrost.polyplus.client.network.websocket.PolyConnection;
import org.polyfrost.polyplus.client.network.websocket.ServerboundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Emotes and colors go over PolyPlus's websocket, where the server refuses cosmetics the account doesn't own:
 * {@link Replies} answers those packets locally instead of sending them.
 */
@Mixin(value = PolyConnection.class, remap = false)
public class MixinPolyConnection {
    // sendPacket's JVM name: Kotlin adds a hash because it returns a Result. Mixin refuses a '-' in a plain name, so
    // it's a regex selector.
    @Inject(method = "/^sendPacket-IoAF18A$/", at = @At("HEAD"), cancellable = true)
    private void prometheus$answer(ServerboundPacket packet, CallbackInfoReturnable<Object> cir) {
        try {
            // Result.success(Unit), unboxed as a function returning Result returns it
            if (Replies.answer(packet)) cir.setReturnValue(Unit.INSTANCE);
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PolyConnection.sendPacket", e);
        }
    }
}
