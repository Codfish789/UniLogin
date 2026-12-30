package io.github.codfish789.unilogin.fabric;

import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.18.2-Fabric resource/packaging invariants (pure JVM, no Minecraft classes).
 *
 * <p>Covers the branch-specific additions on top of the shared contract/security suite: the
 * pinned toolchain coordinates, the Universal (server + optional client) entrypoint split, the
 * mixin environment separation that keeps client-only classes out of a dedicated server, and the
 * datapack JSON that defines the empty {@code unilogin:void} isolation dimension.
 */
class Fabric1182ResourcesTest {
    private static String read(String relative) throws Exception {
        Path p = Path.of(relative);
        assertTrue(Files.exists(p), "missing file: " + p.toAbsolutePath());
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static Properties gradleProperties() throws Exception {
        Properties props = new Properties();
        try (Reader r = Files.newBufferedReader(Path.of("gradle.properties"), StandardCharsets.UTF_8)) {
            props.load(r);
        }
        return props;
    }

    private static String squash(String json) {
        return json.replaceAll("\\s+", "");
    }

    @Test
    void gradlePropertiesPin1182FabricToolchain() throws Exception {
        Properties p = gradleProperties();
        assertEquals("1.18.2", p.getProperty("minecraft_version"), "Minecraft version");
        assertEquals("1.18.2+build.4", p.getProperty("yarn_mappings"), "Yarn mappings for 1.18.2");
        assertEquals("0.16.14", p.getProperty("loader_version"), "Fabric Loader 0.16.x");
        assertEquals("1.7.4", p.getProperty("loom_version"), "Fabric Loom");
        assertEquals("0.77.0+1.18.2", p.getProperty("fabric_version"), "Fabric API must be a real 1.18.2 build");
        assertTrue(p.getProperty("fabric_version").endsWith("+1.18.2"), "Fabric API must target 1.18.2");
        assertEquals("1.0.0", p.getProperty("mod_version"));
        assertEquals("io.github.codfish789", p.getProperty("maven_group"));
        assertEquals("unilogin", p.getProperty("mod_id"));
        assertEquals("UniLogin-1.0.0-1.18.2-Fabric", p.getProperty("archives_base_name"),
                "single Universal jar name UniLogin-<mod>-<mc>-<loader>");
        String build = read("build.gradle");
        assertTrue(build.contains("options.release = 17"), "compile target must stay Java 17 (class major 61)");
        assertTrue(build.contains("id 'fabric-loom'"), "Fabric Loom build");
        assertTrue(build.contains("archiveFileName = \"${project.archives_base_name}.jar\""), "fixed jar file name");
        assertTrue(build.contains("inputFile.set(tasks.named('shadowJar')"), "remap the isolated dependencies");
        assertTrue(build.contains("mergeServiceFiles()"), "relocate MariaDB service providers");
        assertTrue(build.contains("relocate 'org.h2'"), "isolate embedded drivers");
        assertFalse(build.contains("relocate 'org.sqlite'"), "preserve SQLite JNI bindings");
    }

    @Test
    void fabricModJsonDeclaresUniversal1182Entrypoints() throws Exception {
        String raw = read("src/main/resources/fabric.mod.json");
        String json = squash(raw);
        assertTrue(json.contains("\"id\":\"${mod_id}\""), "mod id placeholder expanded by processResources");
        assertTrue(json.contains("\"version\":\"${version}\""));
        assertTrue(json.contains("\"environment\":\"*\""), "Universal jar: both dedicated server and client");
        assertTrue(json.contains("\"main\":[\"io.github.codfish789.unilogin.fabric.UniLoginFabric\"]"),
                "common/server entrypoint");
        assertTrue(json.contains("\"client\":[\"io.github.codfish789.unilogin.fabric.client.UniLoginFabricClient\"]"),
                "client entrypoint is declared separately");
        assertTrue(json.contains("\"minecraft\":\"~1.18.2\""), "only 1.18.2.x is supported by this jar");
        assertTrue(json.contains("\"java\":\">=17\""));
        assertTrue(json.contains("\"fabricloader\":\">=0.15.0\""));
        assertTrue(json.contains("\"fabric-api\":\"*\""), "Fabric API is a runtime dependency, provided by the environment");
        assertTrue(json.contains("\"license\":\"MITNC-1.0\""));
        assertTrue(raw.contains("\"config\": \"unilogin.mixins.json\""), "common/server mixin config registered");
        assertTrue(raw.contains("\"config\": \"unilogin.client.mixins.json\""), "client mixin config registered");
        // Client mixin config must be restricted to the physical client.
        int idx = raw.indexOf("\"config\": \"unilogin.client.mixins.json\"");
        String surrounding = raw.substring(idx, Math.min(raw.length(), idx + 160));
        assertTrue(surrounding.contains("\"environment\": \"client\""), "client mixins must not load on dedicated server");
        assertFalse(json.contains("1.20"), "no 1.20.x dependency left behind");
        assertFalse(json.contains("1.19"), "no 1.19.x dependency left behind");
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
        assertTrue(common.contains("\"ServerLoginNetworkHandlerMixin\""), "task-99 early duplicate-login pre-check");
        assertTrue(common.contains("\"ServerPlayerEntityMixin\""), "1.18.2 damage immunity (no ServerLivingEntityEvents)");
        assertFalse(common.contains("MinecraftClientMixin"), "client mixins must not be in the common config");
        assertFalse(common.contains("ClientPlayerInteractionManagerMixin"), "client mixins must not be in the common config");
        assertTrue(client.contains("\"required\":true"));
        assertTrue(client.contains("\"compatibilityLevel\":\"JAVA_17\""));
        assertTrue(client.contains("\"package\":\"io.github.codfish789.unilogin.fabric.client.mixin\""));
        assertTrue(client.contains("\"MinecraftClientMixin\""), "local input lock + popup suppression");
        assertTrue(client.contains("\"ClientPlayerInteractionManagerMixin\""), "local interaction prediction lock");
        assertTrue(client.contains("\"ClientPlayerEntityMixin\""), "task-77 local movement input freeze");
        assertFalse(client.contains("ServerPlayNetworkHandlerMixin"), "server mixins must not be in the client config");
        assertFalse(client.contains("ServerPlayerEntityMixin"), "server mixins must not be in the client config");
    }

    @Test
    void voidDimensionDatapackIsEmptyFlatTheVoid() throws Exception {
        String dim = squash(read("src/main/resources/data/unilogin/dimension/void.json"));
        assertTrue(dim.contains("\"type\":\"unilogin:void\""), "dimension points at the custom dimension type");
        assertTrue(dim.contains("\"generator\":{\"type\":\"minecraft:flat\""), "flat generator");
        assertTrue(dim.contains("\"biome\":\"minecraft:the_void\""), "the_void biome");
        assertTrue(dim.contains("\"features\":false"), "no features/structures/generation");
        assertTrue(dim.contains("\"lakes\":false"), "no lakes");
        assertTrue(dim.contains("\"layers\":[]"), "zero layers: no terrain blocks at all");
        assertTrue(dim.contains("\"structure_overrides\":[]"), "no structure overrides");

        String type = squash(read("src/main/resources/data/unilogin/dimension_type/void.json"));
        assertTrue(type.contains("\"ultrawarm\":false"));
        assertTrue(type.contains("\"natural\":true"));
        assertTrue(type.contains("\"coordinate_scale\":1.0"));
        assertTrue(type.contains("\"has_skylight\":true"));
        assertTrue(type.contains("\"has_ceiling\":false"));
        assertTrue(type.contains("\"bed_works\":false"));
        assertTrue(type.contains("\"respawn_anchor_works\":false"));
        assertTrue(type.contains("\"has_raids\":false"));
        assertTrue(type.contains("\"piglin_safe\":false"));
        assertTrue(type.contains("\"min_y\":-64"));
        assertTrue(type.contains("\"height\":384"));
        assertTrue(type.contains("\"logical_height\":384"));
        assertTrue(type.contains("\"effects\":\"minecraft:overworld\""), "overworld-like sky for the empty void");
        assertTrue(type.contains("\"monster_spawn_light_level\":0"));
        assertTrue(type.contains("\"monster_spawn_block_light_limit\":0"));
    }

    @Test
    void multilingualReadmesAndLicensePresent() throws Exception {
        // docs cleanup (2026-12-27): internal CONTRACT/UX/VERIFICATION docs were removed from the
        // repository; the deliverable docs are the multilingual README set + LICENSE + the frozen
        // protocol-vector fixture used by ProtocolVectorsTest.
        for (String doc : new String[]{"LICENSE", "README.md", "README.de-DE.md", "README.es-ES.md",
                "README.fr-FR.md", "README.ja-JP.md", "README.ko-KR.md", "README.pt-BR.md",
                "README.ru-RU.md", "README.zh-CN.md", "README.zh-TW.md",
                "docs/contracts/protocol-vectors.json"}) {
            Path p = Path.of(doc);
            assertTrue(Files.exists(p) && Files.size(p) > 0, "required deliverable missing/empty: " + doc);
        }
        for (String r : new String[]{"README.md", "README.de-DE.md", "README.es-ES.md", "README.fr-FR.md",
                "README.ja-JP.md", "README.ko-KR.md", "README.pt-BR.md", "README.ru-RU.md",
                "README.zh-CN.md", "README.zh-TW.md"}) {
            String readme = read(r);
            assertTrue(readme.contains("1.18.2-Fabric"), r + " declares this branch");
            assertTrue(readme.contains("UniLogin-1.0.0-1.18.2-Fabric.jar"), r + " names the exact jar");
        }
        assertTrue(read("LICENSE").contains("MITNC"), "MITNC-1.0 license text present");
    }
}
