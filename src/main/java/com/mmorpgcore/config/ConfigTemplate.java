package com.mmorpgcore.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 設定檔範本：同時負責「產生含中文註解的預設檔」與「補齊缺少的項目 (保留使用者已改的值)」。 */
public final class ConfigTemplate {
    private enum Kind { COMMENT, BLANK, SECTION, KEY }

    private record Line(Kind kind, String a, String b) {}

    private final List<Line> lines = new ArrayList<>();

    public ConfigTemplate comment(String... texts) {
        for (String t : texts) lines.add(new Line(Kind.COMMENT, t, null));
        return this;
    }

    public ConfigTemplate blank() {
        lines.add(new Line(Kind.BLANK, "", null));
        return this;
    }

    public ConfigTemplate section(String name) {
        lines.add(new Line(Kind.SECTION, name, null));
        return this;
    }

    /** raw = 已經是 TOML 寫法的值 (數字、true/false、"文字"、[ ... ])。 */
    public ConfigTemplate entry(String key, String raw) {
        lines.add(new Line(Kind.KEY, key, raw));
        return this;
    }

    public ConfigTemplate str(String key, String value) {
        return entry(key, "\"" + value + "\"");
    }

    /** 單行字串陣列：[ "A", "B" ] */
    public ConfigTemplate inlineList(String key, String... items) {
        List<String> q = new ArrayList<>();
        for (String i : items) q.add("\"" + i + "\"");
        return entry(key, "[ " + String.join(", ", q) + " ]");
    }

    /** 多行字串陣列。 */
    public ConfigTemplate list(String key, String... items) {
        List<String> q = new ArrayList<>();
        for (String i : items) q.add("\"" + i + "\"");
        return entry(key, "[\n  " + String.join(",\n  ", q) + "\n]");
    }

    /** 範本內所有預設值組成的 ConfigFile。 */
    public ConfigFile defaults() {
        ConfigFile f = new ConfigFile();
        String cur = "";
        for (Line l : lines) {
            if (l.kind() == Kind.SECTION) cur = l.a();
            else if (l.kind() == Kind.KEY) f.put(cur, l.a(), l.b());
        }
        return f;
    }

    /** 每一項設定的說明 (取自上方的註解)，索引為 "區段|名稱"。管理介面的提示文字使用。 */
    public Map<String, String> docs() {
        Map<String, String> out = new HashMap<>();
        List<String> doc = new ArrayList<>();
        String cur = "";
        Kind last = Kind.BLANK;
        for (Line l : lines) {
            switch (l.kind()) {
                case SECTION -> cur = l.a();
                case BLANK -> doc.clear();
                case COMMENT -> {
                    if (last == Kind.KEY) doc.clear();
                    if (!l.a().startsWith("===") && !l.a().startsWith("---") && !l.a().startsWith("###")) doc.add(l.a());
                }
                case KEY -> out.put(cur + "|" + l.a(), String.join("\n", doc));
            }
            last = l.kind();
        }
        return out;
    }

    /** 現有檔案是否已包含範本的所有項目。 */
    public boolean covers(ConfigFile existing) {
        String cur = "";
        for (Line l : lines) {
            if (l.kind() == Kind.SECTION) cur = l.a();
            else if (l.kind() == Kind.KEY && !existing.has(cur, l.a())) return false;
        }
        return true;
    }

    /** 產生檔案內容：範本項目優先採用 existing 的值，缺少的用預設值；existing 中的額外項目會保留在最後。 */
    public String render(ConfigFile existing) {
        StringBuilder sb = new StringBuilder();
        Map<String, Set<String>> written = new HashMap<>();
        Set<String> sections = new LinkedHashSet<>();
        String cur = "";

        for (Line l : lines) {
            switch (l.kind()) {
                case COMMENT -> sb.append(l.a().isEmpty() ? "#" : "# " + l.a()).append('\n');
                case BLANK -> sb.append('\n');
                case SECTION -> {
                    flushExtras(sb, existing, cur, written);
                    cur = l.a();
                    sections.add(cur);
                    sb.append('[').append(cur).append("]\n");
                }
                case KEY -> {
                    String raw = existing.has(cur, l.a()) ? existing.getRaw(cur, l.a()) : l.b();
                    sb.append(ConfigFile.formatKey(l.a())).append(" = ").append(raw).append('\n');
                    written.computeIfAbsent(cur, k -> new LinkedHashSet<>()).add(l.a());
                }
            }
        }
        flushExtras(sb, existing, cur, written);

        // 範本沒有、但使用者自己新增的區段 (例如自訂的 [stat.LUK])
        for (String sec : existing.sections()) {
            if (sec.isEmpty() || sections.contains(sec)) continue;
            sb.append("\n# --- 自訂區段 (已保留) ---\n[").append(sec).append("]\n");
            for (Map.Entry<String, String> kv : existing.section(sec).entrySet()) {
                sb.append(ConfigFile.formatKey(kv.getKey())).append(" = ").append(kv.getValue()).append('\n');
            }
        }
        return sb.toString();
    }

    private static void flushExtras(StringBuilder sb, ConfigFile existing, String sec,
                                    Map<String, Set<String>> written) {
        if (sec.isEmpty()) return;
        Set<String> done = written.getOrDefault(sec, Set.of());
        boolean header = false;
        for (Map.Entry<String, String> kv : existing.section(sec).entrySet()) {
            if (done.contains(kv.getKey())) continue;
            if (!header) {
                sb.append("# --- 以下為自訂 / 目前未列於預設的項目 (已保留) ---\n");
                header = true;
            }
            sb.append(ConfigFile.formatKey(kv.getKey())).append(" = ").append(kv.getValue()).append('\n');
        }
    }
}
