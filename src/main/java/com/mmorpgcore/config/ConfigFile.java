package com.mmorpgcore.config;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;

/**
 * 極簡 TOML 子集讀取器：支援 [區段]、key = value、"引號 key"、# 註解、多行陣列。
 * 數值保留原始字串，由各 getter 依型別解析；格式錯誤一律退回預設值，不會讓遊戲崩潰。
 */
public final class ConfigFile {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");
    private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_\\-]+");

    private final LinkedHashMap<String, LinkedHashMap<String, String>> data = new LinkedHashMap<>();

    // ------------------------------------------------------------------ 讀檔
    public static ConfigFile readFile(Path path) {
        if (!Files.exists(path)) return new ConfigFile();
        try {
            return parse(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOGGER.error("[MMORPG Core] 無法讀取設定檔 {}", path, e);
            return new ConfigFile();
        }
    }

    public static ConfigFile parse(String text) {
        ConfigFile file = new ConfigFile();
        if (text.startsWith("\uFEFF")) text = text.substring(1); // 去掉記事本的 BOM
        String[] lines = text.split("\\r?\\n", -1);
        String section = "";

        for (int i = 0; i < lines.length; i++) {
            String line = stripComment(lines[i]).trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("[")) {
                int end = line.lastIndexOf(']');
                if (end > 0) {
                    section = line.substring(1, end).trim();
                    file.data.computeIfAbsent(section, k -> new LinkedHashMap<>());
                }
                continue;
            }

            int eq = findEquals(line);
            if (eq <= 0) continue;
            String key = unquote(line.substring(0, eq).trim());
            String value = line.substring(eq + 1).trim();

            // 多行陣列：持續讀到括號配對完成
            if (value.startsWith("[") && depth(value) > 0) {
                StringBuilder sb = new StringBuilder(value);
                while (depth(sb.toString()) > 0 && i + 1 < lines.length) {
                    i++;
                    String cont = stripComment(lines[i]).trim();
                    if (!cont.isEmpty()) sb.append("\n  ").append(cont);
                }
                value = sb.toString();
            }
            file.data.computeIfAbsent(section, k -> new LinkedHashMap<>()).put(key, value);
        }
        return file;
    }

    private static int findEquals(String line) {
        if (line.startsWith("\"")) {
            int close = line.indexOf('"', 1);
            if (close < 0) return -1;
            return line.indexOf('=', close + 1);
        }
        return line.indexOf('=');
    }

    private static String stripComment(String line) {
        boolean inQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (c == '#' && !inQuote) return line.substring(0, i);
        }
        return line;
    }

    private static int depth(String s) {
        int d = 0;
        boolean inQuote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (!inQuote) {
                if (c == '[') d++;
                else if (c == ']') d--;
            }
        }
        return d;
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        return s;
    }

    static String formatKey(String key) {
        return BARE_KEY.matcher(key).matches() ? key : "\"" + key + "\"";
    }

    // ------------------------------------------------------------------ 存取
    public boolean has(String section, String key) {
        Map<String, String> m = data.get(section);
        return m != null && m.containsKey(key);
    }

    public String getRaw(String section, String key) {
        Map<String, String> m = data.get(section);
        return m == null ? null : m.get(key);
    }

    public void put(String section, String key, String raw) {
        data.computeIfAbsent(section, k -> new LinkedHashMap<>()).put(key, raw);
    }

    public void remove(String section) {
        data.remove(section);
    }

    public void remove(String section, String key) {
        Map<String, String> m = data.get(section);
        if (m != null) m.remove(key);
    }

    public Set<String> sections() {
        return Collections.unmodifiableSet(data.keySet());
    }

    public Map<String, String> section(String name) {
        Map<String, String> m = data.get(name);
        return m == null ? Map.of() : Collections.unmodifiableMap(m);
    }

    /** 以 other 的值覆蓋本檔 (用來把使用者的設定疊在預設值上)。 */
    public void overlay(ConfigFile other) {
        for (Map.Entry<String, LinkedHashMap<String, String>> sec : other.data.entrySet()) {
            for (Map.Entry<String, String> kv : sec.getValue().entrySet()) {
                put(sec.getKey(), kv.getKey(), kv.getValue());
            }
        }
    }

    // ------------------------------------------------------------------ 型別 getter
    public String getString(String section, String key, String def) {
        String r = getRaw(section, key);
        if (r == null) return def;
        return unquote(r.trim());
    }

    public int getInt(String section, String key, int def) {
        String r = getRaw(section, key);
        if (r == null) return def;
        try {
            return (int) Math.round(Double.parseDouble(unquote(r.trim())));
        } catch (NumberFormatException e) {
            LOGGER.warn("[MMORPG Core] 設定 [{}] {} 的值 \"{}\" 不是數字，已使用預設值 {}", section, key, r, def);
            return def;
        }
    }

    public double getDouble(String section, String key, double def) {
        String r = getRaw(section, key);
        if (r == null) return def;
        try {
            return Double.parseDouble(unquote(r.trim()));
        } catch (NumberFormatException e) {
            LOGGER.warn("[MMORPG Core] 設定 [{}] {} 的值 \"{}\" 不是數字，已使用預設值 {}", section, key, r, def);
            return def;
        }
    }

    public boolean getBool(String section, String key, boolean def) {
        String r = getRaw(section, key);
        if (r == null) return def;
        String v = unquote(r.trim()).toLowerCase(Locale.ROOT);
        return switch (v) {
            case "true", "t", "yes", "y", "1" -> true;
            case "false", "f", "no", "n", "0" -> false;
            default -> {
                LOGGER.warn("[MMORPG Core] 設定 [{}] {} 的值 \"{}\" 不是 true/false，已使用預設值 {}", section, key, r, def);
                yield def;
            }
        };
    }

    public List<String> getStringList(String section, String key, List<String> def) {
        String r = getRaw(section, key);
        if (r == null) return def;
        List<String> out = new ArrayList<>();
        Matcher m = QUOTED.matcher(r);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** 不含註解的精簡文字 (用於同步給客戶端)。 */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, LinkedHashMap<String, String>> sec : data.entrySet()) {
            sb.append('[').append(sec.getKey()).append("]\n");
            for (Map.Entry<String, String> kv : sec.getValue().entrySet()) {
                sb.append(formatKey(kv.getKey())).append(" = ").append(kv.getValue()).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
