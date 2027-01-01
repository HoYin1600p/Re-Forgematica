package org.thinkingstudio.forgematica;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class LangResourceParityTest
{
    private static final String LANG_DIR_REL = "src/main/resources/assets/forgematica/lang";
    private static final String JAVA_SRC_REL = "src/main/java";

    private static final int MIN_ZH_EXTRA_MALILIB_KEYS = 393;

    private static final Pattern FORMAT_SPEC_PATTERN =
            Pattern.compile("%(?:(\\d+)\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z%]");

    private static final List<String> TRANSLATION_KEY_PREFIXES = List.of(
            "litematica.error.",
            "litematica.message.",
            "litematica.info.",
            "litematica.gui.",
            "litematica.hud.",
            "litematica.label.",
            "litematica.tool_hud.",
            "litematica.tool_mode.",
            "litematica.hotkeys.",
            "litematica.warning.",
            "key.forgematica.",
            "key.categories.forgematica"
    );

    @Test
    void allLangFilesAreValidUniqueNonEmptyUtf8Json() throws IOException
    {
        for (String fileName : List.of("en_us.json", "ru_ru.json", "zh_cn.json"))
        {
            Map<String, String> map = loadStrictLangFile(fileName);
            assertFalse(map.isEmpty(), fileName + " must not be empty");
            for (Map.Entry<String, String> entry : map.entrySet())
            {
                assertFalse(entry.getKey().isEmpty(), fileName + " contains an empty key");
                assertFalse(entry.getValue().isBlank(),
                        fileName + " contains a blank value for key '" + entry.getKey() + "'");
                assertNoStrayPercent(fileName, entry.getKey(), entry.getValue());
            }
        }
    }

    private record LangFiles(Map<String, String> en, Map<String, String> ru, Map<String, String> zh) {}

    private static LangFiles loadAllLangFiles() throws IOException
    {
        return new LangFiles(
                loadStrictLangFile("en_us.json"),
                loadStrictLangFile("ru_ru.json"),
                loadStrictLangFile("zh_cn.json"));
    }

    @Test
    void translationsCoverAllEnglishKeysAndPreserveZhMalilibKeys() throws IOException
    {
        LangFiles langs = loadAllLangFiles();

        Set<String> missingInRu = new TreeSet<>(langs.en().keySet());
        missingInRu.removeAll(langs.ru().keySet());
        assertTrue(missingInRu.isEmpty(), "ru_ru.json is missing keys from en_us.json: " + missingInRu);

        Set<String> missingInZh = new TreeSet<>(langs.en().keySet());
        missingInZh.removeAll(langs.zh().keySet());
        assertTrue(missingInZh.isEmpty(), "zh_cn.json is missing keys from en_us.json: " + missingInZh);

        Set<String> extraInZh = new TreeSet<>(langs.zh().keySet());
        extraInZh.removeAll(langs.en().keySet());
        assertTrue(extraInZh.size() >= MIN_ZH_EXTRA_MALILIB_KEYS,
                "zh_cn.json must preserve extra MaLiLib keys (expected >= "
                        + MIN_ZH_EXTRA_MALILIB_KEYS + ", found " + extraInZh.size() + ")");
    }

    @Test
    void formatSpecifiersMatchEnglishAcrossAllSharedKeys() throws IOException
    {
        LangFiles langs = loadAllLangFiles();

        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<String, String> entry : langs.en().entrySet())
        {
            String key = entry.getKey();
            List<String> enSpecs = extractFormatSpecifiers(entry.getValue());

            String ruVal = langs.ru().get(key);
            if (ruVal != null)
            {
                List<String> ruSpecs = extractFormatSpecifiers(ruVal);
                if (!enSpecs.equals(ruSpecs))
                {
                    mismatches.add("ru_ru.json key '" + key + "': expected " + enSpecs + " but got " + ruSpecs);
                }
            }

            String zhVal = langs.zh().get(key);
            if (zhVal != null)
            {
                List<String> zhSpecs = extractFormatSpecifiers(zhVal);
                if (!enSpecs.equals(zhSpecs))
                {
                    mismatches.add("zh_cn.json key '" + key + "': expected " + enSpecs + " but got " + zhSpecs);
                }
            }
        }

        assertTrue(mismatches.isEmpty(), "Format specifier mismatches found:\n" + String.join("\n", mismatches));
    }

    @Test
    void allLiteralTranslationKeysInJavaSourceExistInEnUs() throws IOException
    {
        Map<String, String> en = loadStrictLangFile("en_us.json");
        Path javaRoot = resolveRepoPath(JAVA_SRC_REL);
        Map<String, List<String>> missing = new TreeMap<>();

        try (Stream<Path> paths = Files.walk(javaRoot))
        {
            List<Path> javaFiles = paths
                    .filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                    .sorted()
                    .toList();

            for (Path file : javaFiles)
            {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                String rel = javaRoot.getParent().getParent().relativize(file).toString().replace('\\', '/');
                for (String literal : extractStaticKeyLiterals(source))
                {
                    if (!en.containsKey(literal))
                    {
                        missing.computeIfAbsent(literal, k -> new ArrayList<>()).add(rel);
                    }
                }
            }
        }

        assertTrue(missing.isEmpty(), "Literal translation keys missing from en_us.json:\n" + formatMissing(missing));
    }

    private static Map<String, String> loadStrictLangFile(String fileName) throws IOException
    {
        Path path = resolveRepoPath(LANG_DIR_REL + "/" + fileName);
        byte[] bytes = Files.readAllBytes(path);

        assertFalse(bytes.length >= 3
                        && (bytes[0] & 0xFF) == 0xEF
                        && (bytes[1] & 0xFF) == 0xBB
                        && (bytes[2] & 0xFF) == 0xBF,
                fileName + " must not contain a UTF-8 BOM");

        String text;
        try
        {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        }
        catch (CharacterCodingException e)
        {
            fail(fileName + " is not valid UTF-8: " + e.getMessage());
            return Map.of();
        }

        Map<String, String> entries = new LinkedHashMap<>();
        try (JsonReader reader = new JsonReader(new StringReader(text)))
        {
            reader.setLenient(false);
            assertEquals(JsonToken.BEGIN_OBJECT, reader.peek(), fileName + " must be a JSON object");
            reader.beginObject();
            while (reader.hasNext())
            {
                String key = reader.nextName();
                assertEquals(JsonToken.STRING, reader.peek(),
                        fileName + " key '" + key + "' must map to a JSON string");
                String value = reader.nextString();
                if (entries.put(key, value) != null)
                {
                    fail(fileName + " contains duplicate JSON key: '" + key + "'");
                }
            }
            reader.endObject();
            assertEquals(JsonToken.END_DOCUMENT, reader.peek(),
                    fileName + " must not contain trailing tokens after root JSON object");
        }

        return entries;
    }

    private static List<String> extractFormatSpecifiers(String value)
    {
        List<String> specs = new ArrayList<>();
        Matcher matcher = FORMAT_SPEC_PATTERN.matcher(value);
        while (matcher.find())
        {
            String token = matcher.group(0);
            if (!"%%".equals(token))
            {
                specs.add(token);
            }
        }
        return specs;
    }

    private static void assertNoStrayPercent(String fileName, String key, String value)
    {
        String stripped = FORMAT_SPEC_PATTERN.matcher(value).replaceAll("");
        assertFalse(stripped.contains("%"),
                fileName + " contains malformed '%' sequence in key '" + key + "': " + value);
    }

    private static List<String> extractStaticKeyLiterals(String source)
    {
        List<String> keys = new ArrayList<>();
        int len = source.length();
        int i = 0;

        while (i < len)
        {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < len)
            {
                char next = source.charAt(i + 1);
                if (next == '/')
                {
                    i += 2;
                    while (i < len && source.charAt(i) != '\n')
                    {
                        i++;
                    }
                    continue;
                }
                if (next == '*')
                {
                    i += 2;
                    while (i + 1 < len && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/'))
                    {
                        i++;
                    }
                    i = Math.min(i + 2, len);
                    continue;
                }
            }
            if (c == '\'')
            {
                i++;
                while (i < len)
                {
                    char ch = source.charAt(i++);
                    if (ch == '\\' && i < len)
                    {
                        i++;
                    }
                    else if (ch == '\'')
                    {
                        break;
                    }
                }
                continue;
            }
            if (c == '"')
            {
                StringBuilder lit = new StringBuilder();
                i++;
                while (i < len)
                {
                    char ch = source.charAt(i++);
                    if (ch == '\\' && i < len)
                    {
                        lit.append(ch).append(source.charAt(i++));
                    }
                    else if (ch == '"')
                    {
                        break;
                    }
                    else
                    {
                        lit.append(ch);
                    }
                }

                String candidate = lit.toString();
                if (matchesTranslationPrefix(candidate)
                        && !candidate.endsWith(".")
                        && !candidate.endsWith("_")
                        && !isFollowedByPlus(source, i))
                {
                    keys.add(candidate);
                }
                continue;
            }
            i++;
        }

        return keys;
    }

    private static boolean matchesTranslationPrefix(String literal)
    {
        for (String prefix : TRANSLATION_KEY_PREFIXES)
        {
            if (literal.startsWith(prefix))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean isFollowedByPlus(String source, int index)
    {
        int i = index;
        while (i < source.length() && Character.isWhitespace(source.charAt(i)))
        {
            i++;
        }
        return i < source.length() && source.charAt(i) == '+';
    }

    private static String formatMissing(Map<String, List<String>> missing)
    {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : missing.entrySet())
        {
            sb.append("  ").append(entry.getKey()).append(" -> ").append(entry.getValue()).append('\n');
        }
        return sb.toString();
    }

    private static Path resolveRepoPath(String relativePath)
    {
        for (Path dir = Paths.get("").toAbsolutePath().normalize(); dir != null; dir = dir.getParent())
        {
            Path candidate = dir.resolve(relativePath);
            if (Files.exists(candidate))
            {
                return candidate;
            }
        }
        throw new AssertionError("Unable to locate repository path: " + relativePath);
    }
}
