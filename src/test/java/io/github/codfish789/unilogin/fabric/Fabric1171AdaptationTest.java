package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.MessageType;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.text.LiteralText;
import net.minecraft.text.TranslatableText;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.17.1-Fabric adaptation guards (pure JVM, no Minecraft client/server launch).
 *
 * <p>Minecraft 1.17.1 sits between the 1.16.5 and 1.18.2 Yarn/Fabric API generations: it is the
 * first release with the 1.17 packet renames and extended world height, but it still has Gson
 * 2.8.0, no signed chat, no {@code ServerMessageEvents}/{@code ServerLivingEntityEvents}, no
 * {@code CommandRegistrationCallback v2}, legacy {@code ButtonWidget}/{@code LiteralText} widgets
 * and its own server-play handler method names. These tests verify against the real 1.17.1 named
 * classpath that every mixin target, packet and helper API used by this branch exists with the
 * exact descriptor and that the Gson 2.8.0 compatibility shims stay in place.
 */
class Fabric1171AdaptationTest {
    private static final String REFMAP =
            "build/classes/java/main/UniLogin-1.0.0-1.17.1-Fabric-refmap.json";

    private static Class<?> mc(String name) {
        try {
            return Class.forName(name, false, Fabric1171AdaptationTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing Minecraft 1.17.1 class " + name, e);
        }
    }

    private static Method declared(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getDeclaredMethod(name, params);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing method " + owner.getName() + "#" + name
                    + " with " + params.length + " parameter(s) for 1.17.1", e);
        }
    }

    private static String read(String relative) throws Exception {
        Path p = Path.of(relative);
        assertTrue(Files.exists(p), "missing file: " + p.toAbsolutePath());
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = Fabric1171AdaptationTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String squash(String json) {
        return json.replaceAll("\\s+", "");
    }

    @Test
    void gradlePropertiesPin1171FabricToolchain() throws Exception {
        Properties p = new Properties();
        try (java.io.Reader r = Files.newBufferedReader(Path.of("gradle.properties"), StandardCharsets.UTF_8)) {
            p.load(r);
        }
        assertEquals("1.17.1", p.getProperty("minecraft_version"), "Minecraft version");
        assertEquals("1.17.1+build.65", p.getProperty("yarn_mappings"), "Yarn mappings for 1.17.1");
        assertEquals("0.16.14", p.getProperty("loader_version"), "Fabric Loader 0.16.x");
        assertEquals("1.7.4", p.getProperty("loom_version"), "Fabric Loom");
        assertEquals("0.46.1+1.17", p.getProperty("fabric_version"), "latest real Fabric API for 1.17.1");
        assertTrue(p.getProperty("fabric_version").endsWith("+1.17"), "Fabric API must target 1.17.x");
        assertEquals("1.0.0", p.getProperty("mod_version"));
        assertEquals("io.github.codfish789", p.getProperty("maven_group"));
        assertEquals("unilogin", p.getProperty("mod_id"));
        assertEquals("UniLogin-1.0.0-1.17.1-Fabric", p.getProperty("archives_base_name"),
                "single Universal jar UniLogin-<mod>-<mc>-<loader>");
        // No environment-specific proxy or credential may be committed to the build configuration.
        p.stringPropertyNames().stream().filter(k -> k.startsWith("systemProp."))
                .forEach(k -> assertFalse(true, "gradle.properties must not commit local system properties: " + k));
        String build = read("build.gradle");
        assertTrue(build.contains("options.release = 17"), "compile target must stay Java 17 (class major 61)");
        assertTrue(build.contains("id 'fabric-loom'"), "Fabric Loom build");
        assertTrue(build.contains("archiveFileName = \"${project.archives_base_name}.jar\""), "fixed jar file name");
        assertTrue(build.contains("inputFile.set(tasks.named('shadowJar')"), "remap the isolated dependencies");
        assertTrue(build.contains("mergeServiceFiles()"), "relocate MariaDB service providers");
        assertTrue(build.contains("relocate 'org.h2'"), "isolate embedded drivers");
        assertFalse(build.contains("relocate 'org.sqlite'"), "preserve SQLite JNI bindings");
        String wrapper = read("gradle/wrapper/gradle-wrapper.properties");
        assertTrue(wrapper.contains("gradle-8.8-bin.zip"), "Gradle 8.8 wrapper is committed");
        assertTrue(Files.exists(Path.of("gradlew")) && Files.exists(Path.of("gradlew.bat")), "wrapper scripts committed");
    }

    @Test
    void fabricModJsonDeclaresUniversal1171Entrypoints() throws Exception {
        String raw = read("src/main/resources/fabric.mod.json");
        String json = squash(raw);
        assertTrue(json.contains("\"id\":\"${mod_id}\""), "mod id placeholder expanded by processResources");
        assertTrue(json.contains("\"version\":\"${version}\""));
        assertTrue(json.contains("\"environment\":\"*\""), "Universal jar: both dedicated server and client");
        assertTrue(json.contains("\"main\":[\"io.github.codfish789.unilogin.fabric.UniLoginFabric\"]"),
                "common/server entrypoint");
        assertTrue(json.contains("\"client\":[\"io.github.codfish789.unilogin.fabric.client.UniLoginFabricClient\"]"),
                "client entrypoint is declared separately");
        assertTrue(json.contains("\"minecraft\":\"~1.17.1\""), "only 1.17.1.x is supported by this jar");
        assertTrue(json.contains("\"java\":\">=17\""));
        assertTrue(json.contains("\"fabricloader\":\">=0.15.0\""));
        // Fabric API 0.46.1+1.17 ships its umbrella mod under the legacy id "fabric" (the individual
        // modules are separate mods); newer Fabric API generations renamed this id to "fabric-api".
        assertTrue(json.contains("\"fabric\":\"*\""), "Fabric API umbrella mod is a runtime dependency (id 'fabric' on 1.17.1)");
        assertFalse(json.contains("\"fabric-api\":"), "1.17.1 Fabric API has no mod id 'fabric-api'");
        assertTrue(json.contains("\"license\":\"MITNC-1.0\""));
        assertTrue(raw.contains("\"config\": \"unilogin.mixins.json\""), "common/server mixin config registered");
        assertTrue(raw.contains("\"config\": \"unilogin.client.mixins.json\""), "client mixin config registered");
        int idx = raw.indexOf("\"config\": \"unilogin.client.mixins.json\"");
        String surrounding = raw.substring(idx, Math.min(raw.length(), idx + 160));
        assertTrue(surrounding.contains("\"environment\": \"client\""), "client mixins must not load on dedicated server");
        assertFalse(json.contains("1.20"), "no 1.20.x dependency left behind");
        assertFalse(json.contains("1.19"), "no 1.19.x dependency left behind");
        assertFalse(json.contains("1.18"), "no 1.18.x dependency left behind");
    }

    @Test
    void mixinConfigsKeepClientCodeOutOfDedicatedServer() throws Exception {
        String common = squash(read("src/main/resources/unilogin.mixins.json"));
        String client = squash(read("src/main/resources/unilogin.client.mixins.json"));
        assertTrue(common.contains("\"required\":true"));
        assertTrue(common.contains("\"compatibilityLevel\":\"JAVA_17\""));
        assertTrue(common.contains("\"package\":\"io.github.codfish789.unilogin.fabric.mixin\""));
        assertTrue(common.contains("\"PlayerManagerMixin\""), "anti-impersonation guard");
        assertTrue(common.contains("\"ServerPlayNetworkHandlerMixin\""), "packet-level chat/command/interaction guards");
        assertTrue(common.contains("\"ServerPlayerEntityMixin\""), "1.17.1 damage immunity (no ServerLivingEntityEvents)");
        assertFalse(common.contains("MinecraftClientMixin"), "client mixins must not be in the common config");
        assertFalse(common.contains("ClientPlayerInteractionManagerMixin"), "client mixins must not be in the common config");
        assertTrue(client.contains("\"required\":true"));
        assertTrue(client.contains("\"compatibilityLevel\":\"JAVA_17\""));
        assertTrue(client.contains("\"package\":\"io.github.codfish789.unilogin.fabric.client.mixin\""));
        assertTrue(client.contains("\"MinecraftClientMixin\""), "local input lock + popup suppression");
        assertTrue(client.contains("\"ClientPlayerInteractionManagerMixin\""), "local interaction prediction lock");
        assertTrue(client.contains("\"ClientPlayerEntityMixin\""), "P0 2026-12-25: local movement tick freeze");
        assertTrue(client.contains("\"KeyboardInputMixin\""), "P0 2026-12-25: local movement input lock");
        assertFalse(client.contains("ServerPlayNetworkHandlerMixin"), "server mixins must not be in the client config");
        assertFalse(client.contains("ServerPlayerEntityMixin"), "server mixins must not be in the client config");
    }

    @Test
    void refmapResolvesEveryMixinTargetTo1171Intermediary() throws Exception {
        String refmap = read(REFMAP);
        // 1.17.1 Yarn names (not 1.18.2/1.19.4): chat/commands share onGameMessage, sign update is
        // onSignUpdate and merchant trades are onMerchantTradeSelect. The legacy names must be gone.
        for (String target : new String[]{
                "\"onGameMessage\"", "\"onSignUpdate\"", "\"onMerchantTradeSelect\"",
                "\"onPlayerMove\"", "\"onPlayerAction\"", "\"onRequestCommandCompletions\"",
                "\"onClientSettings\"", "\"onDisconnected\"", "\"onPlayerInteractBlock\"",
                "\"onPlayerInteractItem\"", "\"onPlayerInteractEntity\"", "\"onClickSlot\"",
                "\"onCreativeInventoryAction\"", "\"onPickFromInventory\"", "\"onUpdateSelectedSlot\"",
                "\"onButtonClick\"", "\"onCraftRequest\"", "\"onUpdateBeacon\"", "\"onRenameItem\"",
                "\"onClientCommand\"", "\"onClientStatus\"", "\"onVehicleMove\"", "\"onPlayerInput\"",
                "\"doAttack\"", "\"doItemUse\"", "\"handleBlockBreaking\"", "\"setScreen\"",
                "\"tickMovement\"", "\"tick\"",
                "\"attackBlock\"", "\"updateBlockBreakingProgress\"", "\"breakBlock\"",
                "\"interactBlock\"", "\"interactItem\"", "\"attackEntity\"", "\"interactEntity\"",
                "\"interactEntityAtLocation\"", "\"onPlayerConnect\"", "\"damage\"",
                "\"onSpectatorTeleport\"", "\"onPlayerAbilities\"", "\"onStructureBlockUpdate\"",
                "\"onJigsawUpdate\"", "\"onJigsawGenerating\"", "\"onPong\"", "\"onHandSwing\"",
                "\"onCloseHandledScreen\"", "\"onQueryBlockNbt\"", "\"onQueryEntityNbt\"",
                "\"onResourcePackStatus\"", "\"onUpdateDifficulty\"", "\"onUpdateDifficultyLock\"",
                "\"sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V\""}) {
            assertTrue(refmap.contains(target), "refmap is missing resolved 1.17.1 target " + target);
        }
        assertTrue(refmap.contains("ClientPlayerEntityMixin"), "movement-freeze mixin is in the 1.17.1 refmap");
        assertTrue(refmap.contains("KeyboardInputMixin"), "movement-input mixin is in the 1.17.1 refmap");
        for (String stale : new String[]{"\"onChatMessage\"", "\"onCommandExecution\"", "\"onUpdateSign\"",
                "\"onSelectMerchantTrade\""}) {
            assertFalse(refmap.contains(stale), "refmap still contains a non-1.17.1 target " + stale);
        }
        assertTrue(refmap.contains("Lnet/minecraft/class_"), "refmap must map to intermediary class names");
    }

    @Test
    void serverMixinTargetsExistIn1171WithExactDescriptors() throws Exception {
        Class<?> handler = mc("net.minecraft.server.network.ServerPlayNetworkHandler");
        Class<?> chat = mc("net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket");
        Class<?> settings = mc("net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket");
        Object[][] targets = {
                {"onDisconnected", mc("net.minecraft.text.Text")},
                {"onGameMessage", chat},
                {"onRequestCommandCompletions", mc("net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket")},
                {"onClientSettings", settings},
                {"onPlayerMove", mc("net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket")},
                {"onPlayerAction", mc("net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket")},
                {"onPlayerInteractBlock", mc("net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket")},
                {"onPlayerInteractItem", mc("net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket")},
                {"onPlayerInteractEntity", mc("net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket")},
                {"onClickSlot", mc("net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket")},
                {"onCreativeInventoryAction", mc("net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket")},
                {"onPickFromInventory", mc("net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket")},
                {"onUpdateSelectedSlot", mc("net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket")},
                {"onButtonClick", mc("net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket")},
                {"onCraftRequest", mc("net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket")},
                {"onSignUpdate", mc("net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket")},
                {"onUpdateBeacon", mc("net.minecraft.network.packet.c2s.play.UpdateBeaconC2SPacket")},
                {"onRenameItem", mc("net.minecraft.network.packet.c2s.play.RenameItemC2SPacket")},
                {"onMerchantTradeSelect", mc("net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket")},
                {"onClientCommand", mc("net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket")},
                {"onClientStatus", mc("net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket")},
                {"onVehicleMove", mc("net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket")},
                {"onPlayerInput", mc("net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket")},
        };
        for (Object[] t : targets) {
            Method m = declared(handler, (String) t[0], (Class<?>) t[1]);
            assertEquals(void.class, m.getReturnType(), "1.17.1 handler " + t[0] + " returns void");
        }
        // 1.17.1 chat/settings accessors used by the mixin (getLanguage, not language()).
        assertNotNull(declared(chat, "getChatMessage"));
        assertEquals(String.class, declared(chat, "getChatMessage").getReturnType());
        assertEquals(String.class, declared(settings, "getLanguage").getReturnType());

        Class<?> manager = mc("net.minecraft.server.PlayerManager");
        declared(manager, "onPlayerConnect", mc("net.minecraft.network.ClientConnection"),
                mc("net.minecraft.server.network.ServerPlayerEntity"));

        Class<?> player = mc("net.minecraft.server.network.ServerPlayerEntity");
        Method damage = declared(player, "damage", mc("net.minecraft.entity.damage.DamageSource"), float.class);
        assertEquals(boolean.class, damage.getReturnType(), "ServerPlayerEntity#damage(DamageSource,float)");
        assertTrue(mc("net.minecraft.server.world.ServerWorld")
                .isAssignableFrom(declared(player, "getServerWorld").getReturnType()),
                "1.17.1 dimension access is ServerPlayerEntity#getServerWorld() (no covariant getWorld())");
    }

    @Test
    void clientMixinTargetsExistIn1171WithExactDescriptors() throws Exception {
        Class<?> client = mc("net.minecraft.client.MinecraftClient");
        Class<?> screen = mc("net.minecraft.client.gui.screen.Screen");
        assertEquals(void.class, declared(client, "setScreen", screen).getReturnType());
        // 1.17.1: doAttack()/doItemUse()/handleBlockBreaking(boolean) are all void (no Boolean return).
        assertEquals(void.class, declared(client, "doAttack").getReturnType());
        assertEquals(void.class, declared(client, "handleBlockBreaking", boolean.class).getReturnType());
        assertEquals(void.class, declared(client, "doItemUse").getReturnType());
        Field currentScreen = client.getDeclaredField("currentScreen");
        assertEquals(screen, currentScreen.getType(), "MinecraftClient#currentScreen field used by popup guard");

        // P0 2026-12-25: local movement lock (2b2t-style frozen wait lobby). tickMovement is void in
        // 1.17.1; KeyboardInput#tick(boolean) writes the public Input movement flags which we zero.
        Class<?> clientPlayer = mc("net.minecraft.client.network.ClientPlayerEntity");
        assertEquals(void.class, declared(clientPlayer, "tickMovement").getReturnType(),
                "ClientPlayerEntity#tickMovement() is void and cancellable at HEAD");
        Class<?> keyboardInput = mc("net.minecraft.client.input.KeyboardInput");
        Class<?> input = mc("net.minecraft.client.input.Input");
        assertEquals(void.class, declared(keyboardInput, "tick", boolean.class).getReturnType());
        assertTrue(input.isAssignableFrom(keyboardInput), "KeyboardInput extends Input");
        for (String field : new String[]{"movementForward", "movementSideways", "jumping", "sneaking"}) {
            Field f = input.getField(field);
            assertEquals(field.equals("jumping") || field.equals("sneaking") ? boolean.class : float.class,
                    f.getType(), "Input#" + field + " type");
            assertTrue(Modifier.isPublic(f.getModifiers()), "Input#" + field + " is public");
        }

        Class<?> interaction = mc("net.minecraft.client.network.ClientPlayerInteractionManager");
        Class<?> pos = mc("net.minecraft.util.math.BlockPos");
        Class<?> direction = mc("net.minecraft.util.math.Direction");
        Class<?> clientWorld = mc("net.minecraft.client.world.ClientWorld");
        Class<?> playerEntity = mc("net.minecraft.entity.player.PlayerEntity");
        Class<?> world = mc("net.minecraft.world.World");
        Class<?> hand = mc("net.minecraft.util.Hand");
        Class<?> blockHit = mc("net.minecraft.util.hit.BlockHitResult");
        Class<?> entity = mc("net.minecraft.entity.Entity");
        Class<?> entityHit = mc("net.minecraft.util.hit.EntityHitResult");
        Class<?> actionResult = mc("net.minecraft.util.ActionResult");

        assertEquals(boolean.class, declared(interaction, "attackBlock", pos, direction).getReturnType());
        assertEquals(boolean.class, declared(interaction, "updateBlockBreakingProgress", pos, direction).getReturnType());
        assertEquals(boolean.class, declared(interaction, "breakBlock", pos).getReturnType());
        // 1.17.1 passes the ClientWorld / World explicitly (1.18.2 dropped those parameters).
        assertEquals(actionResult, declared(interaction, "interactBlock", clientPlayer, clientWorld, hand, blockHit).getReturnType());
        assertEquals(actionResult, declared(interaction, "interactItem", playerEntity, world, hand).getReturnType());
        assertEquals(void.class, declared(interaction, "attackEntity", playerEntity, entity).getReturnType());
        assertEquals(actionResult, declared(interaction, "interactEntity", playerEntity, entity, hand).getReturnType());
        assertEquals(actionResult, declared(interaction, "interactEntityAtLocation", playerEntity, entity, entityHit, hand).getReturnType());
    }

    @Test
    void reminderPacketsAndLegacyTextApisExistIn1171() throws Exception {
        Class<?> text = mc("net.minecraft.text.Text");
        Class<?> mutable = mc("net.minecraft.text.MutableText");
        Class<?> literal = mc("net.minecraft.text.LiteralText");
        assertTrue(text.isAssignableFrom(literal), "1.17.1 uses LiteralText (no Text.literal)");
        assertNotNull(literal.getConstructor(String.class), "new LiteralText(String)");
        assertTrue(text.isAssignableFrom(mutable));

        Class<?> overlay = mc("net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket");
        assertNotNull(overlay.getConstructor(text), "OverlayMessageS2CPacket(Text) actionbar constructor");
        assertEquals(text, declared(overlay, "getMessage").getReturnType());
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.TitleS2CPacket").getConstructor(text));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.SubtitleS2CPacket").getConstructor(text));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket").getConstructor(int.class, int.class, int.class));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.ClearTitleS2CPacket").getConstructor(boolean.class));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket"));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.TitleS2CPacket").getMethod("write", mc("net.minecraft.network.PacketByteBuf")));
    }

    @Test
    void gson280CompatibilityShimsStayInPlace() throws Exception {
        // Minecraft 1.17.1 ships Gson 2.8.0 (no JsonParser.parseString/parseReader, no
        // JsonObject.keySet, package-private deepCopy). All Gson access in main sources must go
        // through the J8 helpers or the legacy new JsonParser().parse(...) API.
        List<String> offenders = new ArrayList<>();
        try (java.util.stream.Stream<Path> stream = Files.walk(Path.of("src/main/java"))) {
            for (Path p : (Iterable<Path>) stream.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(p, StandardCharsets.UTF_8);
                if (src.contains("JsonParser.parseString(") || src.contains("JsonParser.parseReader(")) {
                    offenders.add(p.getFileName() + ": JsonParser.parseString/parseReader");
                }
                if (src.contains(".keySet()") && src.contains("JsonObject")) {
                    // Map#keySet is fine; guard the specific Gson patterns used before the port.
                    for (String gsonKeySet : new String[]{"root.keySet()", "old.keySet()", "obj.keySet()"}) {
                        if (src.contains(gsonKeySet)) {
                            offenders.add(p.getFileName() + ": JsonObject." + gsonKeySet);
                        }
                    }
                }
                if (src.contains(".deepCopy()") && !src.contains("J8.deepCopy(")) {
                    offenders.add(p.getFileName() + ": raw Gson deepCopy()");
                }
            }
        }
        assertTrue(offenders.isEmpty(), "Gson 2.8.0-incompatible calls remain: " + offenders);
        assertTrue(Files.exists(Path.of("src/main/java/io/github/codfish789/unilogin/core/util/J8.java")),
                "J8 compatibility helper is present");
        String j8 = read("src/main/java/io/github/codfish789/unilogin/core/util/J8.java");
        assertTrue(j8.contains("public static <T extends JsonElement> T deepCopy(T element)"));
        assertTrue(j8.contains("new JsonParser().parse(element.toString())"));
    }

    @Test
    void voidDimensionDatapackUses1171CodecFormat() throws Exception {
        // 1.17.1 FlatChunkGeneratorConfig expects a "structures" object (1.18+ uses
        // "structure_overrides": []), and DimensionType 1.17.1 has no monster_spawn_* fields and
        // parses "infiniburn" as a plain identifier (not a # tag).
        String dim = squash(resource("/data/unilogin/dimension/void.json"));
        assertTrue(dim.contains("\"type\":\"unilogin:void\""), "dimension points at the custom dimension type");
        assertTrue(dim.contains("\"generator\":{\"type\":\"minecraft:flat\""), "flat generator");
        assertTrue(dim.contains("\"biome\":\"minecraft:the_void\""), "the_void biome");
        assertTrue(dim.contains("\"features\":false"), "no features/structures/generation");
        assertTrue(dim.contains("\"lakes\":false"), "no lakes");
        assertTrue(dim.contains("\"layers\":[]"), "zero layers: no terrain blocks at all");
        assertTrue(dim.contains("\"structures\":{\"structures\":{}}"), "1.17.1 structures object: no structures");
        assertFalse(dim.contains("structure_overrides"), "1.18+ structure_overrides is not a 1.17.1 codec key");

        String type = squash(resource("/data/unilogin/dimension_type/void.json"));
        assertTrue(type.contains("\"ultrawarm\":false"));
        assertTrue(type.contains("\"natural\":false"));
        assertTrue(type.contains("\"coordinate_scale\":1.0"));
        assertTrue(type.contains("\"has_skylight\":true"));
        assertTrue(type.contains("\"has_ceiling\":false"));
        assertTrue(type.contains("\"bed_works\":false"));
        assertTrue(type.contains("\"respawn_anchor_works\":false"));
        assertTrue(type.contains("\"has_raids\":false"));
        assertTrue(type.contains("\"piglin_safe\":false"));
        assertTrue(type.contains("\"logical_height\":384"));
        assertTrue(type.contains("\"min_y\":-64"));
        assertTrue(type.contains("\"height\":384"));
        assertTrue(type.contains("\"infiniburn\":\"minecraft:infiniburn_overworld\""), "1.17.1 identifier infiniburn");
        assertFalse(type.contains("#minecraft:infiniburn"), "1.17.1 does not accept tag syntax for infiniburn");
        assertTrue(type.contains("\"effects\":\"minecraft:overworld\""), "overworld-like sky for the empty void");
        assertFalse(type.contains("monster_spawn"), "1.17.1 DimensionType has no monster_spawn_* fields");
    }

    @Test
    void docsCopiesAndUxStandardPresent() throws Exception {
        // After the docs cleanup the branch ships the multilingual README set + the test fixture
        // docs/contracts/protocol-vectors.json (internal docs were removed); README is the
        // deliverable that declares this branch and the exact jar name.
        for (String doc : new String[]{
                "README.md", "README.zh-CN.md", "README.de-DE.md", "docs/contracts/protocol-vectors.json"}) {
            Path p = Path.of(doc);
            assertTrue(Files.exists(p) && Files.size(p) > 0, "required deliverable missing/empty: " + doc);
        }
        String readme = read("README.md");
        assertTrue(readme.contains("1.17.1-Fabric"), "README declares this branch");
        assertTrue(readme.contains("UniLogin-1.0.0-1.17.1-Fabric.jar"), "README names the exact jar");
        assertTrue(Modifier.isPublic(UniLoginServer.class.getModifiers()) && Modifier.isFinal(UniLoginServer.class.getModifiers()));
    }

    /**
     * task-80 (aligned with 1.20.1-Fabric task-76): proves the P0 SpectatorTeleport / C2S deny audit
     * and the P1 pre-void outbound filter are complete against the real 1.17.1 packet/handler shape.
     */
    @Test
    void securityHardeningCoversSpectatorTeleportEveryC2SHandlerAndPreVoidS2CPackets() throws Exception {
        // ---------- P0-1: SpectatorTeleport + classification of every real 1.17.1 C2S handler
        Class<?> handler = mc("net.minecraft.server.network.ServerPlayNetworkHandler");
        Map<String, String> packetToHandler = new TreeMap<>();
        for (Method m : handler.getDeclaredMethods()) {
            if (!m.getName().startsWith("on") || m.getParameterCount() != 1) {
                continue;
            }
            Class<?> p = m.getParameterTypes()[0];
            if (!p.getSimpleName().endsWith("C2SPacket")) {
                continue;
            }
            packetToHandler.putIfAbsent(p.getSimpleName(), m.getName());
        }
        Set<String> classified = new TreeSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        classified.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(classified, new TreeSet<>(packetToHandler.keySet()),
                "every 1.17.1 C2S handler packet must be either denied/guarded or explicitly allow-listed");
        assertEquals(45, packetToHandler.size(), "1.17.1 ServerPlayNetworkHandler C2S handler count");
        assertTrue(packetToHandler.containsKey("SpectatorTeleportC2SPacket"), "1.17.1 SpectatorTeleportC2SPacket handler exists");
        assertEquals("onSpectatorTeleport", packetToHandler.get("SpectatorTeleportC2SPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("SpectatorTeleportC2SPacket"), "P0: spectate denied for locked players");
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("UpdatePlayerAbilitiesC2SPacket"), "abilities packet denied");
        declared(handler, "onSpectatorTeleport", mc("net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket"));
        declared(handler, "onPlayerAbilities", mc("net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket"));
        // Every non-allow-listed handler must have an @Inject at HEAD in the mixin (existing guard or new deny).
        String mixinSrc = read("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java");
        for (Map.Entry<String, String> e : packetToHandler.entrySet()) {
            if (IsolationSecurityPolicy.LOCKED_C2S_ALLOW.contains(e.getKey())) {
                continue;
            }
            assertTrue(mixinSrc.contains("@Inject(method = \"" + e.getValue() + "\""),
                    "ServerPlayNetworkHandlerMixin lacks @Inject for locked handler " + e.getValue()
                            + " (" + e.getKey() + ")");
        }
        // The outbound filter must hook the 1.17.1 funnel: sendPacket(Packet, GenericFutureListener)
        // (the one-argument sendPacket(Packet) delegates to it).
        declared(handler, "sendPacket", mc("net.minecraft.network.Packet"), GenericFutureListener.class);
        assertTrue(mixinSrc.contains("sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V"),
                "outbound pre-void filter must be injected into the 1.17.1 sendPacket funnel");
        String refmap = read(REFMAP);
        assertTrue(refmap.contains("\"sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V\""), "refmap resolves the sendPacket injection");
        assertTrue(refmap.contains("\"onSpectatorTeleport\""), "refmap resolves the spectate deny injection");

        // ---------- P1-2: pre-void S2C drop table vs real 1.17.1 packet classes and runtime filter
        for (String n : IsolationSecurityPolicy.PRE_VOID_S2C_DROP) {
            Class<?> c = mc("net.minecraft.network.packet.s2c.play." + n);
            assertEquals(n, c.getSimpleName(), "policy entry must be a real 1.17.1 S2C packet class: " + n);
        }
        assertEquals(new TreeSet<>(IsolationSecurityPolicy.PRE_VOID_S2C_DROP),
                new TreeSet<>(LockedPacketFilter.preVoidDropSimpleNames()),
                "runtime LockedPacketFilter must mirror IsolationSecurityPolicy.PRE_VOID_S2C_DROP exactly");
        assertEquals(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size(), LockedPacketFilter.preVoidDropClassCount());
        assertTrue(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() >= 50, "broad pre-void world-data drop set");
        // Runtime predicate sanity with real 1.17.1 packets.
        assertTrue(LockedPacketFilter.shouldDropPreVoid(new net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket(
                new net.minecraft.util.math.BlockPos(0, 64, 0), 0f)), "spawn position is world data -> dropped pre-void");
        assertFalse(LockedPacketFilter.shouldDropPreVoid(new net.minecraft.network.packet.s2c.play.TitleS2CPacket(
                new net.minecraft.text.LiteralText("x"))), "title passes pre-void");
        assertFalse(LockedPacketFilter.shouldDropPreVoid(new net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket(
                new net.minecraft.text.LiteralText("x"))), "actionbar passes pre-void");
        assertFalse(LockedPacketFilter.shouldDropPreVoid(new net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket(
                new net.minecraft.util.Identifier("unilogin", "auth"),
                net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create())), "auth CustomPayload passes pre-void");
        assertFalse(LockedPacketFilter.shouldDropPreVoid(null));
        for (String keep : new String[]{"GameJoinS2CPacket", "PlayerRespawnS2CPacket", "KeepAliveS2CPacket",
                "TitleS2CPacket", "SubtitleS2CPacket", "TitleFadeS2CPacket", "ClearTitleS2CPacket",
                "OverlayMessageS2CPacket", "GameMessageS2CPacket", "CommandTreeS2CPacket",
                "SynchronizeRecipesS2CPacket", "InventoryS2CPacket", "PlayerAbilitiesS2CPacket",
                "GameStateChangeS2CPacket", "DifficultyS2CPacket"}) {
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(keep), "pre-void drop set must keep " + keep);
        }
        // The outbound filter policy gating and the void entry ordering are pinned in source as well:
        // enterVoidIsolation must set isolationVoidActive BEFORE changeGameMode/teleport so the void
        // respawn/position/chunk packets are not dropped by the pre-void filter.
        String protection = read("src/main/java/io/github/codfish789/unilogin/fabric/ProtectionManager.java");
        int active = protection.indexOf("s.isolationVoidActive = true;");
        int change = protection.indexOf("player.changeGameMode(GameMode.SPECTATOR);", active);
        assertTrue(active > 0 && change > active, "isolationVoidActive must be set before changeGameMode(SPECTATOR)");
        assertTrue(protection.contains("s.isolationVoidFailed = true;"), "void entry failure marks lockdown fallback");
    }

    /**
     * task-95 (aligned with 1.20.1-Fabric task-82/91): proves the locked-info filter (other-player
     * Team/Scoreboard/BossBar/chat/player-list), the active relock clear packets, the auth resync
     * and their 1.17.1 packet APIs exist with the exact shapes used by the implementation.
     */
    @Test
    void task95LockedMetadataFilterClearAndResyncApisExistIn1171() throws Exception {
        // ---------- locked-info drop table vs real 1.17.1 S2C classes / runtime filter
        for (String n : IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP) {
            Class<?> c = mc("net.minecraft.network.packet.s2c.play." + n);
            assertEquals(n, c.getSimpleName(), "locked-info policy entry must be a real 1.17.1 S2C class: " + n);
        }
        assertEquals(new TreeSet<>(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP),
                new TreeSet<>(LockedPacketFilter.lockedInfoDropSimpleNames()),
                "runtime LockedPacketFilter LOCKED_INFO_DROP must mirror the policy set");
        assertEquals(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(), LockedPacketFilter.lockedInfoDropClassCount());
        assertTrue(LockedPacketFilter.shouldDropLockedInfo(new net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket(
                new net.minecraft.text.LiteralText("h"), new net.minecraft.text.LiteralText("f"))), "tab header/footer dropped while locked");
        assertFalse(LockedPacketFilter.shouldDropLockedInfo(new net.minecraft.network.packet.s2c.play.TitleS2CPacket(
                new net.minecraft.text.LiteralText("x"))), "title still passes locked filter");
        assertFalse(LockedPacketFilter.shouldDropLockedInfo(null));
        // selective 1.17.1 GameMessageS2CPacket filter: other-player chat/join-leave dropped, own feedback kept
        java.util.UUID zero = new java.util.UUID(0L, 0L);
        assertTrue(LockedPacketFilter.shouldDropLockedGameMessage(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(
                new net.minecraft.text.LiteralText("hi from Bob"), net.minecraft.network.MessageType.CHAT,
                java.util.UUID.randomUUID()), java.util.UUID.randomUUID()), "other-player chat must be dropped while locked");
        assertFalse(LockedPacketFilter.shouldDropLockedGameMessage(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(
                new net.minecraft.text.LiteralText("[UniLogin] Not registered. Use /register <password> <confirm>"),
                net.minecraft.network.MessageType.CHAT, zero), java.util.UUID.randomUUID()), "UniLogin zero-sender feedback must pass");
        assertTrue(LockedPacketFilter.shouldDropLockedGameMessage(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(
                new net.minecraft.text.TranslatableText("multiplayer.player.joined", "Bob"),
                net.minecraft.network.MessageType.SYSTEM, zero), java.util.UUID.randomUUID()), "vanilla join broadcast dropped while locked");
        assertFalse(LockedPacketFilter.shouldDropLockedGameMessage(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(
                new net.minecraft.text.LiteralText("Incorrect password."), net.minecraft.network.MessageType.CHAT, zero),
                java.util.UUID.randomUUID()), "error feedback must pass");
        assertFalse(LockedPacketFilter.shouldDropLockedGameMessage(null, java.util.UUID.randomUUID()));
        // ---------- 1.17.1 APIs used by clear / hide / resync (reflection against real classes)
        Class<?> teamPacket = mc("net.minecraft.network.packet.s2c.play.TeamS2CPacket");
        assertEquals(teamPacket, declared(teamPacket, "updateRemovedTeam", mc("net.minecraft.scoreboard.Team")).getReturnType());
        assertEquals(teamPacket, declared(teamPacket, "updateTeam", mc("net.minecraft.scoreboard.Team"), boolean.class).getReturnType());
        Class<?> objPacket = mc("net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket");
        assertEquals(int.class, objPacket.getField("REMOVE_MODE").getType());
        assertNotNull(objPacket.getConstructor(mc("net.minecraft.scoreboard.ScoreboardObjective"), int.class));
        Class<?> spuPacket = mc("net.minecraft.network.packet.s2c.play.ScoreboardPlayerUpdateS2CPacket");
        assertNotNull(spuPacket.getConstructor(mc("net.minecraft.scoreboard.ServerScoreboard$UpdateMode"), String.class, String.class, int.class));
        assertNotNull(mc("net.minecraft.scoreboard.ServerScoreboard$UpdateMode").getField("REMOVE"));
        Class<?> dispPacket = mc("net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket");
        assertNotNull(dispPacket.getConstructor(int.class, mc("net.minecraft.scoreboard.ScoreboardObjective")));
        Class<?> barPacket = mc("net.minecraft.network.packet.s2c.play.BossBarS2CPacket");
        assertNotNull(barPacket.getMethod("add", mc("net.minecraft.entity.boss.BossBar")));
        assertNotNull(barPacket.getMethod("remove", java.util.UUID.class));
        assertNotNull(mc("net.minecraft.entity.boss.ServerBossBar").getMethod("getPlayers"));
        assertNotNull(mc("net.minecraft.entity.boss.BossBarManager").getMethod("getAll"));
        assertNotNull(mc("net.minecraft.server.MinecraftServer").getMethod("getBossBarManager"));
        // 1.17.1 player list: single PlayerListS2CPacket(Action, Collection<ServerPlayerEntity>) (no PlayerRemoveS2CPacket)
        Class<?> plPacket = mc("net.minecraft.network.packet.s2c.play.PlayerListS2CPacket");
        Class<?> plAction = mc("net.minecraft.network.packet.s2c.play.PlayerListS2CPacket$Action");
        assertNotNull(plAction.getField("ADD_PLAYER"));
        assertNotNull(plAction.getField("REMOVE_PLAYER"));
        assertNotNull(plPacket.getConstructor(plAction, java.util.Collection.class));
        assertNotNull(mc("net.minecraft.network.packet.s2c.play.PlayerListS2CPacket$Entry").getMethod("getProfile"));
        assertNotNull(plPacket.getMethod("getEntries"));
        // scoreboard surface
        Class<?> sb = mc("net.minecraft.scoreboard.Scoreboard");
        assertNotNull(sb.getMethod("getTeams"));
        assertNotNull(sb.getMethod("getObjectives"));
        assertNotNull(sb.getMethod("getAllPlayerScores", mc("net.minecraft.scoreboard.ScoreboardObjective")));
        assertNotNull(sb.getMethod("getObjectiveForSlot", int.class));
        assertNotNull(sb.getMethod("setObjectiveSlot", int.class, mc("net.minecraft.scoreboard.ScoreboardObjective")));
        assertNotNull(mc("net.minecraft.scoreboard.ServerScoreboard").getMethod("createChangePackets", mc("net.minecraft.scoreboard.ScoreboardObjective")));
        java.lang.reflect.Field slotCount = sb.getField("DISPLAY_SLOT_COUNT");
        assertEquals(19, slotCount.getInt(null), "all 19 scoreboard display slots must be cleared on relock");
        // GameMessage/TranslatableText shape used by the selective filter
        Class<?> gm = mc("net.minecraft.network.packet.s2c.play.GameMessageS2CPacket");
        assertNotNull(gm.getMethod("getLocation"));
        assertNotNull(gm.getMethod("getSender"));
        assertNotNull(mc("net.minecraft.text.TranslatableText").getMethod("getKey"));
        // ---------- source pins: relock clear + auth resync ordering and bypass
        String serverSrc = read("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        String mixinSrc = read("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java");
        for (String needed : new String[]{"clearScoreboardTeamBossBarForLocked", "hideOtherPlayersInList",
                "resyncPlayerListAfterAuth", "resyncScoreboardAndBossBarsAfterAuth", "shouldFilterLockedInfo",
                "isIsolationListSyncBypass", "isolationListSyncBypass = false"}) {
            assertTrue(serverSrc.contains(needed), "UniLoginServer missing task-95 piece: " + needed);
        }
        int relock = serverSrc.indexOf("private void relockAfterLogout(");
        int onRelock = serverSrc.indexOf("ProtectionManager.onRelock(s, player);", relock);
        int hide = serverSrc.indexOf("hideOtherPlayersInList(player);", onRelock);
        int clear = serverSrc.indexOf("clearScoreboardTeamBossBarForLocked(player);", hide);
        assertTrue(relock > 0 && onRelock > relock && hide > onRelock && clear > hide,
                "relockAfterLogout must call hideOtherPlayersInList + clearScoreboardTeamBossBarForLocked after onRelock");
        int fin = serverSrc.indexOf("private void finalizeAuthSuccess(");
        int unlock = serverSrc.indexOf("ProtectionManager.onUnlock(s, player);", fin);
        int plResync = serverSrc.indexOf("resyncPlayerListAfterAuth(player);", unlock);
        int sbResync = serverSrc.indexOf("resyncScoreboardAndBossBarsAfterAuth(player);", plResync);
        assertTrue(fin > 0 && unlock > fin && plResync > unlock && sbResync > plResync,
                "finalizeAuthSuccess must resync player list + scoreboard/bossbars after onUnlock");
        // clear packets must be sent under isolationListSyncBypass and include every removal kind
        int clearM = serverSrc.indexOf("public void clearScoreboardTeamBossBarForLocked(");
        int clearEnd = serverSrc.indexOf("public void hideOtherPlayersInList(", clearM);
        String clearBody = serverSrc.substring(clearM, clearEnd);
        for (String op : new String[]{"isolationListSyncBypass = true", "TeamS2CPacket.updateRemovedTeam(team)",
                "ScoreboardPlayerUpdateS2CPacket", "ServerScoreboard.UpdateMode.REMOVE",
                "ScoreboardObjectiveUpdateS2CPacket", "REMOVE_MODE", "ScoreboardDisplayS2CPacket",
                "BossBarS2CPacket.remove(bar.getUuid())", "DISPLAY_SLOT_COUNT"}) {
            assertTrue(clearBody.contains(op), "clearScoreboardTeamBossBarForLocked missing: " + op);
        }
        assertTrue(mixinSrc.contains("unilogin$filterLockedOutbound"), "mixin must filter locked info + pre-void together");
        for (String op : new String[]{"shouldFilterLockedInfo(player)", "isIsolationListSyncBypass(player)",
                "shouldDropLockedGameMessage(gm, player.getUuid())", "shouldDropLockedInfo(packet)",
                "PlayerListS2CPacket", "new PlayerListS2CPacket(pl.getAction(), List.of(player))",
                "shouldFilterPreVoidOutbound(player)"}) {
            assertTrue(mixinSrc.contains(op), "sendPacket filter missing: " + op);
        }
    }

    @Test
    void lockedWhispersAndTeamChatDoNotHideAuthenticationFeedback() {
        UUID self = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID system = new UUID(0, 0);
        for (String key : List.of("commands.message.display.incoming", "chat.type.team.text",
                "chat.type.team.sent", "chat.type.emote", "death.attack.player")) {
            for (UUID sender : List.of(other, system)) {
                assertTrue(LockedPacketFilter.shouldDropLockedGameMessage(new GameMessageS2CPacket(
                        new TranslatableText(key, "Bob", "secret"), MessageType.SYSTEM, sender), self), key);
            }
        }
        assertTrue(LockedPacketFilter.shouldDropLockedGameMessage(new GameMessageS2CPacket(
                new LiteralText("private message"), MessageType.SYSTEM, other), self));
        for (MessageType type : List.of(MessageType.CHAT, MessageType.SYSTEM, MessageType.GAME_INFO)) {
            for (UUID sender : List.of(system, self)) {
                assertFalse(LockedPacketFilter.shouldDropLockedGameMessage(new GameMessageS2CPacket(
                        new LiteralText("[UniLogin] Incorrect password."), type, sender), self));
            }
        }
    }
}
