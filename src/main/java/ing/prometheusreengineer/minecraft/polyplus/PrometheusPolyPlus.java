package ing.prometheusreengineer.minecraft.polyplus;

import ing.prometheusreengineer.minecraft.patch.PatchContext;
import ing.prometheusreengineer.minecraft.patch.PrometheusPatch;
import ing.prometheusreengineer.minecraft.polyplus.util.LegacyCosmetics;

/**
 * The patch's entry point, called by the Prometheus loader's core (declared in {@code META-INF/services}). The core
 * has already added this jar to the class path and registered {@code prometheus.polyplus.mixins.json} by then, so
 * only the list of cosmetics PolyPlus no longer has is left to fetch: the rest starts from the mixins, as PolyPlus
 * fetches its catalog and the player's cosmetics.
 * <br>
 * Runs before PolyPlus's classes load, so it must never touch them: a class loaded now would miss our mixins.
 */
public class PrometheusPolyPlus implements PrometheusPatch {
    @Override
    public void init(PatchContext context) {
        context.log().info("patch: initialized on %s, core %s", context.platform(), context.coreVersion());
        LegacyCosmetics.start();
    }
}
