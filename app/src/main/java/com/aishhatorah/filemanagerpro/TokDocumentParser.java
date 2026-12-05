package com.aishhatorah.filemanagerpro;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * מפרש קבצי .tok (תוכנת העימוד):
 * - תומך בקבצי ZIP המכילים קבצי JSON (כגון manifest.json + text.json / content.json / settings.json)
 * - תומך בזרמי GZIP בודדים או משורשרים / עטופים (כולל ערכים דחוסים בתוך ZIP או רצף שדות GZIP/ZLIB)
 * - מציג בצורה קריאה את המניפסט והגדרות העימוד לצד טקסט המסמך המלא.
 */
public final class TokDocumentParser {

    private static final int MAX_STREAM_BYTES = 24 * 1024 * 1024;

    private TokDocumentParser() {
    }

    public static final class NamedJsonPart {
        public final String name;
        public final Object parsed;

        public NamedJsonPart(String name, Object parsed) {
            this.name = name;
            this.parsed = parsed;
        }
    }

    public static String extractReadableText(File file) {
        if (file == null || !file.exists()) {
            return "קובץ ה-TOK לא נמצא.";
        }
        try (InputStream is = new BufferedInputStream(new FileInputStream(file))) {
            byte[] raw = readBoundedBytes(is, MAX_STREAM_BYTES);
            return extractReadableTextFromBytes(raw, file.getName());
        } catch (Exception e) {
            return "לא ניתן לקרוא קובץ TOK זה: " + e.getMessage();
        }
    }

    public static String extractReadableTextFromBytes(byte[] rawBytes, String fileNameHint) {
        if (rawBytes == null || rawBytes.length == 0) {
            return "(קובץ ה-TOK ריק)";
        }

        List<NamedJsonPart> parts = new ArrayList<>();

        // 1. ניסיון כארכיון ZIP המכיל קבצי JSON (דחוסים או גלויים)
        if (looksLikeZip(rawBytes)) {
            extractJsonPartsFromZip(rawBytes, parts);
        }

        // 2. ניסיון כזרמי GZIP (בודד, משורשרים ב-GZIPInputStream או מופרדים בבלוקים)
        if (parts.isEmpty() && looksLikeGzip(rawBytes)) {
            extractJsonPartsFromGzipBlocks(rawBytes, parts);
        }

        // 3. ניסיון ZLIB (דחיסת Deflate גולמית)
        if (parts.isEmpty() && looksLikeZlib(rawBytes)) {
            try {
                byte[] inflated = readBoundedBytes(new InflaterInputStream(new ByteArrayInputStream(rawBytes)), MAX_STREAM_BYTES);
                String text = decodeUtf8NoBom(inflated);
                collectJsonChunks("tok", text, parts);
            } catch (Throwable ignored) {
            }
        }

        // 4. סריקה כללית אחר מקטעי GZIP בתוך מעטפת בינארית (למקרה של Header מותאם לפני הזרמים)
        if (parts.isEmpty()) {
            scanEmbeddedGzipStreams(rawBytes, parts);
        }

        // 5. גיבוי כטקסט JSON גלוי
        if (parts.isEmpty()) {
            String plain = decodeUtf8NoBom(rawBytes);
            collectJsonChunks(fileNameHint != null ? fileNameHint : "document", plain, parts);
            if (parts.isEmpty() && isMostlyPrintable(plain)) {
                return plain.trim();
            }
        }

        if (parts.isEmpty()) {
            return "(לא זוהה תוכן JSON קריא בתוך קובץ ה-TOK)";
        }

        return formatTokParts(parts);
    }

