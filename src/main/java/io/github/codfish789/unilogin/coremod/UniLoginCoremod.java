package io.github.codfish789.unilogin.coremod;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Forge 1.12.2 coremod entry point (manifest {@code FMLCorePlugin}). It exists for one
 * pre-login security hook: Forge 1.12.2 has no event/callback between login authentication and
 * {@code PlayerList.createPlayerForUser}, which kicks the existing session with
 * {@code multiplayer.disconnect.duplicate_login}. To keep the old session untouched
 * (RETROFIT_CHECKLIST §3.3), {@link LoginGuardTransformer} prepends
 * {@link LoginDuplicateGuard#shouldAbort(Object)} to {@code NetHandlerLoginServer.tryAcceptPlayer}.
 *
 * <p>Nothing else is transformed; the coremod does not register dimensions or alter gameplay.
 * Classes of this package are excluded from transformation.</p>
 */
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions({"io.github.codfish789.unilogin.coremod."})
public final class UniLoginCoremod implements IFMLLoadingPlugin {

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
