package com.mmorpgcore.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 小型數學公式解析器。
 * 運算：+ - * / % ^ 與括號；函式：min max sqrt pow floor ceil round abs log log10 exp clamp。
 * 變數只允許呼叫端指定的名稱 (名稱不分大小寫)，寫錯會在載入時就報錯並退回預設公式。
 */
public final class Expr {
    private interface Node {
        double eval(Map<String, Double> vars);
    }

    private final Node root;
    private final String source;

    private Expr(Node root, String source) {
        this.root = root;
        this.source = source;
    }

    public static Expr parse(String text, Set<String> allowedVars) {
        Parser p = new Parser(text, allowedVars);
        Node n = p.parseExpression();
        p.skipWs();
        if (p.pos < text.length()) {
            throw new IllegalArgumentException("無法解析的字元 '" + text.charAt(p.pos) + "' (第 " + (p.pos + 1) + " 個字)");
        }
        return new Expr(n, text);
    }

    public double eval(Map<String, Double> vars) {
        double v = root.eval(vars);
        return (Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : v;
    }

    public String source() {
        return source;
    }

    private static final class Parser {
        private final String s;
        private final Set<String> vars;
        private int pos;

        Parser(String s, Set<String> vars) {
            this.s = s;
            this.vars = vars;
        }

        void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }

        boolean match(char c) {
            skipWs();
            if (pos < s.length() && s.charAt(pos) == c) {
                pos++;
                return true;
            }
            return false;
        }

        Node parseExpression() {
            Node left = parseTerm();
            while (true) {
                if (match('+')) {
                    Node l = left, r = parseTerm();
                    left = v -> l.eval(v) + r.eval(v);
                } else if (match('-')) {
                    Node l = left, r = parseTerm();
                    left = v -> l.eval(v) - r.eval(v);
                } else {
                    return left;
                }
            }
        }

        Node parseTerm() {
            Node left = parseUnary();
            while (true) {
                if (match('*')) {
                    Node l = left, r = parseUnary();
                    left = v -> l.eval(v) * r.eval(v);
                } else if (match('/')) {
                    Node l = left, r = parseUnary();
                    left = v -> {
                        double d = r.eval(v);
                        return d == 0.0 ? 0.0 : l.eval(v) / d;
                    };
                } else if (match('%')) {
                    Node l = left, r = parseUnary();
                    left = v -> {
                        double d = r.eval(v);
                        return d == 0.0 ? 0.0 : l.eval(v) % d;
                    };
                } else {
                    return left;
                }
            }
        }

        Node parseUnary() {
            if (match('-')) {
                Node n = parseUnary();
                return v -> -n.eval(v);
            }
            if (match('+')) return parseUnary();
            return parsePower();
        }

        Node parsePower() {
            Node base = parsePrimary();
            if (match('^')) {
                Node exp = parseUnary();
                return v -> Math.pow(base.eval(v), exp.eval(v));
            }
            return base;
        }

        Node parsePrimary() {
            skipWs();
            if (pos >= s.length()) throw new IllegalArgumentException("公式結尾不完整");
            char c = s.charAt(pos);

            if (c == '(') {
                pos++;
                Node n = parseExpression();
                if (!match(')')) throw new IllegalArgumentException("缺少右括號 ')'");
                return n;
            }

            if (Character.isDigit(c) || c == '.') {
                int start = pos;
                while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
                final double val;
                try {
                    val = Double.parseDouble(s.substring(start, pos));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("數字格式錯誤: " + s.substring(start, pos));
                }
                return v -> val;
            }

            if (Character.isLetter(c) || c == '_') {
                int start = pos;
                while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) pos++;
                String name = s.substring(start, pos).toLowerCase(Locale.ROOT);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == '(') {
                    pos++;
                    return parseFunction(name);
                }
                if (!vars.contains(name)) {
                    throw new IllegalArgumentException("未知的變數 '" + name + "' (可用變數: " + vars + ")");
                }
                return v -> {
                    Double d = v.get(name);
                    return d == null ? 0.0 : d;
                };
            }
            throw new IllegalArgumentException("無法解析的字元 '" + c + "' (第 " + (pos + 1) + " 個字)");
        }

        Node parseFunction(String name) {
            List<Node> list = new ArrayList<>();
            if (!match(')')) {
                do {
                    list.add(parseExpression());
                } while (match(','));
                if (!match(')')) throw new IllegalArgumentException("函式 " + name + " 缺少右括號 ')'");
            }
            Node[] a = list.toArray(new Node[0]);
            switch (name) {
                case "min": need(a, 2, name); return v -> Math.min(a[0].eval(v), a[1].eval(v));
                case "max": need(a, 2, name); return v -> Math.max(a[0].eval(v), a[1].eval(v));
                case "pow": need(a, 2, name); return v -> Math.pow(a[0].eval(v), a[1].eval(v));
                case "sqrt": need(a, 1, name); return v -> Math.sqrt(Math.max(0.0, a[0].eval(v)));
                case "floor": need(a, 1, name); return v -> Math.floor(a[0].eval(v));
                case "ceil": need(a, 1, name); return v -> Math.ceil(a[0].eval(v));
                case "round": need(a, 1, name); return v -> (double) Math.round(a[0].eval(v));
                case "abs": need(a, 1, name); return v -> Math.abs(a[0].eval(v));
                case "log": need(a, 1, name); return v -> Math.log(Math.max(1e-9, a[0].eval(v)));
                case "log10": need(a, 1, name); return v -> Math.log10(Math.max(1e-9, a[0].eval(v)));
                case "exp": need(a, 1, name); return v -> Math.exp(a[0].eval(v));
                case "clamp":
                    need(a, 3, name);
                    return v -> Math.max(a[1].eval(v), Math.min(a[2].eval(v), a[0].eval(v)));
                default:
                    throw new IllegalArgumentException("未知的函式 '" + name + "'");
            }
        }

        private static void need(Node[] a, int n, String name) {
            if (a.length != n) throw new IllegalArgumentException("函式 " + name + " 需要 " + n + " 個參數");
        }
    }
}
