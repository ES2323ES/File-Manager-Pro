package com.aishhatorah.filemanagerpro;

import android.graphics.Color;
import android.text.Spannable;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * סעיפים 12, 13: מדגיש תחביר מהיר וייעודי ב-Java עבור 20 שפות תכנות וקבצי הגדרות,
 * כולל HTML משולב CSS+JS ו-Markdown Renderer מובנה.
 */
public final class CodeSyntaxHighlighter {

    public enum Language {
        PLAIN("טקסט רגיל"),
        TYPESCRIPT("TypeScript"),
        JAVASCRIPT("JavaScript"),
        PYTHON("Python"),
        SHELL("Shell / Bash"),
        JAVA("Java"),
        C_CPP("C / C++"),
        HTML("HTML / CSS / JS"),
        CSS("CSS / SCSS"),
        RUST("Rust"),
        BAT("Batch (.bat)"),
        KOTLIN("Kotlin"),
        PROPERTIES("Properties / INI"),
        SMALI("Smali"),
        PHP("PHP"),
        YAML("YAML"),
        JSON("JSON"),
        XML("XML / SVG"),
        SQL("SQL"),
        MARKDOWN("Markdown");

        public final String displayName;

        Language(String displayName) {
            this.displayName = displayName;
        }
    }

    private static final int MAX_HIGHLIGHT_CHARS = 85_000;

    private static final Pattern MD_HEADING = Pattern.compile("(?m)^#{1,6}\\s+.*$");
    private static final Pattern MD_CODE = Pattern.compile("```.*?```|`[^`]+`", Pattern.DOTALL);

    private enum TokenKind {
        KEYWORD, STRING, NUMBER, COMMENT, TAG, ATTR, ANNO
    }

    private interface TokenConsumer {
        void onToken(TokenKind kind, int start, int end);
    }

    private static final Set<String> KW_JAVA = setOf(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super",
            "switch", "synchronized", "this", "throw", "throws", "transient", "try", "var", "void",
            "volatile", "while", "true", "false", "null", "record", "sealed", "permits", "yield"
    );

    private static final Set<String> KW_KOTLIN = setOf(
            "abstract", "actual", "annotation", "as", "break", "by", "catch", "class", "companion", "const",
            "constructor", "continue", "crossinline", "data", "do", "else", "enum", "expect", "external",
            "false", "final", "finally", "for", "fun", "if", "import", "in", "infix", "init", "inline",
            "inner", "interface", "internal", "is", "lateinit", "noinline", "null", "object", "open",
            "operator", "out", "override", "package", "private", "protected", "public", "reified",
            "return", "sealed", "super", "suspend", "tailrec", "this", "throw", "true", "try",
            "typealias", "val", "var", "vararg", "when", "where", "while"
    );

    private static final Set<String> KW_JS_TS = setOf(
            "abstract", "any", "as", "async", "await", "bigint", "boolean", "break", "case", "catch",
            "class", "const", "continue", "debugger", "declare", "default", "delete", "do", "else",
            "enum", "export", "extends", "false", "finally", "for", "from", "function", "if", "implements",
            "import", "in", "infer", "instanceof", "interface", "keyof", "let", "module", "namespace",
            "never", "new", "null", "number", "object", "of", "override", "private", "protected",
            "public", "readonly", "return", "static", "string", "super", "switch", "symbol", "this",
            "throw", "true", "try", "type", "typeof", "undefined", "unknown", "var", "void", "while", "with", "yield"
    );

    private static final Set<String> KW_PYTHON = setOf(
            "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class",
            "continue", "def", "del", "elif", "else", "except", "finally", "for", "from", "global",
            "if", "import", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return",
            "self", "cls", "try", "while", "with", "yield", "match", "case"
    );

    private static final Set<String> KW_C_CPP = setOf(
            "alignas", "alignof", "auto", "bool", "break", "case", "catch", "char", "class", "const",
            "constexpr", "continue", "default", "delete", "do", "double", "else", "enum", "explicit",
            "export", "extern", "false", "float", "for", "friend", "goto", "if", "inline", "int", "long",
            "mutable", "namespace", "new", "noexcept", "nullptr", "operator", "override", "private",
            "protected", "public", "register", "return", "short", "signed", "sizeof", "static",
            "static_cast", "struct", "switch", "template", "this", "throw", "true", "try", "typedef",
            "typename", "union", "unsigned", "using", "virtual", "void", "volatile", "while", "NULL"
    );

    private static final Set<String> KW_RUST = setOf(
            "as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum",
            "extern", "false", "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod", "move",
            "mut", "pub", "ref", "return", "self", "Self", "static", "struct", "super", "trait", "true",
            "type", "unsafe", "use", "where", "while", "String", "Vec", "Option", "Result", "Some", "None", "Ok", "Err"
    );

    private static final Set<String> KW_PHP = setOf(
            "abstract", "and", "array", "as", "break", "callable", "case", "catch", "class", "clone",
            "const", "continue", "declare", "default", "do", "echo", "else", "elseif", "empty", "endfor",
            "endforeach", "endif", "endswitch", "endwhile", "enum", "extends", "false", "final", "finally",
            "fn", "for", "foreach", "function", "global", "if", "implements", "include", "include_once",
            "instanceof", "interface", "isset", "list", "match", "namespace", "new", "null", "or",
            "print", "private", "protected", "public", "readonly", "require", "require_once", "return",
            "static", "switch", "this", "throw", "trait", "true", "try", "unset", "use", "var", "while", "xor"
    );

    private static final Set<String> KW_SQL = setOf(
            "ADD", "ALL", "ALTER", "AND", "AS", "ASC", "AVG", "BETWEEN", "BY", "CASE", "CAST", "CHECK",
            "COLUMN", "CONSTRAINT", "COUNT", "CREATE", "CROSS", "DATABASE", "DEFAULT", "DELETE", "DESC",
            "DISTINCT", "DROP", "ELSE", "END", "EXISTS", "FALSE", "FOREIGN", "FROM", "FULL", "GROUP",
            "HAVING", "IF", "IN", "INDEX", "INNER", "INSERT", "INTEGER", "INTO", "IS", "JOIN", "KEY",
            "LEFT", "LIKE", "LIMIT", "MAX", "MIN", "NOT", "NULL", "OFFSET", "ON", "OR", "ORDER", "OUTER",
            "PRIMARY", "REAL", "REFERENCES", "REPLACE", "RIGHT", "SELECT", "SET", "SUM", "TABLE", "TEXT",
            "THEN", "TRUE", "UNION", "UNIQUE", "UPDATE", "VALUES", "VIEW", "WHEN", "WHERE", "PRAGMA"
    );

    private static final Set<String> KW_SHELL = setOf(
            "case", "do", "done", "elif", "else", "esac", "export", "fi", "for", "function", "if",
            "in", "local", "readonly", "return", "select", "shift", "source", "then", "until", "while",
            "echo", "exit", "true", "false", "set", "unset"
    );

    private static final Set<String> KW_BAT = setOf(
            "call", "cd", "cls", "copy", "del", "dir", "do", "echo", "else", "endlocal", "equ",
            "errorlevel", "exist", "exit", "for", "goto", "if", "in", "md", "mkdir", "move", "neq",
            "not", "off", "on", "pause", "rd", "rmdir", "set", "setlocal", "shift", "start", "title"
    );

