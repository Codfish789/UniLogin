package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * P3: vanilla Screen.resize re-runs init()/rebuildWidgets(), which recreates empty password boxes;
 * the once-per-screen autofill guard then does not refill them. The resize override must snapshot
 * both fields before super.resize and restore them afterwards.
 */
class ScreenResizePreserveTest {
    private static final Path SCREEN = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java");

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void resizePreservesPasswordAndConfirmInput() throws Exception {
        String src = read(SCREEN);
        int i = src.indexOf("public void resize(net.minecraft.client.Minecraft minecraft, int width, int height)");
        assertTrue(i >= 0, "resize override missing");
        String body = src.substring(i, Math.min(src.length(), i + 1200));
        assertTrue(body.contains("getText()") || body.contains("getValue()"),
                "resize snapshots the current password before super.resize");
        assertTrue(body.contains("getText()") && body.contains("getValue()")
                        || body.contains("keepPassword") && body.contains("keepConfirm"),
                "password and confirm are both preserved");
        assertTrue(body.indexOf("super.resize(minecraft, width, height)") > body.indexOf("keepPassword"),
                "snapshot must happen before super.resize");
        assertTrue(body.contains("setText(keepPassword)") || body.contains("setValue(keepPassword)"),
                "password restored after resize");
        assertTrue(body.contains("setText(keepConfirm)") || body.contains("setValue(keepConfirm)"),
                "confirm restored after resize");
        assertTrue(!body.contains("ClientState.submit("), "resize never auto-submits");
    }
}
