package org.thinkingstudio.forgematica;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildMetadataSmokeTest {
    @Test
    void modsTomlDeclaresExpectedMetadataAndRanges() throws IOException {
        try (InputStream stream = BuildMetadataSmokeTest.class.getResourceAsStream("/META-INF/mods.toml")) {
            assertNotNull(stream, "META-INF/mods.toml must be present on the classpath");
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertTrue(content.contains("displayTest = \"IGNORE_ALL_VERSION\""), "Expected displayTest = IGNORE_ALL_VERSION");
            assertTrue(content.contains("loaderVersion = \"[40,)\""), "Expected loaderVersion = [40,)");
            assertTrue(content.contains("versionRange = \"[40.2,41)\""), "Expected forge versionRange = [40.2,41)");
            assertTrue(content.contains("versionRange = \"[1.18.2,1.19)\""), "Expected minecraft versionRange = [1.18.2,1.19)");
            assertTrue(content.contains("versionRange = \"[0.1.13,)\""), "Expected mafglib versionRange = [0.1.13,)");
            assertTrue(content.contains("side = \"CLIENT\""), "Expected mafglib side = CLIENT");
            assertFalse(content.contains("${version}"), "Expected version placeholder to be expanded");
        }
    }

    @Test
    void sourceXcfTexturesAreExcludedFromResources() {
        assertNull(
                BuildMetadataSmokeTest.class.getResource("/assets/forgematica/textures/xcf/gui_widgets.xcf"),
                "gui_widgets.xcf must be excluded from packaged resources"
        );
    }
}
