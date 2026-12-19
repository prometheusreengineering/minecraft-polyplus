package ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.network.http.responses;

import ing.prometheusreengineer.minecraft.polyplus.Logs;
import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.util.Catalog;
import ing.prometheusreengineer.minecraft.polyplus.util.Saves;
import ing.prometheusreengineer.minecraft.polyplus.util.Slots;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;
import org.polyfrost.polyplus.client.network.http.responses.CosmeticGroupResponse;
import org.polyfrost.polyplus.client.network.http.responses.EmoteDefinition;
import org.polyfrost.polyplus.client.network.http.responses.PlayerCosmetics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/**
 * The player's cosmetics ({@code GET /cosmetics/player}), as PolyPlus reads them in {@code CosmeticCatalog.refreshPlayer}:
 * every catalog cosmetic and emote owned, and what's equipped and the particle color from {@link Saves} once the
 * player changed them here. PolyPlus takes ownership and equipment from nothing else, so this is the whole unlock.
 */
@Mixin(value = PlayerCosmetics.class, remap = false)
public class MixinPlayerCosmetics {
    @Inject(method = "getOwned", at = @At("RETURN"), cancellable = true)
    private void prometheus$owned(CallbackInfoReturnable<List<CosmeticGroupResponse>> cir) {
        try {
            cir.setReturnValue(Catalog.withEveryCosmetic(cir.getReturnValue()));
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PlayerCosmetics.getOwned", e);
        }
    }

    @Inject(method = "getEmotes", at = @At("RETURN"), cancellable = true)
    private void prometheus$emotes(CallbackInfoReturnable<List<EmoteDefinition>> cir) {
        try {
            cir.setReturnValue(Catalog.withEveryEmote(cir.getReturnValue()));
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PlayerCosmetics.getEmotes", e);
        }
    }

    @Inject(method = "getEquipped", at = @At("RETURN"), cancellable = true)
    private void prometheus$equipped(CallbackInfoReturnable<Map<BodySlot, Integer>> cir) {
        try {
            Map<String, Integer> saved = Saves.equipped();
            if (saved == null) return;
            cir.setReturnValue(Slots.slots(saved));
            Logs.UNLOCK.debug("player cosmetics: %d saved slots equipped", saved.size());
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PlayerCosmetics.getEquipped", e);
        }
    }

    @Inject(method = "getParticleColor", at = @At("RETURN"), cancellable = true)
    private void prometheus$particleColor(CallbackInfoReturnable<Integer> cir) {
        try {
            if (Saves.hasParticleColor()) cir.setReturnValue(Saves.particleColor());
        } catch (RuntimeException | LinkageError e) {
            Problems.report("PlayerCosmetics.getParticleColor", e);
        }
    }
}
