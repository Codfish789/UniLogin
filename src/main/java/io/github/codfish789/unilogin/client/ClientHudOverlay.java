package io.github.codfish789.unilogin.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import io.github.codfish789.unilogin.protocol.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.lwjgl.opengl.GL11;

/**
 * 1.7.10 title-mode reminder HUD — vanilla UI style v2 (approved 2026-12-27).
 *
 * <p>1.7.10 has no native Title/Actionbar packets, so for {@code chatReminderDisplay=title}
 * the server hints our optional client (OpenGui as form hint in CHAT mode) and this overlay
 * renders a persistent, centred HUD while the player is unauthenticated in chat mode:
 * the big title {@code [ Register ]} / {@code [ Login ]} as ONE gold ({@code #FFAA00})
 * bold string (brackets included, no aurora gradient/hex), a command-only subtitle that is
 * NOT bold, and the actionbar at the native overlay-message reference position
 * (scaledHeight-59, clear of the vanilla chat last line and above the hotbar):
 * {@code Time left: Ns  ·  Attempts left: N} — NOT bold, grey labels, gold numbers,
 * dark-grey separator (real server remainingAttempts, refreshed every second). The overlay
 * only draws; mouse look is untouched. It is drawn after the hotbar/chat overlays and
 * disappears on authentication, GUI open, switching to GUI, kick, disconnect or when the
 * server does not send the hint (interval=0 or display=chat); /logout to CHAT re-arms it
 * via the server's form hint.</p>
 */
public final class ClientHudOverlay {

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
        // Subtitle: command hint only (no seconds; countdown+attempts live in the actionbar).
        // Vanilla v2: NOT bold (i18n values carry no &l; fallbacks below also have no &l).
        String subtitle = ClientRuntime.tr(
                register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login");
        if (subtitle == null || subtitle.isEmpty() || subtitle.startsWith("unilogin.")) {
            subtitle = register ? "\u00a7b/register\u00a7r \u00a77<password> <confirm>"
                    : "\u00a7b/login\u00a7r \u00a77<password>";
        }
        int attempts = ReminderText.attemptsForDisplay(ch.remainingAttempts);
        String actionbar = ClientRuntime.tr("unilogin.reminder.actionbar",
                "seconds", Integer.toString(remaining), "attempts", Integer.toString(attempts));
        if (actionbar == null || actionbar.isEmpty() || actionbar.startsWith("unilogin.")) {
            actionbar = ReminderText.format(
                    "&7Time left: &6{seconds}&r&7s &8\u00b7 &7Attempts left: &6{attempts}&r&7",
                    remaining, attempts);
        }

        int sw = res.getScaledWidth();
        int sh = res.getScaledHeight();
        float scale = 2.0F;
        // Vanilla v2: the whole "[ Register ]" / "[ Login ]" is one gold, bold string
        // (brackets included, spaces inside the brackets); no per-character gradient/hex.
        String titleText = ReminderText.titleText(word);
        String drawTitle = "\u00a7l" + titleText;
        // 1.7.10 FontRenderer.getStringWidth ignores the bold extra advance; add 1px per char
        // so the gold bold [ Register ] / [ Login ] is centred on the canvas.
        int titleW = mc.fontRenderer.getStringWidth(titleText) + titleText.length();
        float titleX = (sw - titleW * scale) / 2.0F;
        int titleY = Math.max(10, sh / 5);
        // soft dark band behind the reminder for legibility on bright skies
        int bandX1 = Math.max(2, (int) (titleX - 10));
        int bandX2 = Math.min(sw - 2, (int) (titleX + titleW * scale + 10));
        int subY = (int) (titleY + 9 * scale + 6);
        int subW = mc.fontRenderer.getStringWidth(subtitle);
        int subX = (sw - subW) / 2;
        try {
            Gui.drawRect(bandX1, titleY - 4, bandX2, subY + 11, 0x55000000);

            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(titleX, titleY, 0.0F);
                GL11.glScalef(scale, scale, 1.0F);
                mc.fontRenderer.drawStringWithShadow(drawTitle, 0, 0, UiTheme.HUD_TITLE_GOLD);
            } finally {
                GL11.glPopMatrix();
            }

            mc.fontRenderer.drawStringWithShadow(subtitle, subX, subY, 0xFFFFFF);

            // task-83/88 actionbar: the "smallest title" at the native overlay position
            // (sh-59: 181 at 427x240, clear of the chat last line ~199-208 and above hotbar 218).
            // Vanilla v2: entire line NOT bold; labels grey, numbers gold, separator dark grey
            // (baked into the localized template, which carries no &l). Updates every frame.
            int actionY = ReminderText.actionbarY(sh);
            int actionW = mc.fontRenderer.getStringWidth(actionbar);
            int actionX = (sw - actionW) / 2;
            Gui.drawRect(Math.max(2, actionX - 4), actionY - 2, Math.min(sw - 2, actionX + actionW + 4),
                    actionY + 10, 0x55000000);
            mc.fontRenderer.drawStringWithShadow(actionbar, actionX, actionY, 0xFFFFFF);
        } finally {
            // Keep the Forge HUD defaults even when a modded font renderer throws (L-03).
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }
    }
}
