package com.poc.gctune;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import java.util.Locale;

/** Persists and applies user-chosen app locale (ru / en / zh / vi) with system region detection. */
public final class LocaleHelper {
    private static final String PREFS = "gctune_m3";
    private static final String KEY_LANG = "app_lang";

    private LocaleHelper() {}

    public static String getLang(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String code = sp.getString(KEY_LANG, "");
        return code != null ? code : "";
    }

    public static boolean isChosen(Context ctx) {
        return !getLang(ctx).isEmpty();
    }

    public static void setLang(Context ctx, String code) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LANG, code)
                .apply();
    }

    /** Detects best matching app language from system locale/region (fallback: "en"). */
    public static String detectRegionLang() {
        Locale sys;
        try {
            Configuration sc = Resources.getSystem().getConfiguration();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !sc.getLocales().isEmpty()) {
                sys = sc.getLocales().get(0);
            } else {
                @SuppressWarnings("deprecation")
                Locale l = sc.locale;
                sys = l != null ? l : Locale.getDefault();
            }
        } catch (Throwable ignored) {
            sys = Locale.getDefault();
        }
        String lang = sys.getLanguage() != null ? sys.getLanguage().toLowerCase(Locale.ROOT) : "";
        String country = sys.getCountry() != null ? sys.getCountry().toUpperCase(Locale.ROOT) : "";
        if ("ru".equals(lang) || "uk".equals(lang) || "be".equals(lang)
                || "kk".equals(lang) || "ky".equals(lang) || "uz".equals(lang)
                || "tg".equals(lang) || "az".equals(lang) || "hy".equals(lang) || "ka".equals(lang)) {
            return "ru";
        }
        if ("zh".equals(lang)) return "zh";
        if ("vi".equals(lang)) return "vi";
        if ("en".equals(lang)) return "en";

        if ("RU".equals(country) || "BY".equals(country) || "KZ".equals(country)
                || "UA".equals(country) || "KG".equals(country) || "UZ".equals(country)
                || "TJ".equals(country) || "AM".equals(country) || "AZ".equals(country)
                || "GE".equals(country) || "MD".equals(country)) {
            return "ru";
        }
        if ("CN".equals(country) || "TW".equals(country) || "HK".equals(country)
                || "SG".equals(country) || "MO".equals(country)) {
            return "zh";
        }
        if ("VN".equals(country)) return "vi";
        return "en";
    }

    public static String effectiveLang(Context ctx) {
        String code = getLang(ctx);
        return code.isEmpty() ? detectRegionLang() : code;
    }

    public static Context attach(Context base) {
        String code = effectiveLang(base);
        Locale locale = localeFor(code);
        Locale.setDefault(locale);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(locale);
        return base.createConfigurationContext(cfg);
    }

    private static Locale localeFor(String code) {
        if ("zh".equals(code)) return Locale.SIMPLIFIED_CHINESE;
        return new Locale(code);
    }
}
