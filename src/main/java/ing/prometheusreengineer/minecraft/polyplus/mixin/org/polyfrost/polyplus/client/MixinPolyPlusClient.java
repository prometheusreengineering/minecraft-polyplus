package ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client;

import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.verity.VerityChecks;
import org.polyfrost.polyplus.client.PolyPlusClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Starts the in-game checks once PolyPlus has started, when Verity launched the game; nothing otherwise.
 */
@Mixin(value = PolyPlusClient.class, remap = false)
public class MixinPolyPlusClient {
    @Inject(method = "initialize", at = @At("RETURN"))
    private void prometheus$started(CallbackInfo ci) {
        try {
            VerityChecks.atStartup();
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PolyPlusClient.initialize", e);
        }
    }
}