    private static void extractJsonPartsFromZip(byte[] zipBytes, List<NamedJsonPart> out) {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    byte[] entryBytes = readBoundedBytes(zis, MAX_STREAM_BYTES);
                    String entryName = entry.getName();
                    if (looksLikeGzip(entryBytes)) {
                        try {
                            entryBytes = readBoundedBytes(new GZIPInputStream(new ByteArrayInputStream(entryBytes)), MAX_STREAM_BYTES);
                        } catch (Throwable ignored) {
                        }
                    }
                    String text = decodeUtf8NoBom(entryBytes);
                    collectJsonChunks(entryName, text, out);
                }
                zis.closeEntry();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void extractJsonPartsFromGzipBlocks(byte[] gzBytes, List<NamedJsonPart> out) {
        // Java GZIPInputStream קורא ברצף גם חברי GZIP משורשרים באותו קובץ
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(gzBytes))) {
            byte[] decompressed = readBoundedBytes(gis, MAX_STREAM_BYTES);
            collectJsonChunks("gzip", decodeUtf8NoBom(decompressed), out);
        } catch (Throwable ignored) {
        }
        if (out.size() < 2) {
            List<NamedJsonPart> scanned = new ArrayList<>();
            scanEmbeddedGzipStreams(gzBytes, scanned);
            if (scanned.size() > out.size()) {
                out.clear();
                out.addAll(scanned);
            }
        }
    }

    private static void scanEmbeddedGzipStreams(byte[] bytes, List<NamedJsonPart> out) {
        int partIdx = 1;
        for (int i = 0; i + 10 < bytes.length; i++) {
            if ((bytes[i] & 0xFF) == 0x1F && (bytes[i + 1] & 0xFF) == 0x8B && (bytes[i + 2] & 0xFF) == 0x08) {
                try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(bytes, i, bytes.length - i))) {
                    byte[] chunk = readBoundedBytes(gis, MAX_STREAM_BYTES);
                    String text = decodeUtf8NoBom(chunk);
                    int before = out.size();
                    collectJsonChunks("stream_" + partIdx, text, out);
                    if (out.size() > before) {
                        partIdx++;
                        i += 10;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void collectJsonChunks(String sourceName, String text, List<NamedJsonPart> out) {
        if (text == null) return;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return;
        List<String> chunks = splitTopLevelJsonChunks(trimmed);
        for (int i = 0; i < chunks.size(); i++) {
            try {
                Object parsed = new SimpleJsonParser(chunks.get(i)).parseValue();
                String label = chunks.size() == 1 ? sourceName : (sourceName + "#" + (i + 1));
                out.add(new NamedJsonPart(label, parsed));
            } catch (Throwable ignored) {
            }
        }
    }

    static List<String> splitTopLevelJsonChunks(String input) {
        List<String> chunks = new ArrayList<>();
        int n = input.length();
        int i = 0;
        while (i < n) {
            char ch = input.charAt(i);
            if (ch != '{' && ch != '[') {
                i++;
                continue;
            }
            int start = i;
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            while (i < n) {
                char c = input.charAt(i);
                if (inString) {
                    if (escaped) {
                        escaped = false;
                    } else if (c == '\\') {
                        escaped = true;
                    } else if (c == '"') {
                        inString = false;
                    }
                } else {
                    if (c == '"') {
                        inString = true;
                    } else if (c == '{' || c == '[') {
                        depth++;
                    } else if (c == '}' || c == ']') {
                        depth--;
                        if (depth == 0) {
                            chunks.add(input.substring(start, i + 1));
                            i++;
                            break;
                        }
                    }
                }
                i++;
            }
            if (depth != 0) break;
        }
        return chunks;
    }

    @SuppressWarnings("unchecked")
    private static String formatTokParts(List<NamedJsonPart> parts) {
        List<NamedJsonPart> manifestParts = new ArrayList<>();
        List<NamedJsonPart> textParts = new ArrayList<>();

        for (NamedJsonPart part : parts) {
            String lowerName = part.name.toLowerCase(Locale.ROOT);
            boolean explicitManifest = lowerName.contains("manifest")
                    || lowerName.contains("meta")
                    || lowerName.contains("setting")
                    || lowerName.contains("config");
            boolean explicitText = lowerName.contains("text")
                    || lowerName.contains("content")
                    || lowerName.contains("body")
                    || lowerName.contains("doc")
                    || lowerName.contains("chapter")
                    || lowerName.contains("book");

            if (explicitManifest && !explicitText) {
                manifestParts.add(part);
            } else if (explicitText && !explicitManifest) {
                textParts.add(part);
            } else if (part.parsed instanceof Map<?, ?>) {
                Map<String, Object> map = (Map<String, Object>) part.parsed;
                if (looksLikeManifestMap(map) && !looksLikeBodyTextMap(map)) {
                    manifestParts.add(part);
                } else if (looksLikeBodyTextMap(map) && !looksLikeManifestMap(map)) {
                    textParts.add(part);
                } else {
                    // מכיל גם מניפסט וגם טקסט באותו אובייקט, או חלק משולב
                    manifestParts.add(part);
                    textParts.add(part);
                }
            } else {
                textParts.add(part);
            }
        }

        StringBuilder out = new StringBuilder();
        StringBuilder manifestSection = new StringBuilder();
        for (NamedJsonPart p : manifestParts) {
            appendManifestMetadata(p.parsed, "", manifestSection, 0);
        }

        String metaStr = manifestSection.toString().trim();
        if (!metaStr.isEmpty()) {
            out.append("=== פרטי המסמך והגדרות עימוד ===\n");
            out.append(metaStr).append("\n\n");
        }

        StringBuilder bodySection = new StringBuilder();
        for (NamedJsonPart p : textParts) {
            extractDocumentBodyText(p.parsed, null, bodySection, 0);
        }
        String bodyStr = bodySection.toString().replaceAll("\n{3,}", "\n\n").trim();
        if (!bodyStr.isEmpty()) {
            if (!metaStr.isEmpty()) {
                out.append("=== תוכן המסמך ===\n");
            }
            out.append(bodyStr);
        }

        String finalStr = out.toString().trim();
        return finalStr.isEmpty() ? "(המסמך אינו מכיל טקסט להצגה)" : finalStr;
    }

    private static boolean looksLikeManifestMap(Map<String, Object> map) {
        int score = 0;
        for (String key : map.keySet()) {
            String k = key.toLowerCase(Locale.ROOT);
            if (k.contains("manifest") || k.contains("setting") || k.contains("config")
                    || k.contains("page") || k.contains("margin") || k.contains("font")
                    || k.equals("version") || k.equals("author") || k.equals("title")
                    || k.equals("software") || k.equals("app") || k.equals("layout")
                    || k.equals("columns") || k.equals("rtl")) {
                score++;
            }
        }
        return score >= 1;
    }

    private static boolean looksLikeBodyTextMap(Map<String, Object> map) {
        for (String key : map.keySet()) {
            String k = key.toLowerCase(Locale.ROOT);
            if (k.equals("text") || k.equals("content") || k.equals("body")
                    || k.equals("paragraphs") || k.equals("blocks") || k.equals("sections")
                    || k.equals("chapters") || k.equals("pages") || k.equals("lines")
                    || k.equals("spans") || k.equals("runs")) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static void appendManifestMetadata(Object node, String path, StringBuilder sb, int depth) {
        if (node == null || depth > 5) return;
        if (node instanceof Map<?, ?>) {
            Map<String, Object> map = (Map<String, Object>) node;
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                String key = entry.getKey();
                String lower = key.toLowerCase(Locale.ROOT);
                // אל תדפיס מערכי טקסט גדולים בתוך מקטע המניפסט
                if (lower.equals("text") || lower.equals("content") || lower.equals("body")
                        || lower.equals("paragraphs") || lower.equals("blocks") || lower.equals("sections")
                        || lower.equals("pages") || lower.equals("chapters") || lower.equals("lines")
                        || lower.equals("runs") || lower.equals("spans")) {
                    continue;
                }
                Object val = entry.getValue();
                if (val == null) continue;
                String prettyKey = translateMetaKey(key);
                String nextPath = path.isEmpty() ? prettyKey : (path + " • " + prettyKey);
                if (val instanceof Map<?, ?>) {
                    appendManifestMetadata(val, nextPath, sb, depth + 1);
                } else if (val instanceof List<?>) {
                    List<?> list = (List<?>) val;
                    if (list.isEmpty()) continue;
                    boolean allPrimitive = true;
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> || item instanceof List<?>) {
                            allPrimitive = false;
                            break;
                        }
                    }
                    if (allPrimitive && list.size() <= 16) {
                        sb.append(nextPath).append(": ");
                        for (int i = 0; i < list.size(); i++) {
                            if (i > 0) sb.append(", ");
                            sb.append(list.get(i));
                        }
                        sb.append("\n");
                    } else if (list.size() <= 10) {
                        sb.append(nextPath).append(": (").append(list.size()).append(" פריטים)\n");
                    }
                } else {
                    String s = String.valueOf(val).trim();
                    if (!s.isEmpty() && s.length() <= 240) {
                        sb.append(nextPath).append(": ").append(s).append("\n");
                    }
                }
            }
        }
    }

    private static String translateMetaKey(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        switch (k) {
            case "title":
            case "bookname":
            case "booktitle":
            case "documenttitle":
            case "name":
                return "שם המסמך";
            case "author":
            case "creator":
                return "מחבר";
            case "version":
            case "formatversion":
            case "appversion":
                return "גרסה";
            case "software":
            case "app":
            case "generator":
                return "תוכנה";
            case "settings":
            case "config":
            case "layout":
                return "הגדרות";
            case "manifest":
                return "מניפסט";
            case "pagesize":
                return "גודל עמוד";
            case "width":
                return "רוחב";
            case "height":
                return "גובה";
            case "margins":
                return "שוליים";
            case "font":
            case "fontfamily":
                return "גופן";
            case "fontsize":
                return "גודל גופן";
            case "lineheight":
            case "linespacing":
                return "מרווח שורות";
            case "columns":
                return "טורים";
            case "rtl":
                return "מימין לשמאל";
            case "direction":
                return "כיוון טקסט";
            case "created":
            case "createdat":
                return "נוצר";
            case "modified":
            case "updatedat":
                return "עודכן";
            default:
                return key;
        }
    }

    @SuppressWarnings("unchecked")
    private static void extractDocumentBodyText(Object node, String parentKey, StringBuilder sb, int depth) {
        if (node == null || depth > 28) return;
        if (node instanceof String) {
            String str = ((String) node).trim();
            if (str.isEmpty()) return;
            String pk = parentKey != null ? parentKey.toLowerCase(Locale.ROOT) : "";
            boolean isTextKey = pk.isEmpty()
                    || pk.equals("text") || pk.equals("content") || pk.equals("body")
                    || pk.equals("value") || pk.equals("paragraph") || pk.equals("paragraphs")
                    || pk.equals("line") || pk.equals("lines")
                    || pk.equals("runs") || pk.equals("spans")
                    || pk.equals("blocks") || pk.equals("sections") || pk.equals("chapters")
                    || pk.equals("pages") || pk.equals("items") || pk.equals("children")
                    || pk.equals("heading") || pk.equals("title") || pk.equals("subtitle")
                    || pk.equals("caption") || pk.equals("note") || pk.equals("notes")
                    || pk.equals("footnote") || pk.equals("footnotes")
                    || pk.equals("html") || pk.equals("markdown") || pk.equals("raw");
            if (isTextKey) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n' && sb.charAt(sb.length() - 1) != ' ') {
                    sb.append(pk.equals("runs") || pk.equals("spans") ? " " : "\n");
                }
                sb.append(str);
                if (!pk.equals("runs") && !pk.equals("spans")) {
                    sb.append("\n");
                }
            }
            return;
        }
        if (node instanceof List<?>) {
            List<?> list = (List<?>) node;
            for (Object item : list) {
                int before = sb.length();
                extractDocumentBodyText(item, parentKey, sb, depth + 1);
                if (sb.length() > before && sb.charAt(sb.length() - 1) != '\n'
                        && !"runs".equalsIgnoreCase(parentKey) && !"spans".equalsIgnoreCase(parentKey)) {
                    sb.append("\n");
                }
            }
            return;
        }
        if (node instanceof Map<?, ?>) {
            Map<String, Object> map = (Map<String, Object>) node;
            // סדר עדיפות לשדות טקסט במסמכי עימוד (כותרות לפני גוף הפסקאות)
            String[] priorityKeys = {
                    "heading", "title", "subtitle",
                    "text", "content", "body", "paragraphs", "blocks", "sections",
                    "chapters", "pages", "lines", "runs", "spans", "children", "items",
                    "footnotes", "notes", "value"
            };
            java.util.Set<String> visited = new java.util.HashSet<>();
            for (String key : priorityKeys) {
                for (Map.Entry<String, Object> entry : map.entrySet()) {
                    if (entry.getKey().equalsIgnoreCase(key) && entry.getValue() != null) {
                        visited.add(entry.getKey());
                        if ("pages".equalsIgnoreCase(key) && entry.getValue() instanceof List<?>) {
                            List<?> pages = (List<?>) entry.getValue();
                            for (int i = 0; i < pages.size(); i++) {
                                if (pages.size() > 1) {
                                    sb.append("\n--- עמוד ").append(i + 1).append(" ---\n");
                                }
                                extractDocumentBodyText(pages.get(i), key, sb, depth + 1);
                            }
                        } else {
                            extractDocumentBodyText(entry.getValue(), entry.getKey(), sb, depth + 1);
                        }
                    }
                }
            }
            // תמיכה בפרקי משנה נוספים רק אם לא נמצאו בתוך הגדרות
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if (visited.contains(entry.getKey())) continue;
                String k = entry.getKey().toLowerCase(Locale.ROOT);
                if (k.equals("manifest") || k.equals("settings") || k.equals("config")
                        || k.equals("styles") || k.equals("style") || k.equals("margins")
                        || k.equals("font") || k.equals("layout") || k.equals("version")
                        || k.equals("id") || k.equals("type") || k.equals("align")) {
                    continue;
                }
                if (entry.getValue() instanceof Map<?, ?> || entry.getValue() instanceof List<?>) {
                    extractDocumentBodyText(entry.getValue(), entry.getKey(), sb, depth + 1);
                }
            }
        }
    }

    private static boolean looksLikeZip(byte[] b) {
        return b.length >= 4 && b[0] == 0x50 && b[1] == 0x4B;
    }

    private static boolean looksLikeGzip(byte[] b) {
        return b.length >= 3 && (b[0] & 0xFF) == 0x1F && (b[1] & 0xFF) == 0x8B;
    }

    private static boolean looksLikeZlib(byte[] b) {
        if (b.length < 2) return false;
        int cmf = b[0] & 0xFF;
        int flg = b[1] & 0xFF;
        return (cmf & 0x0F) == 8 && ((cmf * 256 + flg) % 31 == 0);
    }

    private static String decodeUtf8NoBom(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        return new String(bytes, offset, bytes.length - offset, StandardCharsets.UTF_8);
    }

    private static boolean isMostlyPrintable(String s) {
        if (s == null || s.trim().isEmpty()) return false;
        int sample = Math.min(s.length(), 400);
        int ctrl = 0;
        for (int i = 0; i < sample; i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\n' && c != '\r' && c != '\t') ctrl++;
        }
        return ctrl * 10 <= sample;
    }

    private static byte[] readBoundedBytes(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        int r;
        while ((r = is.read(buf)) != -1) {
            int toWrite = Math.min(r, maxBytes - total);
            if (toWrite > 0) {
                baos.write(buf, 0, toWrite);
                total += toWrite;
            }
            if (total >= maxBytes) break;
        }
        return baos.toByteArray();
    }

    /**
     * מפרש JSON קל-משקל ללא תלות חיצונית (עובד בצורה מלאה גם ב-Android וגם בבדיקות JVM).
     */
    private static final class SimpleJsonParser {
        private final String src;
        private int pos = 0;

        SimpleJsonParser(String src) {
            this.src = src;
        }

        Object parseValue() throws IOException {
            skipWhitespace();
            if (pos >= src.length()) throw new IOException("Unexpected end of JSON");
            char c = src.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' || c == 'f') return parseBoolean();
            if (c == 'n') {
                expectLiteral("null");
                return null;
            }
            if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
            throw new IOException("Unexpected char at " + pos + ": " + c);
        }

        private Map<String, Object> parseObject() throws IOException {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != '"') {
                    throw new IOException("Expected key quote at " + pos);
                }
                String key = parseString();
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new IOException("Expected ':' at " + pos);
                }
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IOException("Expected ',' or '}' at " + pos);
                }
            }
            return map;
        }

        private List<Object> parseArray() throws IOException {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IOException("Expected ',' or ']' at " + pos);
                }
            }
            return list;
        }

        private String parseString() throws IOException {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= src.length()) break;
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 <= src.length()) {
                                String hex = src.substring(pos, pos + 4);
                                sb.append((char) Integer.parseInt(hex, 16));
                                pos += 4;
                            }
                            break;
                        default: sb.append(esc); break;
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IOException("Unterminated string");
        }

        private Boolean parseBoolean() throws IOException {
            if (src.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (src.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new IOException("Invalid boolean at " + pos);
        }

        private Number parseNumber() throws IOException {
            int start = pos;
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            String numStr = src.substring(start, pos);
            try {
                if (numStr.contains(".") || numStr.contains("e") || numStr.contains("E")) {
                    return Double.parseDouble(numStr);
                }
                return Long.parseLong(numStr);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid number: " + numStr);
            }
        }

        private void expectLiteral(String lit) throws IOException {
            if (!src.startsWith(lit, pos)) {
                throw new IOException("Expected " + lit);
            }
            pos += lit.length();
        }

        private void skipWhitespace() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
