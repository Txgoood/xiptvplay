package com.xiptvplay.app;

import java.util.Locale;
import java.util.HashMap;
import java.util.Map;

final class TrackPolicy {
    private static final Locale TR = new Locale("tr");
    private static final Map<String,String> languages = new HashMap<>();
    static {
        for (String code : Locale.getISOLanguages()) {
            try { languages.put(new Locale(code).getISO3Language(), code); }
            catch (java.util.MissingResourceException ignored) {}
        }
        languages.put("ger","de");
        languages.put("fre","fr");
        languages.put("dut","nl");
        languages.put("chi","zh");
    }

    static String language(String raw) {
        if (raw == null) return null;
        String tag = raw.trim().replace('_','-').toLowerCase(Locale.ROOT);
        String code = tag.split("-",2)[0];
        if (code.isEmpty() || code.equals("und") || code.equals("zxx") || code.equals("mul")) return null;
        Locale locale = Locale.forLanguageTag(languages.getOrDefault(code,code) + tag.substring(code.length()));
        return locale.getLanguage().isEmpty() ? null : locale.toLanguageTag();
    }

    static String label(String raw, String title, boolean text, int number) {
        String lang = language(raw);
        String name = lang == null ? "" : Locale.forLanguageTag(lang).getDisplayName(TR);
        if (name.isEmpty() || name.equalsIgnoreCase(lang)) name = (text ? "Altyazı " : "Ses ") + number;
        if (title != null && !title.trim().isEmpty() && !title.equalsIgnoreCase(name)
                && !title.equalsIgnoreCase(raw) && !title.contains("://")) name += " · " + title;
        return name;
    }

    static String progressKey(String profile, String url) {
        String identity = profile.length() + ":" + profile + url;
        return "position_v2_" + java.util.UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static boolean retry(int status, boolean network, int attempts) {
        return attempts < 2 && (status == 0 ? network : status == 408 || status >= 500 && status <= 599);
    }
}