    private static final Set<String> KW_CSS_IMPORTANT = setOf(
            "important", "inherit", "initial", "unset", "none", "auto", "flex", "grid", "block",
            "inline", "relative", "absolute", "fixed", "sticky", "solid", "dashed", "hidden", "center"
    );

    private static Set<String> setOf(String... items) {
        return new HashSet<>(Arrays.asList(items));
    }

    private CodeSyntaxHighlighter() {
    }

    public static Language detectLanguage(String fileName) {
        if (fileName == null) return Language.PLAIN;
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".ts") || lower.endsWith(".tsx")) return Language.TYPESCRIPT;
        if (lower.endsWith(".js") || lower.endsWith(".jsx") || lower.endsWith(".mjs") || lower.endsWith(".cjs")) return Language.JAVASCRIPT;
        if (lower.endsWith(".py")) return Language.PYTHON;
        if (lower.endsWith(".sh") || lower.endsWith(".bash") || lower.endsWith(".zsh")) return Language.SHELL;
        if (lower.endsWith(".java")) return Language.JAVA;
        if (lower.endsWith(".c") || lower.endsWith(".h") || lower.endsWith(".cpp") || lower.endsWith(".hpp") || lower.endsWith(".cc")) return Language.C_CPP;
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return Language.HTML;
        if (lower.endsWith(".css") || lower.endsWith(".scss")) return Language.CSS;
        if (lower.endsWith(".rs")) return Language.RUST;
        if (lower.endsWith(".bat") || lower.endsWith(".cmd")) return Language.BAT;
        if (lower.endsWith(".kt") || lower.endsWith(".kts")) return Language.KOTLIN;
        if (lower.endsWith(".properties") || lower.endsWith(".prop") || lower.endsWith(".ini") || lower.endsWith(".cfg") || lower.endsWith(".conf")) return Language.PROPERTIES;
        if (lower.endsWith(".smali")) return Language.SMALI;
        if (lower.endsWith(".php")) return Language.PHP;
        if (lower.endsWith(".yaml") || lower.endsWith(".yml")) return Language.YAML;
        if (lower.endsWith(".json")) return Language.JSON;
        if (lower.endsWith(".xml") || lower.endsWith(".svg")) return Language.XML;
        if (lower.endsWith(".sql")) return Language.SQL;
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) return Language.MARKDOWN;
        return Language.PLAIN;
    }

    private static Language languageFromHint(String hint) {
        if (hint == null) return Language.PLAIN;
        String h = hint.trim().toLowerCase(Locale.ROOT);
        if (h.equals("ts") || h.equals("tsx") || h.equals("typescript")) return Language.TYPESCRIPT;
        if (h.equals("js") || h.equals("jsx") || h.equals("javascript") || h.equals("mjs")) return Language.JAVASCRIPT;
        if (h.equals("py") || h.equals("python")) return Language.PYTHON;
        if (h.equals("sh") || h.equals("bash") || h.equals("zsh") || h.equals("shell")) return Language.SHELL;
        if (h.equals("java")) return Language.JAVA;
        if (h.equals("kt") || h.equals("kts") || h.equals("kotlin")) return Language.KOTLIN;
        if (h.equals("c") || h.equals("h") || h.equals("cpp") || h.equals("c++") || h.equals("hpp")) return Language.C_CPP;
        if (h.equals("html") || h.equals("htm")) return Language.HTML;
        if (h.equals("css") || h.equals("scss")) return Language.CSS;
        if (h.equals("rs") || h.equals("rust")) return Language.RUST;
        if (h.equals("bat") || h.equals("cmd") || h.equals("batch")) return Language.BAT;
        if (h.equals("properties") || h.equals("ini") || h.equals("toml")) return Language.PROPERTIES;
        if (h.equals("smali")) return Language.SMALI;
        if (h.equals("php")) return Language.PHP;
        if (h.equals("yaml") || h.equals("yml")) return Language.YAML;
        if (h.equals("json")) return Language.JSON;
        if (h.equals("xml") || h.equals("svg")) return Language.XML;
        if (h.equals("sql")) return Language.SQL;
        if (h.equals("md") || h.equals("markdown")) return Language.MARKDOWN;
        return Language.JAVA;
    }

    public static void highlight(Spannable editable, Language lang, boolean darkBg) {
        if (editable == null || lang == null || lang == Language.PLAIN) return;
        int len = Math.min(editable.length(), MAX_HIGHLIGHT_CHARS);
        ForegroundColorSpan[] old = editable.getSpans(0, editable.length(), ForegroundColorSpan.class);
        for (ForegroundColorSpan s : old) editable.removeSpan(s);
        if (len == 0) return;

        CharSequence text = editable.subSequence(0, len);
        final int colKeyword = darkBg ? Color.parseColor("#C084FC") : Color.parseColor("#7C3AED");
        final int colString = darkBg ? Color.parseColor("#4ADE80") : Color.parseColor("#15803D");
        final int colNumber = darkBg ? Color.parseColor("#FB923C") : Color.parseColor("#C2410C");
        final int colComment = darkBg ? Color.parseColor("#64748B") : Color.parseColor("#6B7280");
        final int colTag = darkBg ? Color.parseColor("#60A5FA") : Color.parseColor("#1D4ED8");
        final int colAttr = darkBg ? Color.parseColor("#38BDF8") : Color.parseColor("#0284C7");
        final int colAnno = darkBg ? Color.parseColor("#FBBF24") : Color.parseColor("#B45309");

        if (lang == Language.MARKDOWN) {
            applySpan(editable, MD_HEADING.matcher(text), colTag, 0);
            applySpan(editable, MD_CODE.matcher(text), colString, 0);
            return;
        }

        scanLanguageTokens(text.toString(), lang, (kind, start, end) -> {
            if (start < 0 || end <= start || end > len) return;
            int color;
            switch (kind) {
                case KEYWORD: color = colKeyword; break;
                case STRING: color = colString; break;
                case NUMBER: color = colNumber; break;
                case COMMENT: color = colComment; break;
                case TAG: color = colTag; break;
                case ATTR: color = colAttr; break;
                case ANNO: color = colAnno; break;
                default: return;
            }
            editable.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        });
    }

    private static void scanLanguageTokens(String s, Language lang, TokenConsumer consumer) {
        if (lang == Language.XML || lang == Language.HTML) {
            scanXmlOrHtml(s, lang == Language.HTML, consumer);
            return;
        }
        if (lang == Language.CSS) {
            scanCss(s, consumer);
            return;
        }
        if (lang == Language.JSON) {
            scanJson(s, consumer);
            return;
        }
        if (lang == Language.YAML || lang == Language.PROPERTIES) {
            scanYamlOrProperties(s, lang == Language.YAML, consumer);
            return;
        }
        if (lang == Language.SMALI) {
            scanSmali(s, consumer);
            return;
        }
        scanImperativeLanguage(s, lang, consumer);
    }

    private static void scanJson(String s, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"') {
                int j = scanQuotedString(s, i, '"', false);
                int k = j;
                while (k < n && (s.charAt(k) == ' ' || s.charAt(k) == '\t')) k++;
                boolean isKey = k < n && s.charAt(k) == ':';
                out.onToken(isKey ? TokenKind.TAG : TokenKind.STRING, i, j);
                i = j;
                continue;
            }
            if ((c == '-' && i + 1 < n && Character.isDigit(s.charAt(i + 1))) || Character.isDigit(c)) {
                int j = scanNumber(s, c == '-' ? i + 1 : i);
                out.onToken(TokenKind.NUMBER, i, j);
                i = j;
                continue;
            }
            if (Character.isLetter(c)) {
                int j = i + 1;
                while (j < n && Character.isLetterOrDigit(s.charAt(j))) j++;
                String w = s.substring(i, j);
                if ("true".equals(w) || "false".equals(w) || "null".equals(w)) {
                    out.onToken(TokenKind.KEYWORD, i, j);
                }
                i = j;
                continue;
            }
            i++;
        }
    }

    private static void scanCss(String s, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        int braceDepth = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (c == '"' || c == '\'') {
                int j = scanQuotedString(s, i, c, false);
                out.onToken(TokenKind.STRING, i, j);
                i = j;
                continue;
            }
            if (c == '{') { braceDepth++; i++; continue; }
            if (c == '}') { braceDepth = Math.max(0, braceDepth - 1); i++; continue; }
            if (c == '@') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                out.onToken(TokenKind.ANNO, i, j);
                i = j;
                continue;
            }
            if (c == '#') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                if (braceDepth > 0) out.onToken(TokenKind.NUMBER, i, j); // hex color
                else out.onToken(TokenKind.TAG, i, j); // id selector
                i = j;
                continue;
            }
            if (braceDepth == 0 && c == '.') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                if (j > i + 1) {
                    out.onToken(TokenKind.TAG, i, j);
                    i = j;
                    continue;
                }
            }
            if (Character.isDigit(c) || (c == '-' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                int j = scanNumber(s, c == '-' ? i + 1 : i);
                while (j < n && (Character.isLetter(s.charAt(j)) || s.charAt(j) == '%')) j++;
                out.onToken(TokenKind.NUMBER, i, j);
                i = j;
                continue;
            }
            if (Character.isLetter(c) || c == '-') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                int k = j;
                while (k < n && (s.charAt(k) == ' ' || s.charAt(k) == '\t')) k++;
                if (braceDepth > 0 && k < n && s.charAt(k) == ':') {
                    out.onToken(TokenKind.ATTR, i, j);
                } else if (braceDepth == 0) {
                    out.onToken(TokenKind.TAG, i, j);
                } else {
                    String w = s.substring(i, j).toLowerCase(Locale.ROOT);
                    if (KW_CSS_IMPORTANT.contains(w)) {
                        out.onToken(TokenKind.KEYWORD, i, j);
                    }
                }
                i = j;
                continue;
            }
            i++;
        }
    }

    private static void scanYamlOrProperties(String s, boolean isYaml, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        boolean atLineStart = true;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') {
                atLineStart = true;
                i++;
                continue;
            }
            if (c == '#' || (!isYaml && c == '!' && atLineStart)) {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (c == '"' || c == '\'') {
                int j = scanQuotedString(s, i, c, false);
                out.onToken(TokenKind.STRING, i, j);
                atLineStart = false;
                i = j;
                continue;
            }
            if (atLineStart && !Character.isWhitespace(c)) {
                if (isYaml && c == '-' && i + 1 < n && s.charAt(i + 1) == ' ') {
                    out.onToken(TokenKind.KEYWORD, i, i + 1);
                    i += 2;
                    continue;
                }
                int j = i;
                while (j < n && s.charAt(j) != '\n' && s.charAt(j) != ':' && (isYaml || s.charAt(j) != '=')) j++;
                if (j < n && (s.charAt(j) == ':' || (!isYaml && s.charAt(j) == '='))) {
                    out.onToken(TokenKind.TAG, i, j);
                    atLineStart = false;
                    i = j + 1;
                    continue;
                }
            }
            if (Character.isDigit(c)) {
                int j = scanNumber(s, i);
                out.onToken(TokenKind.NUMBER, i, j);
                atLineStart = false;
                i = j;
                continue;
            }
            if (isYaml && Character.isLetter(c)) {
                int j = i + 1;
                while (j < n && Character.isLetterOrDigit(s.charAt(j))) j++;
                String w = s.substring(i, j).toLowerCase(Locale.ROOT);
                if ("true".equals(w) || "false".equals(w) || "null".equals(w) || "yes".equals(w) || "no".equals(w)) {
                    out.onToken(TokenKind.KEYWORD, i, j);
                }
                atLineStart = false;
                i = j;
                continue;
            }
            if (!Character.isWhitespace(c)) atLineStart = false;
            i++;
        }
    }

    private static void scanSmali(String s, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '#') {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (c == '"') {
                int j = scanQuotedString(s, i, '"', false);
                out.onToken(TokenKind.STRING, i, j);
                i = j;
                continue;
            }
            if (c == '.') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-')) j++;
                if (j > i + 1) {
                    out.onToken(TokenKind.KEYWORD, i, j);
                    i = j;
                    continue;
                }
            }
            if (c == 'L' && i + 1 < n && Character.isLetter(s.charAt(i + 1))) {
                int semi = s.indexOf(';', i + 1);
                int nl = lineEnd(s, i);
                if (semi > i && semi < nl && s.substring(i, semi).contains("/")) {
                    out.onToken(TokenKind.TAG, i, semi + 1);
                    i = semi + 1;
                    continue;
                }
            }
            if ((c == 'v' || c == 'p') && i + 1 < n && Character.isDigit(s.charAt(i + 1))
                    && (i == 0 || !Character.isJavaIdentifierPart(s.charAt(i - 1)))) {
                int j = i + 1;
                while (j < n && Character.isDigit(s.charAt(j))) j++;
                if (j == n || !Character.isJavaIdentifierPart(s.charAt(j))) {
                    out.onToken(TokenKind.ATTR, i, j);
                    i = j;
                    continue;
                }
            }
            if (Character.isDigit(c) || (c == '-' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                int j = scanNumber(s, c == '-' ? i + 1 : i);
                out.onToken(TokenKind.NUMBER, i, j);
                i = j;
                continue;
            }
            i++;
        }
    }

    private static void scanXmlOrHtml(String s, boolean allowEmbeddedCssJs, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '<') {
                if (s.startsWith("<!--", i)) {
                    int end = s.indexOf("-->", i + 4);
                    end = end < 0 ? n : end + 3;
                    out.onToken(TokenKind.COMMENT, i, end);
                    i = end;
                    continue;
                }
                if (s.startsWith("<?", i) || s.startsWith("<!", i)) {
                    int end = s.indexOf('>', i + 2);
                    end = end < 0 ? n : end + 1;
                    out.onToken(TokenKind.ANNO, i, end);
                    i = end;
                    continue;
                }
                int tagStart = i + 1;
                boolean closing = tagStart < n && s.charAt(tagStart) == '/';
                if (closing) tagStart++;
                int j = tagStart;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == ':' || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                if (j > tagStart) {
                    String tagName = s.substring(tagStart, j).toLowerCase(Locale.ROOT);
                    out.onToken(TokenKind.TAG, tagStart, j);
                    int k = scanTagAttributes(s, j, out);
                    if (allowEmbeddedCssJs && !closing && ("script".equals(tagName) || "style".equals(tagName)) && k > j) {
                        String closeTag = "</" + tagName;
                        int closeIdx = s.toLowerCase(Locale.ROOT).indexOf(closeTag, k);
                        if (closeIdx > k) {
                            final int baseOff = k;
                            String inner = s.substring(k, closeIdx);
                            Language subLang = "style".equals(tagName) ? Language.CSS : Language.JAVASCRIPT;
                            scanLanguageTokens(inner, subLang, (kind, st, en) -> out.onToken(kind, baseOff + st, baseOff + en));
                            i = closeIdx;
                            continue;
                        }
                    }
                    i = k;
                    continue;
                }
            }
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    out.onToken(TokenKind.ANNO, i, semi + 1);
                    i = semi + 1;
                    continue;
                }
            }
            i++;
        }
    }

    private static int scanTagAttributes(String s, int start, TokenConsumer out) {
        int n = s.length();
        int i = start;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '>') return i + 1;
            if (c == '"' || c == '\'') {
                int j = scanQuotedString(s, i, c, true);
                out.onToken(TokenKind.STRING, i, j);
                i = j;
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == ':' || s.charAt(j) == '-' || s.charAt(j) == '_')) j++;
                int k = j;
                while (k < n && Character.isWhitespace(s.charAt(k))) k++;
                if (k < n && s.charAt(k) == '=') {
                    out.onToken(TokenKind.ATTR, i, j);
                }
                i = j;
                continue;
            }
            i++;
        }
        return n;
    }

    private static void scanImperativeLanguage(String s, Language lang, TokenConsumer out) {
        int n = s.length();
        int i = 0;
        Set<String> keywords = keywordsFor(lang);
        boolean caseInsensitiveKw = (lang == Language.SQL || lang == Language.BAT);
        boolean supportsSlashComments = (lang != Language.PYTHON && lang != Language.SHELL && lang != Language.BAT);
        boolean supportsHashComments = (lang == Language.PYTHON || lang == Language.SHELL || lang == Language.PHP);
        boolean atLineStart = true;

        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') {
                atLineStart = true;
                i++;
                continue;
            }
            if (supportsSlashComments && c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (supportsSlashComments && c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (supportsHashComments && c == '#') {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (lang == Language.SQL && c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.COMMENT, i, end);
                i = end;
                continue;
            }
            if (lang == Language.BAT && atLineStart && !Character.isWhitespace(c)) {
                String rest = s.substring(i, Math.min(n, i + 4)).toUpperCase(Locale.ROOT);
                if (rest.startsWith("::") || (rest.startsWith("REM") && (i + 3 == n || Character.isWhitespace(s.charAt(i + 3))))) {
                    int end = lineEnd(s, i);
                    out.onToken(TokenKind.COMMENT, i, end);
                    i = end;
                    continue;
                }
            }
            // C/C++ preprocessor #directive
            if (lang == Language.C_CPP && c == '#' && atLineStart) {
                int end = lineEnd(s, i);
                out.onToken(TokenKind.ANNO, i, end);
                i = end;
                continue;
            }
            // Rust #[attribute]
            if (lang == Language.RUST && c == '#' && i + 1 < n && s.charAt(i + 1) == '[') {
                int end = s.indexOf(']', i + 2);
                end = end < 0 ? lineEnd(s, i) : end + 1;
                out.onToken(TokenKind.ANNO, i, end);
                i = end;
                atLineStart = false;
                continue;
            }
            // PHP tags <?php / ?>
            if (lang == Language.PHP && ((c == '<' && s.startsWith("<?", i)) || (c == '?' && s.startsWith("?>", i)))) {
                int end = s.startsWith("<?php", i) ? i + 5 : i + 2;
                out.onToken(TokenKind.ANNO, i, end);
                i = end;
                atLineStart = false;
                continue;
            }
            // Python triple-quoted strings """ or '''
            if (lang == Language.PYTHON && (s.startsWith("\"\"\"", i) || s.startsWith("'''", i))) {
                String delim = s.substring(i, i + 3);
                int close = s.indexOf(delim, i + 3);
                int end = close < 0 ? n : close + 3;
                out.onToken(TokenKind.STRING, i, end);
                i = end;
                atLineStart = false;
                continue;
            }
            // Strings
            if (c == '"' || c == '\'' || c == '`') {
                int j = scanQuotedString(s, i, c, c == '`');
                out.onToken(TokenKind.STRING, i, j);
                i = j;
                atLineStart = false;
                continue;
            }
            // Shell/PHP $var or Bat %var%
            if ((lang == Language.SHELL || lang == Language.PHP) && c == '$' && i + 1 < n) {
                int j = i + 1;
                if (s.charAt(j) == '{') {
                    int close = s.indexOf('}', j + 1);
                    j = close < 0 ? lineEnd(s, i) : close + 1;
                } else {
                    while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
                }
                if (j > i + 1) {
                    out.onToken(TokenKind.ATTR, i, j);
                    i = j;
                    atLineStart = false;
                    continue;
                }
            }
            if (lang == Language.BAT && c == '%') {
                int close = s.indexOf('%', i + 1);
                if (close > i + 1 && close < lineEnd(s, i)) {
                    out.onToken(TokenKind.ATTR, i, close + 1);
                    i = close + 1;
                    atLineStart = false;
                    continue;
                }
            }
            // Annotations @Foo
            if (c == '@' && i + 1 < n && Character.isJavaIdentifierStart(s.charAt(i + 1))) {
                int j = i + 2;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                out.onToken(TokenKind.ANNO, i, j);
                i = j;
                atLineStart = false;
                continue;
            }
            // Numbers
            if (Character.isDigit(c) && (i == 0 || !Character.isJavaIdentifierPart(s.charAt(i - 1)))) {
                int j = scanNumber(s, i);
                out.onToken(TokenKind.NUMBER, i, j);
                i = j;
                atLineStart = false;
                continue;
            }
            // Identifiers & language-specific keywords
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                String word = s.substring(i, j);
                String lookup = caseInsensitiveKw ? word.toUpperCase(Locale.ROOT) : word;
                if (keywords.contains(lookup)) {
                    out.onToken(TokenKind.KEYWORD, i, j);
                } else if (Character.isUpperCase(word.charAt(0)) && word.length() > 1 && lang != Language.SQL && lang != Language.BAT && lang != Language.SHELL) {
                    // Type / Class names (CamelCase) subtly highlighted as TAG in strongly typed / OOP langs
                    boolean hasLower = false;
                    for (int k = 1; k < word.length(); k++) {
                        if (Character.isLowerCase(word.charAt(k))) { hasLower = true; break; }
                    }
                    if (hasLower) out.onToken(TokenKind.TAG, i, j);
                }
                i = j;
                atLineStart = false;
                continue;
            }
            if (!Character.isWhitespace(c)) atLineStart = false;
            i++;
        }
    }

    private static Set<String> keywordsFor(Language lang) {
        switch (lang) {
            case JAVA: return KW_JAVA;
            case KOTLIN: return KW_KOTLIN;
            case JAVASCRIPT:
            case TYPESCRIPT: return KW_JS_TS;
            case PYTHON: return KW_PYTHON;
            case C_CPP: return KW_C_CPP;
            case RUST: return KW_RUST;
            case PHP: return KW_PHP;
            case SQL: return KW_SQL;
            case SHELL: return KW_SHELL;
            case BAT: return KW_BAT;
            default: return KW_JAVA;
        }
    }

    private static int scanQuotedString(String s, int start, char quote, boolean multiline) {
        int n = s.length();
        int j = start + 1;
        while (j < n) {
            char qc = s.charAt(j);
            if (qc == '\\' && j + 1 < n) {
                j += 2;
                continue;
            }
            if (qc == quote || (!multiline && qc == '\n')) {
                if (qc == quote) j++;
                break;
            }
            j++;
        }
        return j;
    }

    private static int scanNumber(String s, int start) {
        int n = s.length();
        int j = start + 1;
        while (j < n) {
            char nc = s.charAt(j);
            if (Character.isLetterOrDigit(nc) || nc == '.' || nc == '_') j++;
            else break;
        }
        return j;
    }

    private static int lineEnd(String s, int from) {
        int idx = s.indexOf('\n', from);
        return idx < 0 ? s.length() : idx;
    }

    private static void applySpan(Spannable editable, Matcher m, int color, int group) {
        while (m.find()) {
            int start = m.start(group);
            int end = m.end(group);
            if (start >= 0 && end > start) {
                editable.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    public static final class MarkdownRenderResult {
        public final String html;
        public final List<String> codeBlocks;

        public MarkdownRenderResult(String html, List<String> codeBlocks) {
            this.html = html;
            this.codeBlocks = codeBlocks;
        }
    }

    private static final Pattern HR_PATTERN = Pattern.compile("^\\s*(?:[-*_]\\s*){3,}$");
    private static final Pattern ORDERED_LIST_PATTERN = Pattern.compile("^\\d+[.)]\\s+(.*)$");
    private static final Pattern TASK_LIST_PATTERN = Pattern.compile("^(?:[-*+]\\s+|\\d+[.)]\\s+)\\[([ xX])]\\s+(.*)$");
    private static final Pattern GH_ALERT_HEADER_PATTERN = Pattern.compile("^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_LINK_PATTERN = Pattern.compile("\\[([^\\]]+)]\\(([^)]+)\\)");
    private static final Pattern INLINE_IMAGE_PATTERN = Pattern.compile("!\\[([^\\]]*)]\\(([^)]+)\\)");

    public static String markdownToHtml(String md, boolean darkBg, String textHex, String accentHex) {
        return markdownToHtmlWithBlocks(md, darkBg, textHex, accentHex).html;
    }

    public static MarkdownRenderResult markdownToHtmlWithBlocks(String md, boolean darkBg, String textHex, String accentHex) {
        String bgHex = darkBg ? "#0B1220" : "#F8FAFC";
        String cardHex = darkBg ? "rgba(30,41,59,0.78)" : "rgba(255,255,255,0.88)";
        String cardBorder = darkBg ? "rgba(148,163,184,0.22)" : "rgba(15,23,42,0.10)";
        String codeBg = darkBg ? "rgba(15,23,42,0.92)" : "#F1F5F9";
        String codeHeadBg = darkBg ? "rgba(30,41,59,0.96)" : "#E2E8F0";
        String mutedHex = darkBg ? "#94A3B8" : "#64748B";
        String safeAccent = sanitizeCssColor(accentHex, "#38BDF8");
        String safeText = sanitizeCssColor(textHex, darkBg ? "#F1F5F9" : "#0F172A");

        StringBuilder body = new StringBuilder();
        List<String> codeBlocks = new ArrayList<>();
        String[] lines = (md == null ? "" : md).replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);

        int idx = 0;
        while (idx < lines.length) {
            String rawLine = lines[idx];
            String trim = rawLine.trim();

            if (trim.isEmpty()) {
                idx++;
                continue;
            }

            // 1. Fenced code block (``` or ~~~)
            if (trim.startsWith("```") || trim.startsWith("~~~")) {
                String fence = trim.startsWith("~~~") ? "~~~" : "```";
                String langHint = trim.substring(3).trim();
                int spaceCut = langHint.indexOf(' ');
                if (spaceCut > 0) langHint = langHint.substring(0, spaceCut);
                StringBuilder codeRaw = new StringBuilder();
                idx++;
                while (idx < lines.length && !lines[idx].trim().startsWith(fence)) {
                    if (codeRaw.length() > 0) codeRaw.append('\n');
                    codeRaw.append(lines[idx]);
                    idx++;
                }
                if (idx < lines.length && lines[idx].trim().startsWith(fence)) {
                    idx++;
                }
                int blockIndex = codeBlocks.size();
                String codeStr = codeRaw.toString();
                codeBlocks.add(codeStr);
                appendCodeBubble(body, blockIndex, langHint, codeStr, darkBg);
                continue;
            }

            // 2. Horizontal rules (---, ***, ___, spaced)
            if (HR_PATTERN.matcher(trim).matches()) {
                body.append("<hr/>");
                idx++;
                continue;
            }

            // 3. ATX Headings (# .. ######)
            int hashCount = countHeadingHashes(trim);
            if (hashCount > 0) {
                String headingContent = trim.substring(hashCount).trim();
                body.append("<h").append(hashCount).append(">")
                        .append(inlineMd(headingContent))
                        .append("</h").append(hashCount).append(">");
                idx++;
                continue;
            }

            // 4. Blockquote & GitHub Alerts (> [!NOTE], > [!TIP], > [!IMPORTANT], > [!WARNING], > [!CAUTION])
            if (trim.startsWith(">")) {
                List<String> quoteLines = new ArrayList<>();
                while (idx < lines.length && lines[idx].trim().startsWith(">")) {
                    String ql = lines[idx].trim().substring(1);
                    if (ql.startsWith(" ")) ql = ql.substring(1);
                    quoteLines.add(ql);
                    idx++;
                }
                appendBlockquoteOrAlert(body, quoteLines);
                continue;
            }

            // 5. Tables (header | ... + separator |---|)
            if (isTableHeader(lines, idx)) {
                List<String[]> rows = new ArrayList<>();
                String[] headers = splitTableRow(lines[idx]);
                String[] alignments = parseTableAlignments(lines[idx + 1]);
                idx += 2;
                while (idx < lines.length && lines[idx].contains("|") && !lines[idx].trim().isEmpty()) {
                    rows.add(splitTableRow(lines[idx]));
                    idx++;
                }
                appendTable(body, headers, alignments, rows);
                continue;
            }

            // 6. Task list / Unordered list
            if (isUnorderedOrTaskLine(trim)) {
                body.append("<ul>");
                while (idx < lines.length) {
                    String t = lines[idx].trim();
                    if (!isUnorderedOrTaskLine(t)) break;
                    Matcher taskM = TASK_LIST_PATTERN.matcher(t);
                    if (taskM.matches()) {
                        boolean checked = "x".equalsIgnoreCase(taskM.group(1));
                        body.append("<li class='task-li'><span class='task-box")
                                .append(checked ? " checked'><svg viewBox='0 0 24 24' width='12' height='12' fill='none' stroke='currentColor' stroke-width='3' stroke-linecap='round' stroke-linejoin='round'><polyline points='20 6 9 17 4 12'/></svg>" : "'>")
                                .append("</span><span>")
                                .append(inlineMd(taskM.group(2)))
                                .append("</span></li>");
                    } else {
                        body.append("<li>").append(inlineMd(t.substring(2).trim())).append("</li>");
                    }
                    idx++;
                }
                body.append("</ul>");
                continue;
            }

            // 7. Ordered list
            if (ORDERED_LIST_PATTERN.matcher(trim).matches()) {
                body.append("<ol>");
                while (idx < lines.length) {
                    String t = lines[idx].trim();
                    Matcher olM = ORDERED_LIST_PATTERN.matcher(t);
                    if (!olM.matches()) break;
                    body.append("<li>").append(inlineMd(olM.group(1))).append("</li>");
                    idx++;
                }
                body.append("</ol>");
                continue;
            }

            // 8. Paragraph (collect contiguous plain lines unless setext heading or block start)
            StringBuilder para = new StringBuilder(trim);
            idx++;
            while (idx < lines.length) {
                String nextRaw = lines[idx];
                String nextTrim = nextRaw.trim();
                if (nextTrim.isEmpty()) break;
                if (nextTrim.matches("^={3,}$")) {
                    body.append("<h1>").append(inlineMd(para.toString())).append("</h1>");
                    para.setLength(0);
                    idx++;
                    break;
                }
                if (nextTrim.matches("^-{3,}$") && !para.toString().contains("\n")) {
                    body.append("<h2>").append(inlineMd(para.toString())).append("</h2>");
                    para.setLength(0);
                    idx++;
                    break;
                }
                if (nextTrim.startsWith("```") || nextTrim.startsWith("~~~")
                        || countHeadingHashes(nextTrim) > 0
                        || HR_PATTERN.matcher(nextTrim).matches()
                        || nextTrim.startsWith(">")
                        || isUnorderedOrTaskLine(nextTrim)
                        || ORDERED_LIST_PATTERN.matcher(nextTrim).matches()
                        || isTableHeader(lines, idx)) {
                    break;
                }
                para.append(' ').append(nextTrim);
                idx++;
            }
            if (para.length() > 0) {
                body.append("<p>").append(inlineMd(para.toString())).append("</p>");
            }
        }

        String kwCol = darkBg ? "#C084FC" : "#7C3AED";
        String strCol = darkBg ? "#4ADE80" : "#15803D";
        String numCol = darkBg ? "#FB923C" : "#C2410C";
        String comCol = darkBg ? "#64748B" : "#6B7280";
        String tagCol = darkBg ? "#60A5FA" : "#1D4ED8";
        String annoCol = darkBg ? "#FBBF24" : "#B45309";
        String hrCol = darkBg ? "rgba(148,163,184,0.28)" : "rgba(15,23,42,0.14)";
        String tblAlt = darkBg ? "rgba(255,255,255,0.03)" : "rgba(15,23,42,0.025)";
        String inlineCodeBg = darkBg ? "rgba(148,163,184,0.16)" : "rgba(15,23,42,0.07)";

        String html = "<!DOCTYPE html><html dir='auto'><head><meta charset='utf-8'/>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'/>"
                + "<style>"
                + "*{box-sizing:border-box;}"
                + "body{background:" + bgHex + ";color:" + safeText + ";font-family:sans-serif;padding:16px 16px 28px;margin:0;line-height:1.7;word-wrap:break-word;}"
                + "h1,h2,h3,h4,h5,h6{color:" + safeAccent + ";margin:18px 0 8px;line-height:1.35;}"
                + "h1{font-size:1.55em;padding-bottom:6px;border-bottom:1px solid " + cardBorder + ";}"
                + "h2{font-size:1.3em;padding-bottom:4px;border-bottom:1px solid " + cardBorder + ";}"
                + "h3{font-size:1.12em;}"
                + "p{margin:8px 0;}"
                + "a{color:" + safeAccent + ";text-decoration:none;border-bottom:1px solid " + safeAccent + ";}"
                + "hr{border:0;height:1.5px;background:" + hrCol + ";margin:16px 0;border-radius:2px;}"
                + "ul,ol{margin:8px 0;padding-inline-start:22px;}"
                + "li{margin:4px 0;}"
                + "li.task-li{list-style:none;margin-inline-start:-16px;display:flex;align-items:flex-start;gap:8px;}"
                + ".task-box{width:17px;height:17px;border-radius:5px;border:1.5px solid " + mutedHex + ";display:inline-flex;align-items:center;justify-content:center;font-size:11px;font-weight:700;margin-top:4px;flex-shrink:0;color:#fff;}"
                + ".task-box.checked{background:" + safeAccent + ";border-color:" + safeAccent + ";}"
                + "code{background:" + inlineCodeBg + ";padding:2px 6px;border-radius:6px;font-family:monospace;font-size:0.9em;direction:ltr;unicode-bidi:embed;}"
                + "blockquote{background:" + cardHex + ";border:1px solid " + cardBorder + ";border-inline-start:3.5px solid " + safeAccent + ";border-radius:12px;margin:10px 0;padding:10px 14px;}"
                + "blockquote p{margin:3px 0;}"
                + ".code-bubble{background:" + codeBg + ";border:1px solid " + cardBorder + ";border-radius:14px;margin:12px 0;overflow:hidden;box-shadow:0 4px 14px rgba(0,0,0,0.08);}"
                + ".code-head{background:" + codeHeadBg + ";display:flex;align-items:center;justify-content:space-between;padding:7px 12px;border-bottom:1px solid " + cardBorder + ";}"
                + ".code-lang{font-family:monospace;font-size:11px;font-weight:700;color:" + mutedHex + ";text-transform:uppercase;letter-spacing:0.6px;}"
                + ".copy-btn{background:" + safeAccent + ";color:#fff;border:0;border-radius:9px;padding:4px 10px;font-size:11px;font-weight:700;cursor:pointer;}"
                + ".copy-btn:active{opacity:0.8;}"
                + ".code-pre{margin:0;padding:12px;overflow-x:auto;font-family:monospace;font-size:12.5px;line-height:1.55;direction:ltr;text-align:left;background:transparent;}"
                + ".code-pre code{background:transparent;padding:0;border-radius:0;font-size:inherit;}"
                + ".tok-kw{color:" + kwCol + ";font-weight:600;}.tok-str{color:" + strCol + ";}.tok-num{color:" + numCol + ";}"
                + ".tok-com{color:" + comCol + ";font-style:italic;}.tok-tag{color:" + tagCol + ";}.tok-anno{color:" + annoCol + ";}"
                + ".gh-alert{border-radius:14px;padding:11px 14px;margin:12px 0;border:1px solid " + cardBorder + ";border-inline-start:4px solid var(--al-col);background:" + cardHex + ";}"
                + ".gh-alert-title{display:flex;align-items:center;gap:7px;font-weight:700;font-size:13px;color:var(--al-col);margin-bottom:4px;}"
                + ".gh-alert-body p{margin:3px 0;}"
                + ".gh-note{--al-col:#3B82F6;}.gh-tip{--al-col:#10B981;}.gh-important{--al-col:#A855F7;}.gh-warning{--al-col:#F59E0B;}.gh-caution{--al-col:#EF4444;}"
                + ".table-wrap{overflow-x:auto;margin:12px 0;border-radius:12px;border:1px solid " + cardBorder + ";background:" + cardHex + ";}"
                + "table{width:100%;border-collapse:collapse;font-size:13.5px;}"
                + "th,td{padding:8px 11px;border-bottom:1px solid " + cardBorder + ";}"
                + "th{background:" + codeHeadBg + ";font-weight:700;color:" + safeAccent + ";}"
                + "tr:nth-child(even) td{background:" + tblAlt + ";}"
                + "img{max-width:100%;border-radius:10px;}"
                + ".badge-chip{display:inline-block;padding:2px 8px;border-radius:9px;background:" + inlineCodeBg + ";border:1px solid " + cardBorder + ";font-size:12px;}"
                + "</style>"
                + "<script>"
                + "function copyCodeBlock(idx,btn){try{if(window.MdBridge&&window.MdBridge.copyCode){window.MdBridge.copyCode(idx);if(btn){var prev=btn.textContent;btn.textContent='הועתק';setTimeout(function(){btn.textContent=prev;},1400);}}}catch(e){}}"
                + "</script>"
                + "</head><body>" + body + "</body></html>";

        return new MarkdownRenderResult(html, codeBlocks);
    }

    private static int countHeadingHashes(String trim) {
        int count = 0;
        while (count < trim.length() && count < 6 && trim.charAt(count) == '#') {
            count++;
        }
        if (count > 0 && count < trim.length() && Character.isWhitespace(trim.charAt(count))) {
            return count;
        }
        return 0;
    }

    private static boolean isUnorderedOrTaskLine(String trim) {
        return trim.startsWith("- ") || trim.startsWith("* ") || trim.startsWith("+ ");
    }

    private static boolean isTableHeader(String[] lines, int idx) {
        if (idx + 1 >= lines.length) return false;
        String header = lines[idx].trim();
        String sep = lines[idx + 1].trim();
        if (!header.contains("|") || !sep.contains("-")) return false;
        return sep.matches("^\\|?\\s*:?-{2,}:?\\s*(?:\\|\\s*:?-{2,}:?\\s*)*\\|?$");
    }

    private static String[] splitTableRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
        String[] raw = s.split("\\|", -1);
        for (int i = 0; i < raw.length; i++) {
            raw[i] = raw[i].trim();
        }
        return raw;
    }

    private static String[] parseTableAlignments(String sepLine) {
        String[] parts = splitTableRow(sepLine);
        String[] aligns = new String[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            boolean left = p.startsWith(":");
            boolean right = p.endsWith(":");
            if (left && right) aligns[i] = "center";
            else if (right) aligns[i] = "right";
            else aligns[i] = "start";
        }
        return aligns;
    }

    private static void appendTable(StringBuilder body, String[] headers, String[] aligns, List<String[]> rows) {
        body.append("<div class='table-wrap'><table><thead><tr>");
        for (int i = 0; i < headers.length; i++) {
            String align = i < aligns.length ? aligns[i] : "start";
            body.append("<th style='text-align:").append(align).append("'>").append(inlineMd(headers[i])).append("</th>");
        }
        body.append("</tr></thead><tbody>");
        for (String[] row : rows) {
            body.append("<tr>");
            int cols = Math.max(headers.length, row.length);
            for (int i = 0; i < cols; i++) {
                String align = i < aligns.length ? aligns[i] : "start";
                String val = i < row.length ? row[i] : "";
                body.append("<td style='text-align:").append(align).append("'>").append(inlineMd(val)).append("</td>");
            }
            body.append("</tr>");
        }
        body.append("</tbody></table></div>");
    }

    private static void appendBlockquoteOrAlert(StringBuilder body, List<String> quoteLines) {
        if (quoteLines.isEmpty()) return;
        Matcher alertM = GH_ALERT_HEADER_PATTERN.matcher(quoteLines.get(0).trim());
        if (alertM.matches()) {
            String type = alertM.group(1).toUpperCase(Locale.ROOT);
            String remainder = alertM.group(2) != null ? alertM.group(2).trim() : "";
            String cls;
            String label;
            String glyph;
            switch (type) {
                case "TIP":
                    cls = "gh-tip";
                    label = "טיפ • TIP";
                    glyph = "<svg width='14' height='14' viewBox='0 0 24 24' fill='currentColor'><path d='M9 21c0 .55.45 1 1 1h4c.55 0 1-.45 1-1v-1H9v1zm3-19C8.14 2 5 5.14 5 9c0 2.38 1.19 4.47 3 5.74V17c0 .55.45 1 1 1h6c.55 0 1-.45 1-1v-2.26c1.81-1.27 3-3.36 3-5.74 0-3.86-3.14-7-7-7z'/></svg>";
                    break;
                case "IMPORTANT":
                    cls = "gh-important";
                    label = "חשוב • IMPORTANT";
                    glyph = "<svg width='14' height='14' viewBox='0 0 24 24' fill='currentColor'><path d='M12 2L2 12l10 10 10-10L12 2zm0 5a1.25 1.25 0 110 2.5A1.25 1.25 0 0112 7zm-1 4h2v6h-2v-6z'/></svg>";
                    break;
                case "WARNING":
                    cls = "gh-warning";
                    label = "אזהרה • WARNING";
                    glyph = "<svg width='14' height='14' viewBox='0 0 24 24' fill='currentColor'><path d='M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z'/></svg>";
                    break;
                case "CAUTION":
                    cls = "gh-caution";
                    label = "זהירות • CAUTION";
                    glyph = "<svg width='14' height='14' viewBox='0 0 24 24' fill='currentColor'><path d='M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z'/></svg>";
                    break;
                default:
                    cls = "gh-note";
                    label = "הערה • NOTE";
                    glyph = "<svg width='14' height='14' viewBox='0 0 24 24' fill='currentColor'><path d='M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z'/></svg>";
                    break;
            }
            body.append("<div class='gh-alert ").append(cls).append("'>")
                    .append("<div class='gh-alert-title'><span>").append(glyph).append("</span><span>").append(label).append("</span></div>")
                    .append("<div class='gh-alert-body'>");
            if (!remainder.isEmpty()) {
                body.append("<p>").append(inlineMd(remainder)).append("</p>");
            }
            for (int i = 1; i < quoteLines.size(); i++) {
                String ql = quoteLines.get(i).trim();
                if (!ql.isEmpty()) {
                    body.append("<p>").append(inlineMd(ql)).append("</p>");
                }
            }
            body.append("</div></div>");
            return;
        }
        body.append("<blockquote>");
        for (String ql : quoteLines) {
            if (ql.trim().isEmpty()) {
                body.append("<br/>");
            } else {
                body.append("<p>").append(inlineMd(ql)).append("</p>");
            }
        }
        body.append("</blockquote>");
    }

    private static void appendCodeBubble(StringBuilder body, int blockIndex, String langHint, String codeStr, boolean darkBg) {
        String displayLang = (langHint == null || langHint.isEmpty()) ? "CODE" : escapeHtml(langHint);
        String highlighted = highlightCodeBlockToHtml(codeStr, langHint);
        body.append("<div class='code-bubble'>")
                .append("<div class='code-head'>")
                .append("<span class='code-lang'>").append(displayLang).append("</span>")
                .append("<button type='button' class='copy-btn' onclick='copyCodeBlock(").append(blockIndex).append(",this)'>העתק</button>")
                .append("</div>")
                .append("<pre class='code-pre'><code>").append(highlighted).append("</code></pre>")
                .append("</div>");
    }

    public static String highlightCodeBlockToHtml(String rawCode, String langHint) {
        if (rawCode == null || rawCode.isEmpty()) return "";
        Language lang = languageFromHint(langHint);
        List<int[]> spans = new ArrayList<>();
        scanLanguageTokens(rawCode, lang, (kind, start, end) -> {
            if (start >= 0 && end > start && end <= rawCode.length()) {
                spans.add(new int[]{start, end, kind.ordinal()});
            }
        });
        if (spans.isEmpty()) {
            return escapeHtml(rawCode);
        }
        java.util.Collections.sort(spans, (a, b) -> {
            int cmp = Integer.compare(a[0], b[0]);
            return cmp != 0 ? cmp : Integer.compare(a[1], b[1]);
        });
        StringBuilder out = new StringBuilder(rawCode.length() + spans.size() * 24);
        int cursor = 0;
        for (int[] sp : spans) {
            int st = sp[0];
            int en = sp[1];
            if (st < cursor) continue;
            if (st > cursor) {
                out.append(escapeHtml(rawCode.substring(cursor, st)));
            }
            TokenKind kind = TokenKind.values()[sp[2]];
            String cls;
            switch (kind) {
                case KEYWORD: cls = "tok-kw"; break;
                case STRING: cls = "tok-str"; break;
                case NUMBER: cls = "tok-num"; break;
                case COMMENT: cls = "tok-com"; break;
                case TAG: cls = "tok-tag"; break;
                case ATTR: cls = "tok-attr"; break;
                case ANNO: cls = "tok-anno"; break;
                default: cls = ""; break;
            }
            out.append("<span class='").append(cls).append("'>")
                    .append(escapeHtml(rawCode.substring(st, en)))
                    .append("</span>");
            cursor = en;
        }
        if (cursor < rawCode.length()) {
            out.append(escapeHtml(rawCode.substring(cursor)));
        }
        return out.toString();
    }

    private static String inlineMd(String s) {
        if (s == null || s.isEmpty()) return "";
        // Protect inline code spans first so markdown delimiters inside backticks stay literal
        List<String> codeSnippets = new ArrayList<>();
        StringBuilder protectedCode = new StringBuilder();
        int idx = 0;
        while (idx < s.length()) {
            int tick = s.indexOf('`', idx);
            if (tick < 0) {
                protectedCode.append(s.substring(idx));
                break;
            }
            int endTick = s.indexOf('`', tick + 1);
            if (endTick < 0) {
                protectedCode.append(s.substring(idx));
                break;
            }
            protectedCode.append(s, idx, tick);
            String placeholder = "\uE000INLCODE" + codeSnippets.size() + "\uE001";
            codeSnippets.add("<code>" + escapeHtml(s.substring(tick + 1, endTick)) + "</code>");
            protectedCode.append(placeholder);
            idx = endTick + 1;
        }

        String esc = escapeHtml(protectedCode.toString());

        // Safe inline images ![alt](url)
        Matcher imgM = INLINE_IMAGE_PATTERN.matcher(esc);
        StringBuffer imgSb = new StringBuffer();
        while (imgM.find()) {
            String alt = imgM.group(1);
            String url = unescapeBasic(imgM.group(2).trim());
            if (isSafeExternalUrl(url)) {
                imgM.appendReplacement(imgSb, Matcher.quoteReplacement("<img src='" + escapeAttr(url) + "' alt='" + escapeAttr(unescapeBasic(alt)) + "'/>"));
            } else {
                imgM.appendReplacement(imgSb, Matcher.quoteReplacement("<span class='badge-chip'>[IMG] " + alt + "</span>"));
            }
        }
        imgM.appendTail(imgSb);
        esc = imgSb.toString();

        // Safe links [text](url) — strictly http://, https://, or # anchors
        Matcher linkM = INLINE_LINK_PATTERN.matcher(esc);
        StringBuffer linkSb = new StringBuffer();
        while (linkM.find()) {
            String label = linkM.group(1);
            String url = unescapeBasic(linkM.group(2).trim());
            if (isSafeHref(url)) {
                linkM.appendReplacement(linkSb, Matcher.quoteReplacement("<a href='" + escapeAttr(url) + "'>" + label + "</a>"));
            } else {
                linkM.appendReplacement(linkSb, Matcher.quoteReplacement(label));
            }
        }
        linkM.appendTail(linkSb);
        esc = linkSb.toString();

        // Strikethrough, Bold+Italic, Bold, Underline, Italic
        esc = esc.replaceAll("~~([^~]+)~~", "<del>$1</del>");
        esc = esc.replaceAll("\\*\\*\\*([^*]+)\\*\\*\\*", "<b><i>$1</i></b>");
        esc = esc.replaceAll("___([^_]+)___", "<b><i>$1</i></b>");
        esc = esc.replaceAll("\\*\\*([^*]+)\\*\\*", "<b>$1</b>");
        esc = esc.replaceAll("__([^_]+)__", "<u>$1</u>");
        esc = esc.replaceAll("\\*([^*\\n]+)\\*", "<i>$1</i>");
        esc = esc.replaceAll("(?<![A-Za-z0-9])_([^_\\n]+)_(?![A-Za-z0-9])", "<i>$1</i>");

        for (int i = 0; i < codeSnippets.size(); i++) {
            esc = esc.replace("\uE000INLCODE" + i + "\uE001", codeSnippets.get(i));
        }
        return esc;
    }

    private static boolean isSafeExternalUrl(String url) {
        if (url == null) return false;
        String low = url.trim().toLowerCase(Locale.ROOT);
        return low.startsWith("https://") || low.startsWith("http://");
    }

    private static boolean isSafeHref(String url) {
        if (url == null) return false;
        String t = url.trim();
        if (t.startsWith("#") && t.length() > 1) return true;
        String low = t.toLowerCase(Locale.ROOT);
        return low.startsWith("https://") || low.startsWith("http://");
    }

    private static String sanitizeCssColor(String color, String fallback) {
        if (color == null) return fallback;
        String t = color.trim();
        if (t.matches("^#[0-9a-fA-F]{6}$") || t.matches("^#[0-9a-fA-F]{8}$")) {
            return t;
        }
        return fallback;
    }

    private static String unescapeBasic(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
    }

    private static String escapeAttr(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("'", "&#39;").replace("\"", "&quot;");
    }

    private static String escapeHtml(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            sb.append(escapeHtmlChar(s.charAt(i)));
        }
        return sb.toString();
    }

    private static String escapeHtmlChar(char c) {
        switch (c) {
            case '&': return "&amp;";
            case '<': return "&lt;";
            case '>': return "&gt;";
            case '"': return "&quot;";
            case '\'': return "&#39;";
            default: return String.valueOf(c);
        }
    }
}
