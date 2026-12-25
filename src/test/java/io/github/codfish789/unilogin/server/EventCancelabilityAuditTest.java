package io.github.codfish789.unilogin.server;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.EnderTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.living.LivingSpawnEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * P0 regression guard for 1.8.9-Forge event cancelability.
 *
 * <p>In 1.8.9 Forge, {@link LivingSetAttackTargetEvent} is NOT {@code @Cancelable}
 * (ForgeHooks.onLivingSetAttackTarget returns void and EntityLiving.setAttackTarget stores
 * the field before posting). Calling {@code setCanceled(true)} on it throws
 * IllegalArgumentException and crashes the server tick. This test:
 * <ul>
 *   <li>audits the real 1.8.9 bytecode annotations for every event our handlers touch;</li>
 *   <li>scans our handler sources and fails if any {@code setCanceled(...)} is used in a
 *       handler for a non-{@code @Cancelable} event;</li>
 *   <li>checks the target guard uses the valid 1.8.9 mechanism (field clear), not
 *       {@code setCanceled};</li>
 *   <li>checks the reflective EntityLiving.attackTarget field lookup invariants.</li>
 * </ul>
 */
public class EventCancelabilityAuditTest {

    /** Events our handlers subscribe to (and reference events kept in the audit matrix). */
    private static final Class<?>[] CANCELABLE_EVENTS = {
            PlayerInteractEvent.class, AttackEntityEvent.class, LivingAttackEvent.class,
            LivingHurtEvent.class, LivingFallEvent.class, EnderTeleportEvent.class,
            ItemTossEvent.class, EntityItemPickupEvent.class, PlayerDropsEvent.class,
            ServerChatEvent.class, CommandEvent.class, GuiOpenEvent.class,
            // referenced by the audit matrix, not currently subscribed by us:
            LivingDeathEvent.class, LivingDropsEvent.class, LivingEvent.LivingUpdateEvent.class
    };

    private static final Class<?>[] NON_CANCELABLE_EVENTS = {
            LivingSetAttackTargetEvent.class,
            // reference events from the audit matrix (not subscribed by us):
            LivingEvent.LivingJumpEvent.class,
            LivingSpawnEvent.class, LivingSpawnEvent.CheckSpawn.class,
            LivingSpawnEvent.AllowDespawn.class
    };

    private static final String PKG = "io.github.codfish789.unilogin.";

    @Test
    public void real189EventCancelabilityAuditMatchesBytecode() {
        for (Class<?> e : CANCELABLE_EVENTS) {
            assertTrue(e.getName() + " must be @Cancelable in 1.8.9 Forge", e.isAnnotationPresent(Cancelable.class));
        }
        for (Class<?> e : NON_CANCELABLE_EVENTS) {
            assertFalse(e.getName() + " must NOT be @Cancelable in 1.8.9 Forge", e.isAnnotationPresent(Cancelable.class));
        }
        // The P0 root cause in real 1.8.9 bytecode: the event is not cancelable, the Forge
        // hook returns void and setAttackTarget writes the field before posting the event.
        assertFalse("LivingSetAttackTargetEvent is the P0 non-cancelable event",
                LivingSetAttackTargetEvent.class.isAnnotationPresent(Cancelable.class));
        assertEquals("LivingSetAttackTargetEvent has public final target field",
                EntityLivingBase.class, fieldType(LivingSetAttackTargetEvent.class, "target"));
        try {
            Method setter = EntityLiving.class.getDeclaredMethod("setAttackTarget", EntityLivingBase.class);
            assertEquals("EntityLiving.setAttackTarget returns void (cannot cancel by return)",
                    void.class, setter.getReturnType());
            Method hook = ForgeHooks.class.getMethod("onLivingSetAttackTarget", EntityLivingBase.class, EntityLivingBase.class);
            assertEquals("ForgeHooks.onLivingSetAttackTarget returns void (cancel flag ignored)",
                    void.class, hook.getReturnType());
        } catch (NoSuchMethodException e) {
            throw new AssertionError("1.8.9 attack-target signatures changed", e);
        }
    }

