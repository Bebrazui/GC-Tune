package com.poc.gctune;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/** Persists and applies user-chosen app locale (ru / en / zh / vi). */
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

    public static Context attach(Context base) {
        String code = getLang(base);
        if (code.isEmpty()) return base;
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
