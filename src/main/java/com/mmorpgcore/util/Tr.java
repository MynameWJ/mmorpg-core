package com.mmorpgcore.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.server.level.ServerPlayer;

/**
 * 顯示前才翻譯：程式裡一律寫繁體中文，繁中玩家原樣顯示；簡中轉成簡體，其他語言查 tr/en.txt 換成英文。
 * 一句話是好幾段拼起來的，所以從左到右找最長的符合項目；數字、玩家名字、顏色代碼原樣保留。
 */
public final class Tr {
    private Tr() {}

    /** 一種語言的對照表。 */
    private static final class Book {
        final Map<Character, List<String>> keys = new HashMap<>();
        final Map<String, String> words = new HashMap<>();
        final Map<String, String> done = new ConcurrentHashMap<>();
        final boolean spaces; // 英文：拼接處要補空白

        Book(String file, boolean spaces) {
            this.spaces = spaces;
            try (InputStream in = Tr.class.getResourceAsStream("/assets/mmorpgcore/tr/" + file); BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) {
                    int i = l.indexOf('|');
                    if (i > 0 && words.put(l.substring(0, i), l.substring(i + 1)) == null) keys.computeIfAbsent(l.charAt(0), k -> new ArrayList<>()).add(l.substring(0, i));
                }
            } catch (IOException | NullPointerException e) {
                words.clear();
                keys.clear();
            }
            keys.values().forEach(k -> k.sort(Comparator.comparingInt(String::length).reversed()));
        }

        String translate(String s) {
            if (s == null || !foreign(s)) return s;
            String got = done.get(s);
            if (got != null) return got;
            if (done.size() > 4096) done.clear(); // 帶數字的字串會一直變
            done.put(s, got = build(s));
            return got;
        }

        private String build(String s) {
            StringBuilder out = new StringBuilder();
            boolean piece = false; // 前一段是翻譯出來的
            for (int i = 0; i < s.length(); ) {
                String hit = null;
                for (String k : keys.getOrDefault(s.charAt(i), List.of())) if (s.startsWith(k, i)) { hit = k; break; }
                String word = hit != null ? words.get(hit) : s.substring(i, i + 1);
                if (hit == null && s.charAt(i) == '§' && i + 1 < s.length()) word = s.substring(i, i + 2);
                boolean code = word.length() == 2 && word.charAt(0) == '§';
                if (spaces && !code && i > 0 && (wide(s.charAt(i - 1)) || wide(s.charAt(i))) && (hit != null || piece) && joins(last(out)) && joins(first(word))) out.append(' ');
                if (spaces && word.startsWith(" ") && last(out) == ' ') word = word.substring(1);
                if (spaces && hit != null && last(out) == ' ' && ",.;:!?".indexOf(word.charAt(0)) >= 0) out.setLength(out.length() - 1);
                out.append(word);
                if (!code) piece = hit != null;
                i += hit != null ? hit.length() : code ? 2 : 1;
            }
            return out.toString();
        }

        private static boolean joins(char c) { return Character.isLetterOrDigit(c) && c < 0x2E80 || c == '%' || c == ')'; }
        private static char first(String s) { int i = 0; while (i + 1 < s.length() && s.charAt(i) == '§') i += 2; return i < s.length() && s.charAt(i) != ')' && s.charAt(i) != '%' ? s.charAt(i) : ' '; }
        private static char last(StringBuilder s) { int i = s.length() - 1; while (i > 0 && s.charAt(i - 1) == '§') i -= 2; return i < 0 ? '(' : s.charAt(i); }
    }

    private static final class English { static final Book BOOK = new Book("en.txt", true); }
    private static final class Simplified { static final Book BOOK = new Book("zh_cn.txt", false); }

    /** 有沒有中文字或全形標點。 */
    private static boolean foreign(String s) {
        for (int i = 0; i < s.length(); i++) if (wide(s.charAt(i))) return true;
        return false;
    }
    private static boolean wide(char c) { return c >= 0x2E80 && c <= 0x9FFF || c >= 0xFF00 && c <= 0xFFEF; }

    /** 換成這種語言 (zh_tw、en_us…)。不認得的語言用英文。 */
    public static String to(String language, String text) {
        String l = language == null ? "zh_tw" : language.toLowerCase(Locale.ROOT);
        if (l.equals("zh_tw") || l.equals("zh_hk") || l.equals("lzh")) return text;
        return (l.equals("zh_cn") ? Simplified.BOOK : English.BOOK).translate(text);
    }

    public static MutableComponent to(ServerPlayer player, String text) { return Component.literal(to(player.clientInformation().language(), text)); }

    public static MutableComponent to(CommandSourceStack source, String text) { return source.getEntity() instanceof ServerPlayer p ? to(p, text) : Component.literal(text); }

    /** 整個元件 (含接在後面的) 裡寫死的文字都換掉，樣式不變。 */
    public static MutableComponent to(String language, Component c) {
        MutableComponent out = c.getContents() instanceof PlainTextContents t ? Component.literal(to(language, t.text())) : MutableComponent.create(c.getContents());
        out.setStyle(c.getStyle());
        for (Component s : c.getSiblings()) out.append(to(language, s));
        return out;
    }
}
