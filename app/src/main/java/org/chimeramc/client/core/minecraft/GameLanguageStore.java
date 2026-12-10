package org.chimeramc.client.core.minecraft;

import android.content.Context;

import org.chimeramc.client.core.versions.GameVersion;
import org.chimeramc.client.core.versions.VersionManager;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The language Minecraft runs in, stored once and applied to every installed instance.
 *
 * <p>Minecraft reads {@code game_language} from the instance's {@code options.txt}. Writing it at
 * launch, rather than only when the instance is created, is what makes a language chosen in the
 * first-run wizard reach an instance that was imported later.
 */
public final class GameLanguageStore {

    public static final String PREFS = "settings";
    public static final String KEY = "game_language";

    private static final Map<String, String> BEDROCK_LOCALES = new LinkedHashMap<>();

    static {
        BEDROCK_LOCALES.put("en", "en_US");
        BEDROCK_LOCALES.put("zh-CN", "zh_CN");
        BEDROCK_LOCALES.put("zh-TW", "zh_TW");
        BEDROCK_LOCALES.put("fr", "fr_FR");
        BEDROCK_LOCALES.put("de", "de_DE");
        BEDROCK_LOCALES.put("hi", "hi_IN");
        BEDROCK_LOCALES.put("id", "id_ID");
        BEDROCK_LOCALES.put("it", "it_IT");
        BEDROCK_LOCALES.put("ja", "ja_JP");
        BEDROCK_LOCALES.put("ko", "ko_KR");
        BEDROCK_LOCALES.put("pt", "pt_PT");
        BEDROCK_LOCALES.put("pt-BR", "pt_BR");
        BEDROCK_LOCALES.put("ru", "ru_RU");
        BEDROCK_LOCALES.put("es", "es_ES");
        BEDROCK_LOCALES.put("tr", "tr_TR");
        BEDROCK_LOCALES.put("vi", "vi_VN");
    }

    private GameLanguageStore() {
    }

    /** The stored BCP-47 tag, or the device language when the user has not chosen one. */
    public static String get(Context context) {
        if (context == null) return Locale.getDefault().toLanguageTag();
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, Locale.getDefault().toLanguageTag());
    }

    public static void save(Context context, String bcp47) {
        if (context == null || bcp47 == null || bcp47.isEmpty()) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, bcp47).apply();
    }

    /** The Bedrock {@code options.txt} value for a BCP-47 tag. */
    public static String bedrockLocale(String bcp47) {
        if (bcp47 == null || bcp47.isEmpty()) return "en_US";
        String exact = BEDROCK_LOCALES.get(bcp47);
        if (exact != null) return exact;
        String base = bcp47.split("-")[0].toLowerCase(Locale.ROOT);
        String mapped = BEDROCK_LOCALES.get(base);
        return mapped != null ? mapped : "en_US";
    }

    /**
     * Writes the stored language into one instance's options.
     *
     * @return true when the write succeeded
     */
    public static boolean apply(Context context, GameVersion version) {
        if (context == null || version == null) return false;
        Map<String, String> values = Collections.singletonMap(
                "game_language", bedrockLocale(get(context)));
        return InstanceOptionsStore.write(context, version, values);
    }

    /** Writes the stored language into every installed and custom instance. */
    public static void applyToAll(Context context) {
        VersionManager manager = VersionManager.getIfInitialized();
        if (manager == null) return;
        List<GameVersion> versions = manager.getInstalledVersions();
        for (GameVersion version : versions) {
            apply(context, version);
        }
        for (GameVersion version : manager.getCustomVersions()) {
            apply(context, version);
        }
    }
}
