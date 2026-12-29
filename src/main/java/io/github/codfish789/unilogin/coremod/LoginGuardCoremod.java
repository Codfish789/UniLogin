package io.github.codfish789.unilogin.coremod;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Minimal Forge 1.8.9 coremod (retrofit 2026-12-25, duplicate-login P1 fix).
 *
 * <p>Forge 1.8.9 has no login-stage event before vanilla
 * {@code ServerConfigurationManager.createPlayerForUser} kicks the old same-name session.
 * This coremod injects a single static hook at the head of
 * {@code ServerConfigurationManager.allowUserToConnect(SocketAddress, GameProfile)}: when the
 * runtime already has a live session for the same name (case-insensitive) or UUID, the hook
 * returns a localized refusal string. Vanilla's own login handler then calls
 * {@code closeConnection(refusal)} for the NEW connection, and never reaches
 * {@code createPlayerForUser} — so the OLD session stays connected. Normal reconnects (old
 * player already gone/channel closed) and different names are unaffected.</p>
 *
 * <p>No Minecraft classes are referenced here; only ASM and string descriptors, so the
 * coremod loads before the game.</p>
 */
@IFMLLoadingPlugin.MCVersion("1.11.2")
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
