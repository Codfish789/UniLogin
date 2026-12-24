package io.github.codfish789.unilogin.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import io.github.codfish789.unilogin.protocol.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.lwjgl.opengl.GL11;

/**
 * 1.7.10 title-mode reminder HUD (UX_STANDARD section 3).
 *
 * <p>1.7.10 has no native Title/Actionbar packets, so for {@code chatReminderDisplay=title}
 * the server hints our optional client (OpenGui as form hint in CHAT mode) and this overlay
 * renders a persistent, centred, coloured title while the player is unauthenticated in chat
 * mode: big {@code [ Register ]} / {@code [ Login ]} with coloured brackets and a
 * teal→cyan→indigo→violet per-character gradient (bold), a command-only subtitle, and the
 * task-83/88 actionbar at the native overlay-message reference position (scaledHeight-59,
 * clear of the vanilla chat last line and above the hotbar): {@code Time left: Ns ·
 * Attempts left: N} (real server remainingAttempts, refreshed every second; labels grey,
 * numbers gold bold). The actionbar is drawn as an overlay so mouse look is untouched. It is drawn after the
 * hotbar/chat overlays and disappears on authentication, GUI open, switching to GUI, kick,
 * disconnect or when the server does not send the hint (interval=0 or display=chat);
 * /logout to CHAT re-arms it via the server's form hint.</p>
 */
public final class ClientHudOverlay {

    private static final int[] GRADIENT = {
            0x2DD4BF, 0x22D3EE, 0x38BDF8, 0x60A5FA, 0x818CF8, 0xA78BFA, 0xC084FC
    };
    private static final int BRACKET_COLOR = 0xFFD166;

    ClientHudOverlay() {
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event == null || event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return;
        }
        try {
            render(event.resolution);
        } catch (Throwable t) {
            // A HUD glitch must never break rendering or gameplay.
        }
    }

    private static void render(ScaledResolution res) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!ClientRuntime.shouldShowHud(mc)) {
            return;
        }
        Frames.Challenge ch = ClientRuntime.challenge;
        if (ch == null) {
            return;
        }
        boolean register = ClientRuntime.form == Frames.FORM_REGISTER;
        String word = ClientRuntime.tr(register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login");
        if (word == null || word.isEmpty() || word.startsWith("unilogin.")) {
            word = register ? "Register" : "Login";
        }
        int remaining = ClientRuntime.remainingSeconds();
        // task-83: subtitle is command hint only (no seconds; the countdown+attempts live in
        // the actionbar above the hotbar, like the native 1.20.1 reference).
        String subtitle = ClientRuntime.tr(
                register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login");
        if (subtitle == null || subtitle.isEmpty() || subtitle.startsWith("unilogin.")) {
            subtitle = register ? "\u00a7b\u00a7l/register\u00a7r \u00a77<password> <confirm>"
                    : "\u00a7b\u00a7l/login\u00a7r \u00a77<password>";
        }
        int attempts = ReminderText.attemptsForDisplay(ch.remainingAttempts);
        String actionbar = ClientRuntime.tr("unilogin.reminder.actionbar",
                "seconds", Integer.toString(remaining), "attempts", Integer.toString(attempts));
        if (actionbar == null || actionbar.isEmpty() || actionbar.startsWith("unilogin.")) {
            actionbar = ReminderText.format("&7Time left: &6&l{seconds}s &8\u00b7 &7Attempts left: &6&l{attempts}",
                    remaining, attempts);
        }

        int sw = res.getScaledWidth();
        int sh = res.getScaledHeight();
        float scale = 2.0F;
        int bracketW = mc.fontRenderer.getStringWidth("[");
        int closeW = mc.fontRenderer.getStringWidth("]");
        int wordW = 0;
        int[] charWidths = new int[word.length()];
        for (int i = 0; i < word.length(); i++) {
            charWidths[i] = mc.fontRenderer.getStringWidth(String.valueOf(word.charAt(i))) + 1;
            wordW += charWidths[i];
        }
        int totalW = bracketW + wordW + closeW;
        float titleX = (sw - totalW * scale) / 2.0F;
        int titleY = Math.max(10, sh / 5);
        // soft dark band behind the reminder for legibility on bright skies
        int bandX1 = Math.max(2, (int) (titleX - 10));
        int bandX2 = Math.min(sw - 2, (int) (titleX + totalW * scale + 10));
        int subY = (int) (titleY + 9 * scale + 6);
        int subW = mc.fontRenderer.getStringWidth(subtitle);
        int subX = (sw - subW) / 2;
        Gui.drawRect(bandX1, titleY - 4, bandX2, subY + 11, 0x55000000);

        GL11.glPushMatrix();
        GL11.glTranslatef(titleX, titleY, 0.0F);
        GL11.glScalef(scale, scale, 1.0F);
        int cur = 0;
        mc.fontRenderer.drawStringWithShadow("[", cur, 0, BRACKET_COLOR);
        cur += bracketW;
        for (int i = 0; i < word.length(); i++) {
            mc.fontRenderer.drawStringWithShadow("\u00a7l" + word.charAt(i), cur, 0,
                    GRADIENT[i % GRADIENT.length]);
            cur += charWidths[i];
        }
        mc.fontRenderer.drawStringWithShadow("]", cur, 0, BRACKET_COLOR);
        GL11.glPopMatrix();

        mc.fontRenderer.drawStringWithShadow(subtitle, subX, subY, 0xFFFFFF);

        // task-83/88 actionbar: the "smallest title" at the native overlay position
        // (sh-59: 181 at 427x240, clear of the chat last line ~199-208 and above hotbar 218).
        // Labels are grey and numbers gold+bold (baked into the localized template); it
        // updates every frame from the real auth deadline and the real remainingAttempts.
        int actionY = ReminderText.actionbarY(sh);
        int actionW = mc.fontRenderer.getStringWidth(actionbar);
        int actionX = (sw - actionW) / 2;
        Gui.drawRect(Math.max(2, actionX - 4), actionY - 2, Math.min(sw - 2, actionX + actionW + 4),
                actionY + 10, 0x55000000);
        mc.fontRenderer.drawStringWithShadow(actionbar, actionX, actionY, 0xFFFFFF);
    }
}
