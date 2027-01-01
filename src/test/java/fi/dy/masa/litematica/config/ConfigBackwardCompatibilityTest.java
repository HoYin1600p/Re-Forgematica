package fi.dy.masa.litematica.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigBackwardCompatibilityTest
{
    private static final String CONFIGS_REL_PATH = "src/main/java/fi/dy/masa/litematica/config/Configs.java";
    private static final String HOTKEYS_REL_PATH = "src/main/java/fi/dy/masa/litematica/config/Hotkeys.java";

    private static final Pattern WILDCARD_IMPORT = Pattern.compile("^\\s*import\\s+[^;]*\\*\\s*;", Pattern.MULTILINE);
    private static final Pattern CLASS_HEADER = Pattern.compile("\\bpublic\\s+static\\s+class\\s+(Generic|Visuals|InfoOverlays|Colors)\\b");
    private static final Pattern CONFIG_DECL = Pattern.compile(
            "\\bpublic\\s+static\\s+final\\s+Config\\w+\\s+(\\w+)\\s*=\\s*new\\s+Config\\w+\\s*\\(\\s*\"([^\"]+)\""
    );
    private static final Pattern LIST_DECL = Pattern.compile(
            "\\bpublic\\s+static\\s+final\\s+(?:ImmutableList<[^>]+>|List<[^>]+>)\\s+(OPTIONS|HOTKEY_LIST)\\s*=\\s*ImmutableList\\.of\\((.*?)\\)\\s*;",
            Pattern.DOTALL
    );

    @Test
    void configsHasNoWildcardImports() throws IOException
    {
        String source = Files.readString(resolveRepoFile(CONFIGS_REL_PATH), StandardCharsets.UTF_8);
        Matcher matcher = WILDCARD_IMPORT.matcher(stripLineComments(source));
        assertFalse(matcher.find(), "Configs.java must not contain wildcard imports");
    }

    @Test
    void baselineConfigKeysAreRegisteredWithoutDuplicates() throws IOException
    {
        String configsSource = Files.readString(resolveRepoFile(CONFIGS_REL_PATH), StandardCharsets.UTF_8);
        Map<String, List<String>> activeKeysByCategory = new LinkedHashMap<>();

        for (String category : List.of("Generic", "Visuals", "InfoOverlays", "Colors"))
        {
            String body = extractCategoryBody(configsSource, category);
            activeKeysByCategory.put(category, parseActiveJsonKeys(body, category, "OPTIONS"));
        }

        List<String> genericKeys = activeKeysByCategory.get("Generic");
        assertContainsKeys(genericKeys, "Generic.OPTIONS",
                "renderThreadNoTimeout",
                "serverStorageScopeFromCommands",
                "serverStorageScopeCommands",
                "serverStorageScopeInitial",
                "sophisticatedBackpacksAvoidSwappingTools",
                "printerMode",
                "printerInterval",
                "printerRange",
                "highlightBlockInInventory"
        );

        List<String> colorKeys = activeKeysByCategory.get("Colors");
        assertContainsKeys(colorKeys, "Colors.OPTIONS", "hightlightBlockInInventoryColor");
        assertFalse(colorKeys.contains("highlightBlockInInventoryColor"),
                "Colors.OPTIONS must preserve upstream key spelling 'hightlightBlockInInventoryColor'");

        String hotkeysSource = Files.readString(resolveRepoFile(HOTKEYS_REL_PATH), StandardCharsets.UTF_8);
        List<String> hotkeyKeys = parseActiveJsonKeys(hotkeysSource, "Hotkeys", "HOTKEY_LIST");
        assertContainsKeys(hotkeyKeys, "Hotkeys.HOTKEY_LIST",
                "printerActivation",
                "printerToggle"
        );
    }

    private static void assertContainsKeys(List<String> actualKeys, String listName, String... expectedKeys)
    {
        Set<String> actualSet = new HashSet<>(actualKeys);
        for (String key : expectedKeys)
        {
            assertTrue(actualSet.contains(key), listName + " must actively contain JSON key '" + key + "'");
        }
    }

    private static List<String> parseActiveJsonKeys(String source, String ownerName, String listFieldName)
    {
        Map<String, String> fieldToKey = new HashMap<>();
        Matcher declMatcher = CONFIG_DECL.matcher(source);
        while (declMatcher.find())
        {
            String fieldName = declMatcher.group(1);
            String jsonKey = declMatcher.group(2);
            String previous = fieldToKey.put(fieldName, jsonKey);
            assertEquals(null, previous, ownerName + " declares duplicate config field '" + fieldName + "'");
        }

        Matcher listMatcher = LIST_DECL.matcher(source);
        assertTrue(listMatcher.find(), "Could not locate " + ownerName + "." + listFieldName);
        assertEquals(listFieldName, listMatcher.group(1), "Unexpected list field name in " + ownerName);

        String rawEntries = stripLineComments(listMatcher.group(2));
        List<String> activeKeys = new ArrayList<>();
        Set<String> seenFields = new HashSet<>();
        Set<String> seenKeys = new HashSet<>();

        for (String token : rawEntries.split(","))
        {
            String fieldName = token.trim();
            if (fieldName.isEmpty())
            {
                continue;
            }

            assertTrue(seenFields.add(fieldName),
                    ownerName + "." + listFieldName + " contains duplicate field '" + fieldName + "'");
            String jsonKey = fieldToKey.get(fieldName);
            assertNotNull(jsonKey,
                    ownerName + "." + listFieldName + " references undeclared field '" + fieldName + "'");
            assertFalse(jsonKey.isEmpty(),
                    ownerName + "." + fieldName + " has an empty JSON key");
            assertTrue(seenKeys.add(jsonKey),
                    ownerName + "." + listFieldName + " contains duplicate JSON key '" + jsonKey + "'");

            activeKeys.add(jsonKey);
        }

        assertFalse(activeKeys.isEmpty(), ownerName + "." + listFieldName + " must not be empty");
        assertFalse(listMatcher.find(), ownerName + " must declare only one " + listFieldName + " list");
        return activeKeys;
    }

    private static String extractCategoryBody(String source, String categoryName)
    {
        Matcher header = CLASS_HEADER.matcher(source);
        while (header.find())
        {
            if (categoryName.equals(header.group(1)))
            {
                int openBrace = source.indexOf('{', header.end());
                assertTrue(openBrace >= 0, "Missing opening brace for class " + categoryName);
                int depth = 0;
                for (int i = openBrace; i < source.length(); i++)
                {
                    char c = source.charAt(i);
                    if (c == '{')
                    {
                        depth++;
                    }
                    else if (c == '}')
                    {
                        depth--;
                        if (depth == 0)
                        {
                            return source.substring(openBrace + 1, i);
                        }
                    }
                }
                throw new AssertionError("Unclosed class body for " + categoryName);
            }
        }
        throw new AssertionError("Missing config category class " + categoryName);
    }

    private static String stripLineComments(String text)
    {
        StringBuilder out = new StringBuilder(text.length());
        for (String line : text.split("\n", -1))
        {
            int idx = line.indexOf("//");
            if (idx >= 0)
            {
                out.append(line, 0, idx);
            }
            else
            {
                out.append(line);
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static Path resolveRepoFile(String relativePath)
    {
        Path dir = Paths.get("").toAbsolutePath().normalize();
        while (dir != null)
        {
            Path candidate = dir.resolve(relativePath);
            if (Files.isRegularFile(candidate))
            {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new AssertionError("Unable to locate repository file: " + relativePath);
    }
}
