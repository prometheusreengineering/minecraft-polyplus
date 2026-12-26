package ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.http.responses;

import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.util.Catalog;
import ing.prometheusreengineer.minecraft.polyplus.util.LegacyCosmetics;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * PolyPlus's public catalog ({@code GET /cosmetics}), remembered as PolyPlus reads it, for {@code MixinPlayerCosmetics}
 * to hand out. The catalog needs no sign-in and comes from PolyPlus's server as is.
 */
@Mixin(value = CosmeticList.class, remap = false)
public class MixinCosmeticList {
    @Inject(method = "getContents", at = @At("RETURN"))
    private void prometheus$remember(CallbackInfoReturnable<List<CosmeticGroupResponse>> cir) {
        try {
            Catalog.remember(cir.getReturnValue());
            LegacyCosmetics.update();
        } catch (RuntimeException | LinkageError e) {
            Problems.report("CosmeticList.getContents", e);
        }
    }
}