    private static Class<?> fieldType(Class<?> cls, String name) {
        try {
            return cls.getField(name).getType();
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void attackTargetFieldLookupIsNameAndObfAgnostic() {
        // EntityLiving itself declares exactly one EntityLivingBase-typed field (attackTarget);
        // superclass EntityLivingBase has other fields of that type, so lookup must start at
        // EntityLiving (subclass-first) and must not pick a superclass field like lastAttacker.
        int count = 0;
        Field attack = ForgeEvents.findFieldByType(EntityLiving.class, EntityLivingBase.class);
        for (Field f : EntityLiving.class.getDeclaredFields()) {
            if (f.getType() == EntityLivingBase.class) {
                count++;
                if (attack == null) {
                    attack = f;
                }
            }
        }
        assertNotNull("EntityLiving.attackTarget field must be discoverable by type", attack);
        assertEquals("EntityLiving must declare exactly one EntityLivingBase-typed field", 1, count);
        assertEquals("lookup must return EntityLiving's own attackTarget field, not a superclass field",
                EntityLiving.class, attack.getDeclaringClass());
        assertEquals(EntityLivingBase.class, attack.getType());

        // Fake hierarchy: private field lives in the superclass; lookup by type finds it even
        // though its name is irrelevant. A class without such a field returns null.
        Field fake = ForgeEvents.findFieldByType(FakeChild.class, EntityLivingBase.class);
        assertNotNull(fake);
        assertEquals(FakeBase.class, fake.getDeclaringClass());
        assertEquals("attackTarget", fake.getName());
        assertNull(ForgeEvents.findFieldByType(FakeUnrelated.class, EntityLivingBase.class));
    }

    @Test
    public void noSetCanceledOnNonCancelableEventInHandlers() throws Exception {
        Map<String, Class<?>> simpleToClass = new HashMap<String, Class<?>>();
        for (Class<?> c : CANCELABLE_EVENTS) simpleToClass.put(c.getSimpleName(), c);
        for (Class<?> c : NON_CANCELABLE_EVENTS) simpleToClass.put(c.getSimpleName(), c);

        File root = new File("src/main/java/" + PKG.replace('.', '/'));
        List<File> files = new ArrayList<File>();
        collectJava(root, files);
        assertTrue("source tree not found: " + root.getAbsolutePath(), files.size() > 10);

        int handlers = 0;
        int canceledSites = 0;
        boolean targetHandlerSeen = false;
        for (File f : files) {
            String raw = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            String src = stripComments(raw);
            if (!src.contains("setCanceled(")) {
                continue;
            }
            Matcher m = Pattern.compile(
                    "@SubscribeEvent[^\\n]*\\n\\s*public\\s+void\\s+(\\w+)\\s*\\(\\s*([\\w.]+)\\s+\\w+\\s*\\)\\s*\\{")
                    .matcher(src);
            while (m.find()) {
                handlers++;
                String method = m.group(1);
                String simple = m.group(2).substring(m.group(2).lastIndexOf('.') + 1);
                Class<?> ev = simpleToClass.get(simple);
                String block = blockOf(src, m.end() - 1);
                boolean cancels = block.contains("setCanceled(");
                if (!cancels && !"onTarget".equals(method)) {
                    continue; // non-canceling handler on a non-audited event (e.g. ClientTickEvent)
                }
                assertNotNull("handler " + method + " uses unaudited event " + simple, ev);
                if (cancels) {
                    canceledSites++;
                    assertTrue(f.getName() + "." + method + " calls setCanceled on non-@Cancelable " + simple,
                            ev.isAnnotationPresent(Cancelable.class));
                }
                if ("onTarget".equals(method)) {
                    targetHandlerSeen = true;
                    assertFalse("ForgeEvents.onTarget must never call setCanceled (P0)",
                            cancels);
                    assertTrue("ForgeEvents.onTarget must clear the attack target field instead",
                            block.contains("clearAttackTargetField"));
                }
            }
            // setCanceled outside a parsed @SubscribeEvent handler is also suspicious: only
            // the known audited handler files should contain such calls.
            if (src.contains("setCanceled(")) {
                assertTrue("unexpected setCanceled call outside audited event handlers: " + f.getName(),
                        f.getName().equals("ForgeEvents.java") || f.getName().equals("ClientEvents.java"));
            }
        }
        assertTrue("expected ForgeEvents.onTarget handler in audit", targetHandlerSeen);
        assertTrue("expected audited cancelable handler sites, got " + canceledSites,
                handlers >= 13 && canceledSites == 12);
    }

    private static void collectJava(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File f : children) {
            if (f.isDirectory()) {
                collectJava(f, out);
            } else if (f.getName().endsWith(".java")) {
                out.add(f);
            }
        }
    }

    /** Remove // and block comments so explanatory comments cannot trip the cancel audit. */
    private static String stripComments(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean inStr = false, inChr = false, esc = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr || inChr) {
                b.append(c);
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (inStr && c == '"') inStr = false;
                else if (inChr && c == '\'') inChr = false;
                continue;
            }
            if (c == '"') { inStr = true; b.append(c); continue; }
            if (c == '\'') { inChr = true; b.append(c); continue; }
            if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                while (i < s.length() && s.charAt(i) != '\n') i++;
                b.append('\n');
                continue;
            }
            if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < s.length() && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) i++;
                i++;
                b.append(' ');
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    /** Balanced-brace block starting at the '{' at {@code open}. */
    private static String blockOf(String src, int open) {
        int depth = 0;
        boolean inStr = false;
        boolean inChr = false;
        boolean esc = false;
        for (int i = open; i < src.length(); i++) {
            char c = src.charAt(i);
            if (inStr || inChr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (inStr && c == '"') {
                    inStr = false;
                } else if (inChr && c == '\'') {
                    inChr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '\'') {
                inChr = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(open, i + 1);
                }
            }
        }
        return src.substring(open);
    }

    static class FakeBase {
        @SuppressWarnings("unused")
        private EntityLivingBase attackTarget;
    }

    static class FakeChild extends FakeBase {
        @SuppressWarnings("unused")
        private int other;
    }

    static class FakeUnrelated {
        @SuppressWarnings("unused")
        private Object something;
    }
}
