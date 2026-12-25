package org.haruyq.mediasystems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Validates every shipped language file under {@code assets/media_systems/lang/}: exact key parity with
 * {@code en_us.json}, non-blank string values, valid format specifiers with matching argument counts, Ponder
 * {@link String#format} safety, technical token preservation, and fictional parody brand integrity.
 */
class LanguageFilesTest {
    private static final String NS = MediaSystems.MOD_ID;
    private static final Path LANG_DIR = langDir();
    private static final Pattern FORMAT_TOKEN = Pattern.compile("%%|%s|%([1-9]\\d*)\\$s");

    private static final List<String> EXPECTED_LANGUAGES = List.of(
            "de_de", "en_us", "es_es", "fr_fr", "it_it", "ja_jp",
            "ko_kr", "pl_pl", "pt_br", "ru_ru", "zh_cn", "zh_tw");

    private record BrandRule(String parody, Pattern parodyPattern, List<Pattern> forbiddenPatterns) {
        BrandRule(String parody, String... forbidden) {
            this(parody,
                    Pattern.compile("\\b" + Pattern.quote(parody) + "\\b"),
                    Stream.of(forbidden).map(p -> Pattern.compile(p, Pattern.CASE_INSENSITIVE)).toList());
        }
    }

    private static final List<BrandRule> BRAND_RULES = List.of(
            new BrandRule("Bender", "\\bFender\\b"),
            new BrandRule("YAHAMA", "\\bYamaha\\b"),
            new BrandRule("CASINO", "\\bCasio\\b"),
            new BrandRule("PIONEAR", "\\bPioneer\\b"),
            new BrandRule("BOZE", "\\bBose\\b"),
            new BrandRule("Sunny", "\\bSony\\b"),
            new BrandRule("BOZZ", "\\bBoss\\b"),
            new BrandRule("Ibanyz", "\\bIbanez\\b"),
            new BrandRule("ProGo", "\\bProCo\\b"),
            new BrandRule("EFX", "\\bEHX\\b", "\\bElectro-Harmonix\\b"),
            new BrandRule("MKR", "\\bMXR\\b"),
            new BrandRule("audio-techtech", "\\bAudio-Technica\\b"),
            new BrandRule("Stryvolt", "\\bStrymon\\b"),
            new BrandRule("Vitalsound", "\\bVital Audio\\b"),
            new BrandRule("Voodoobox", "\\bVoodoo Lab\\b"),
            new BrandRule("Koland", "\\bRoland\\b"),
            new BrandRule("Marshmall", "\\bMarshall\\b"),
            new BrandRule("Miso", "\\bMesa/Boogie\\b", "\\bMesa\\s+Boogie\\b", "\\bMesa\\s+Dual\\b", "\\bMesa\\s+Rectifier\\b"),
            new BrandRule("EHV", "\\bEVH\\b"),
            new BrandRule("SBL", "\\bJBL\\b"));

    private static final List<String> PRESERVED_TOKENS = List.of(
            "/cms ", "p2pStunUrls", "cms-client.toml", "discDrive", "rekordbox");

    private static Path langDir() {
        try {
            return Path.of(LanguageFilesTest.class.getResource("/assets/" + NS + "/lang/en_us.json").toURI())
                    .getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> discoveredLanguages() throws IOException {
        try (Stream<Path> files = Files.list(LANG_DIR)) {
            return files
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replaceFirst("\\.json$", ""))
                    .sorted()
                    .toList();
        }
    }

    private static JsonObject readLang(String lang) throws IOException {
        try (Reader reader = Files.newBufferedReader(LANG_DIR.resolve(lang + ".json"), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test
    void expectedLanguagesAreShipped() throws IOException {
        List<String> discovered = discoveredLanguages();
        assertTrue(discovered.containsAll(EXPECTED_LANGUAGES),
                "Missing expected language files: expected " + EXPECTED_LANGUAGES + ", found " + discovered);
    }

    @Test
    void allLanguagesMatchEnUsKeysAndValuesAreValid() throws IOException {
        JsonObject en = readLang("en_us");
        Set<String> expectedKeys = new TreeSet<>(en.keySet());
        assertFalse(expectedKeys.isEmpty(), "en_us.json must not be empty");

        for (String lang : discoveredLanguages()) {
            JsonObject obj = readLang(lang);
            Set<String> actualKeys = new TreeSet<>(obj.keySet());
            assertEquals(expectedKeys, actualKeys, lang + ".json key set does not match en_us.json");

            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String key = entry.getKey();
                assertTrue(entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString(),
                        lang + " " + key + " must be a JSON string");
                String value = entry.getValue().getAsString();
                assertFalse(value.isBlank(), lang + " " + key + " must not be blank");
            }
        }
    }

    @Test
    void allLanguagesHaveMatchingFormatSpecifiersAndValidPonderFormatting() throws IOException {
        JsonObject en = readLang("en_us");
        for (String lang : discoveredLanguages()) {
            JsonObject obj = readLang(lang);
            for (String key : en.keySet()) {
                String enVal = en.get(key).getAsString();
                String trVal = obj.get(key).getAsString();
                int expectedArgs = parseAndValidateFormatArgs("en_us", key, enVal);
                int actualArgs = parseAndValidateFormatArgs(lang, key, trVal);
                assertEquals(expectedArgs, actualArgs,
                        lang + " " + key + " format arg count mismatch (en=" + expectedArgs + ", " + lang + "="
                                + actualArgs + "): " + trVal);
                if (key.startsWith(NS + ".ponder.")) {
                    assertEquals(0, actualArgs, lang + " ponder key " + key + " must take 0 args: " + trVal);
                    String.format(trVal);
                }
            }
        }
    }

    @Test
    void allLanguagesPreserveParodyBrandsAndTechnicalTokens() throws IOException {
        JsonObject en = readLang("en_us");
        for (String lang : discoveredLanguages()) {
            JsonObject obj = readLang(lang);
            for (String key : en.keySet()) {
                String enVal = en.get(key).getAsString();
                String trVal = obj.get(key).getAsString();

                for (BrandRule rule : BRAND_RULES) {
                    if (rule.parodyPattern.matcher(enVal).find()) {
                        assertTrue(trVal.contains(rule.parody),
                                lang + " " + key + " must preserve parody brand '" + rule.parody + "': " + trVal);
                    }
                    for (Pattern forbidden : rule.forbiddenPatterns) {
                        assertFalse(forbidden.matcher(trVal).find(),
                                lang + " " + key + " contains real brand matching " + forbidden + ": " + trVal);
                    }
                }

                for (String token : PRESERVED_TOKENS) {
                    if (enVal.contains(token)) {
                        assertTrue(trVal.contains(token),
                                lang + " " + key + " must preserve technical token '" + token + "': " + trVal);
                    }
                }
            }
        }
    }

    private static int parseAndValidateFormatArgs(String lang, String key, String text) {
        int pos = 0;
        int sequential = 0;
        Set<Integer> explicit = new HashSet<>();
        while (true) {
            int idx = text.indexOf('%', pos);
            if (idx < 0) {
                break;
            }
            Matcher matcher = FORMAT_TOKEN.matcher(text);
            matcher.region(idx, text.length());
            assertTrue(matcher.lookingAt(),
                    lang + " " + key + " has invalid/unescaped '%' near index " + idx + ": " + text);
            String token = matcher.group(0);
            if ("%s".equals(token)) {
                sequential++;
            } else if (!"%%".equals(token)) {
                explicit.add(Integer.parseInt(matcher.group(1)));
            }
            pos = matcher.end();
        }
        assertFalse(sequential > 0 && !explicit.isEmpty(),
                lang + " " + key + " mixes %s and positional %n$s: " + text);
        if (!explicit.isEmpty()) {
            int max = explicit.stream().mapToInt(Integer::intValue).max().orElse(0);
            for (int i = 1; i <= max; i++) {
                assertTrue(explicit.contains(i),
                        lang + " " + key + " has non-contiguous positional placeholders " + explicit + ": " + text);
            }
            return max;
        }
        return sequential;
    }
}
