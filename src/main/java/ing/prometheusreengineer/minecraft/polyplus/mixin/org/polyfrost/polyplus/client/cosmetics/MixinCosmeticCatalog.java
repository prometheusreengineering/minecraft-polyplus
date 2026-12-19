package ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.cosmetics;

import ing.prometheusreengineer.minecraft.polyplus.Logs;
import ing.prometheusreengineer.minecraft.polyplus.Problems;
import ing.prometheusreengineer.minecraft.polyplus.util.Saves;
import ing.prometheusreengineer.minecraft.polyplus.util.SelectedEmote;
import ing.prometheusreengineer.minecraft.polyplus.util.Slots;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.polyfrost.polyplus.client.cosmetics.CosmeticCatalog;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;
import org.polyfrost.polyplus.client.network.http.responses.PartialEquippedCosmetics;
import org.polyfrost.polyplus.client.utils.ClientPlatform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

/**
 * Equipping: {@code setEquipped} would {@code PUT /cosmetics/player}, which the server refuses for cosmetics the
 * account doesn't own, so the change is saved in {@link Saves} instead and reported as done. PolyPlus then reloads the
 * player's cosmetics, which {@code MixinPlayerCosmetics} answers from the save.
 * <p>
 * The server also pushes the local player's equipment over the websocket (on connect, and after any change it knows
 * of), which {@code applyRemoteEquipped} would show instead of what's saved; for the local player, the saved slots
 * win.
 * <p>
 * The equipped emote ({@code selectedEmoteId}) never reaches the server, and PolyPlus forgets it when the game closes:
 * {@code setSelectedEmote} saves it, and {@code selectedEmoteId} restores it once the player owns it again.
 */
@Mixin(value = CosmeticCatalog.class, remap = false)
public class MixinCosmeticCatalog {
    // setEquipped's JVM name: Kotlin adds a hash because it returns a Result. Mixin refuses a '-' in a plain name, so
    // it's a regex selector.
    @Inject(method = "/^setEquipped-gIAlu-s$/", at = @At("HEAD"), cancellable = true)
    private void prometheus$setEquipped(PartialEquippedCosmetics partial, Continuation<?> continuation, CallbackInfoReturnable<Object> cir) {
        try {
            Map<String, Integer> changes = Slots.names(partial.getEquipped());
            Map<String, Integer> now = Saves.equip(changes, Slots.serverEquipment());
            // a suspend function's Result.success(Unit), as returned without suspending
            cir.setReturnValue(Unit.INSTANCE);
            Logs.REPLIES.info("equip %s: saved, %d slots equipped", changes, now.size());
        } catch (RuntimeException | LinkageError e) {
            Problems.report("CosmeticCatalog.setEquipped", e);
        }
    }

    @Inject(method = "applyRemoteEquipped", at = @At("HEAD"), cancellable = true)
    private void prometheus$keepSaved(UUID player, Map<BodySlot, Integer> equipment, CallbackInfo ci) {
        try {
            Map<String, Integer> saved = Saves.equipped();
            if (saved == null || !player.equals(ClientPlatform.INSTANCE.localPlayerUuid())) return;
            Map<BodySlot, Integer> wanted = Slots.slots(saved);
            if (wanted.equals(equipment)) return;
            ci.cancel();
            CosmeticCatalog.INSTANCE.applyRemoteEquipped(player, wanted);
            Logs.REPLIES.debug("equipment %s: kept the saved %s", Slots.names(equipment), saved);
        } catch (RuntimeException | LinkageError e) {
            Problems.report("CosmeticCatalog.applyRemoteEquipped", e);
        }
    }

    @Inject(method = "setSelectedEmote", at = @At("HEAD"))
    private void prometheus$saveEmote(Integer id, CallbackInfo ci) {
        try {
            SelectedEmote.selected(id, ((CosmeticCatalog) (Object) this).ownedEmoteIds());
        } catch (RuntimeException | LinkageError e) {
            Problems.report("CosmeticCatalog.setSelectedEmote", e);
        }
    }

    @Inject(method = "selectedEmoteId", at = @At("RETURN"), cancellable = true)
    private void prometheus$restoreEmote(CallbackInfoReturnable<Integer> cir) {
        try {
            CosmeticCatalog catalog = (CosmeticCatalog) (Object) this;
            Integer current = cir.getReturnValue();
            Integer saved = SelectedEmote.restore(current, catalog.ownedEmoteIds());
            if (saved == current) return;
            catalog.setSelectedEmote(saved); // saves nothing: it's what's saved
            cir.setReturnValue(saved);
        } catch (RuntimeException | LinkageError e) {
            Problems.report("CosmeticCatalog.selectedEmoteId", e);
        }
    }
}
