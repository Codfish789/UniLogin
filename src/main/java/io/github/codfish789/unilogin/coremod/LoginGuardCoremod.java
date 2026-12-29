package io.github.codfish789.unilogin.coremod;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Minimal GTNH / Java 8-25 safe Forge 1.7.10 coremod for pre-login duplicate-session protection.
 *
 * <p>Forge 1.7.10 has no login-stage event before vanilla
 * {@code ServerConfigurationManager.createPlayerForUser} kicks the existing same-name session.
 * This coremod prepends a static refusal check at the head of
 * {@code ServerConfigurationManager.allowUserToConnect(SocketAddress, GameProfile)}: when a live
 * session or online player already exists for the same name (case-insensitive) or UUID, the hook
 * returns a localized kick string so the NEW connection is refused while the existing session
 * stays untouched. Uses {@code @SortingIndex(1001)} and {@code COMPUTE_MAXS} with an explicit
 * stack-map frame (never {@code COMPUTE_FRAMES} or {@code Class.forName}), so it stays 100% safe
 * alongside UniMixins and lwjgl3ify on Java 8 through Java 25.</p>
 */
@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions({"io.github.codfish789.unilogin.coremod."})
public final class LoginGuardCoremod implements IFMLLoadingPlugin {

    @Override
    public String[] getASMTransformerClass() {
        return new String[]{"io.github.codfish789.unilogin.coremod.LoginGuardTransformer"};
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
        // no data needed
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
