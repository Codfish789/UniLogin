package io.github.codfish789.unilogin.client;

import net.minecraft.util.text.translation.LanguageMap;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;

public class ClientTranslationTest {
    @Test
    public void localizedClientTemplateUsesNamedFieldsAndLiteralPasswordSymbols() {
        // A test-only key distinguishes a translated line from the bundled English fallback.
        String key = "unilogin.test.gui.passwordRules";
        String localized = key + "=Longueur {min}-{max} : % ^ & * &6OK&r\n";
        LanguageMap.inject(new ByteArrayInputStream(localized.getBytes(StandardCharsets.UTF_8)));
        assertEquals("Longueur 6-64 : % ^ & * \u00a76OK\u00a7r",
                ClientRuntime.tr(key, "min", 6, "max", 64));
    }
}
