package com.aishhatorah.filemanagerpro;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.Xml;

import androidx.core.graphics.PathParser;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * מנוע רינדור מהיר ונקי של קבצי SVG ו-SVGZ לתמונות ממוזערות (Thumbnails) באמצעות Android Canvas ו-PathParser.
 * אינו תלוי בספריות חיצוניות ותומך בשכבות (g), טרנספורמציות, viewBox, style, fill ו-stroke.
 */
public final class SvgThumbnailRenderer {

    private static final int MAX_SVG_BYTES = 1024 * 1024;
    private static final Pattern CSS_RULE_PATTERN = Pattern.compile("([.#]?[a-zA-Z0-9_-]+)\\s*\\{([^}]*)\\}");

    private static final Map<String, Integer> NAMED_COLORS = new HashMap<>();
    static {
        NAMED_COLORS.put("black", Color.BLACK);
        NAMED_COLORS.put("white", Color.WHITE);
        NAMED_COLORS.put("red", Color.RED);
        NAMED_COLORS.put("green", 0xFF008000);
        NAMED_COLORS.put("lime", Color.GREEN);
        NAMED_COLORS.put("blue", Color.BLUE);
        NAMED_COLORS.put("yellow", Color.YELLOW);
        NAMED_COLORS.put("cyan", Color.CYAN);
        NAMED_COLORS.put("aqua", Color.CYAN);
        NAMED_COLORS.put("magenta", Color.MAGENTA);
        NAMED_COLORS.put("fuchsia", Color.MAGENTA);
        NAMED_COLORS.put("gray", Color.GRAY);
        NAMED_COLORS.put("grey", Color.GRAY);
        NAMED_COLORS.put("lightgray", Color.LTGRAY);
        NAMED_COLORS.put("lightgrey", Color.LTGRAY);
        NAMED_COLORS.put("darkgray", Color.DKGRAY);
        NAMED_COLORS.put("darkgrey", Color.DKGRAY);
        NAMED_COLORS.put("silver", 0xFFC0C0C0);
        NAMED_COLORS.put("maroon", 0xFF800000);
        NAMED_COLORS.put("navy", 0xFF000080);
        NAMED_COLORS.put("olive", 0xFF808000);
        NAMED_COLORS.put("purple", 0xFF800080);
        NAMED_COLORS.put("teal", 0xFF008080);
        NAMED_COLORS.put("orange", 0xFFFFA500);
        NAMED_COLORS.put("pink", 0xFFFFC0CB);
        NAMED_COLORS.put("gold", 0xFFFFD700);
        NAMED_COLORS.put("indigo", 0xFF4B0082);
        NAMED_COLORS.put("violet", 0xFFEE82EE);
        NAMED_COLORS.put("brown", 0xFFA52A2A);
        NAMED_COLORS.put("transparent", Color.TRANSPARENT);
    }

    private SvgThumbnailRenderer() {}

    private static class StyleState {
        Integer fillColor = Color.BLACK;
        boolean hasFill = true;
        Integer strokeColor = null;
        float strokeWidth = 1f;
        float fillOpacity = 1f;
        float strokeOpacity = 1f;
        float opacity = 1f;
        boolean evenOdd = false;

        StyleState copy() {
            StyleState s = new StyleState();
            s.fillColor = fillColor;
            s.hasFill = hasFill;
            s.strokeColor = strokeColor;
            s.strokeWidth = strokeWidth;
            s.fillOpacity = fillOpacity;
            s.strokeOpacity = strokeOpacity;
            s.opacity = opacity;
            s.evenOdd = evenOdd;
            return s;
        }
    }

    public static Bitmap renderFileThumbnail(File file, int targetSizePx) {
        if (file == null || !file.exists() || !file.isFile() || targetSizePx <= 0) return null;
        if (file.length() > MAX_SVG_BYTES * 2L) return null;
        try {
            boolean compressed = file.getName().toLowerCase(Locale.ROOT).endsWith(".svgz");
            byte[] bytes = readSvgBytes(file, compressed);
            if (bytes == null || bytes.length == 0) return null;
            return renderXmlToBitmap(new String(bytes, StandardCharsets.UTF_8), targetSizePx);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] readSvgBytes(File file, boolean compressed) {
        try (FileInputStream fis = new FileInputStream(file);
             InputStream in = compressed ? new GZIPInputStream(fis) : fis;
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            int total = 0;
            while ((r = in.read(buf)) != -1) {
                total += r;
                if (total > MAX_SVG_BYTES) return null;
                baos.write(buf, 0, r);
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Bitmap renderXmlToBitmap(String svgXml, int sizePx) {
        if (svgXml == null || svgXml.trim().isEmpty() || sizePx <= 0) return null;
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            parser.setInput(new StringReader(stripBomAndDoctype(svgXml)));

            float vbX = 0f, vbY = 0f, vbW = -1f, vbH = -1f;
            float docW = -1f, docH = -1f;
            boolean canvasPrepared = false;
            Bitmap bmp = null;
            Canvas canvas = null;

            Map<String, String> cssClassStyles = new HashMap<>();
            Deque<StyleState> styleStack = new ArrayDeque<>();
            styleStack.push(new StyleState());
            Deque<Boolean> savedMatrixStack = new ArrayDeque<>();
            int skipDepth = 0;
            boolean inStyleTag = false;
            StringBuilder styleText = new StringBuilder();
            int drawnShapes = 0;

            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = parser.getName() != null ? parser.getName().toLowerCase(Locale.ROOT) : "";
                    if (skipDepth > 0) {
                        skipDepth++;
                        event = parser.next();
                        continue;
                    }
                    if ("defs".equals(tag) || "clippath".equals(tag) || "mask".equals(tag)
                            || "pattern".equals(tag) || "lineargradient".equals(tag)
                            || "radialgradient".equals(tag) || "symbol".equals(tag)
                            || "metadata".equals(tag) || "title".equals(tag) || "desc".equals(tag)) {
                        skipDepth = 1;
                        event = parser.next();
                        continue;
                    }
                    if ("style".equals(tag)) {
                        inStyleTag = true;
                        styleText.setLength(0);
                        event = parser.next();
                        continue;
                    }

                    if ("svg".equals(tag) && !canvasPrepared) {
                        float[] vb = parseViewBox(parser.getAttributeValue(null, "viewBox"));
                        if (vb != null) {
                            vbX = vb[0];
                            vbY = vb[1];
                            vbW = vb[2];
                            vbH = vb[3];
                        }
                        docW = parseLength(parser.getAttributeValue(null, "width"), -1f);
                        docH = parseLength(parser.getAttributeValue(null, "height"), -1f);
                        if (vbW <= 0f || vbH <= 0f) {
                            vbX = 0f;
                            vbY = 0f;
                            vbW = docW > 0f ? docW : 100f;
                            vbH = docH > 0f ? docH : 100f;
                        }
                        bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
                        canvas = new Canvas(bmp);
                        float pad = sizePx * 0.08f;
                        float avail = sizePx - pad * 2f;
                        float scale = Math.min(avail / vbW, avail / vbH);
                        float dx = pad + (avail - vbW * scale) * 0.5f - vbX * scale;
                        float dy = pad + (avail - vbH * scale) * 0.5f - vbY * scale;
                        canvas.translate(dx, dy);
                        canvas.scale(scale, scale);
                        canvasPrepared = true;
                    }

                    StyleState cur = styleStack.peek().copy();
                    applyNodeAttributesToStyle(parser, cur, cssClassStyles);
                    styleStack.push(cur);

                    boolean pushedCanvas = false;
                    if (canvas != null) {
                        String transform = parser.getAttributeValue(null, "transform");
                        if (transform != null && !transform.trim().isEmpty()) {
                            canvas.save();
                            applyTransform(canvas, transform);
                            pushedCanvas = true;
                        }
                    }
                    savedMatrixStack.push(pushedCanvas);

                    if (canvas != null) {
                        Path shapePath = buildShapePath(tag, parser);
                        if (shapePath != null) {
                            drawPathWithStyle(canvas, paint, shapePath, cur);
                            drawnShapes++;
                        }
                    }
                } else if (event == XmlPullParser.TEXT) {
                    if (inStyleTag) {
                        styleText.append(parser.getText());
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String tag = parser.getName() != null ? parser.getName().toLowerCase(Locale.ROOT) : "";
                    if (skipDepth > 0) {
                        skipDepth--;
                        event = parser.next();
                        continue;
                    }
                    if ("style".equals(tag) && inStyleTag) {
                        inStyleTag = false;
                        parseCssRules(styleText.toString(), cssClassStyles);
                        event = parser.next();
                        continue;
                    }
                    if (styleStack.size() > 1) {
                        styleStack.pop();
                    }
                    if (!savedMatrixStack.isEmpty()) {
                        boolean pushed = savedMatrixStack.pop();
                        if (pushed && canvas != null) {
                            canvas.restore();
                        }
                    }
                }
                event = parser.next();
            }

            if (drawnShapes == 0 && bmp != null) {
                bmp.recycle();
                return null;
            }
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String stripBomAndDoctype(String xml) {
        String s = xml;
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') {
            s = s.substring(1);
        }
        return s.replaceAll("(?is)<!DOCTYPE[^>]*>", "");
    }

    private static void parseCssRules(String css, Map<String, String> out) {
        if (css == null || css.trim().isEmpty()) return;
        Matcher m = CSS_RULE_PATTERN.matcher(css);
        while (m.find()) {
            String sel = m.group(1);
            String body = m.group(2);
            if (sel != null && body != null) {
                out.put(sel.trim(), body.trim());
            }
        }
    }

    private static void applyNodeAttributesToStyle(XmlPullParser parser, StyleState st, Map<String, String> cssRules) {
        String cls = parser.getAttributeValue(null, "class");
        if (cls != null && !cssRules.isEmpty()) {
            for (String token : cls.trim().split("\\s+")) {
                String decl = cssRules.get("." + token);
                if (decl != null) {
                    applyInlineStyleString(decl, st);
                }
            }
        }
        applyAttrValue("fill", parser.getAttributeValue(null, "fill"), st);
        applyAttrValue("stroke", parser.getAttributeValue(null, "stroke"), st);
        applyAttrValue("stroke-width", parser.getAttributeValue(null, "stroke-width"), st);
        applyAttrValue("fill-opacity", parser.getAttributeValue(null, "fill-opacity"), st);
        applyAttrValue("stroke-opacity", parser.getAttributeValue(null, "stroke-opacity"), st);
        applyAttrValue("opacity", parser.getAttributeValue(null, "opacity"), st);
        applyAttrValue("fill-rule", parser.getAttributeValue(null, "fill-rule"), st);

        String inlineStyle = parser.getAttributeValue(null, "style");
        if (inlineStyle != null && !inlineStyle.trim().isEmpty()) {
            applyInlineStyleString(inlineStyle, st);
        }
    }

    private static void applyInlineStyleString(String style, StyleState st) {
        for (String decl : style.split(";")) {
            int colon = decl.indexOf(':');
            if (colon <= 0) continue;
            String k = decl.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String v = decl.substring(colon + 1).trim();
            applyAttrValue(k, v, st);
        }
    }

    private static void applyAttrValue(String key, String val, StyleState st) {
        if (val == null || val.trim().isEmpty()) return;
        String v = val.trim();
        switch (key) {
            case "fill":
                if ("none".equalsIgnoreCase(v) || "transparent".equalsIgnoreCase(v)) {
                    st.hasFill = false;
                } else {
                    Integer c = parseSvgColor(v);
                    if (c != null) {
                        st.fillColor = c;
                        st.hasFill = true;
                    }
                }
                break;
            case "stroke":
                if ("none".equalsIgnoreCase(v) || "transparent".equalsIgnoreCase(v)) {
                    st.strokeColor = null;
                } else {
                    Integer c = parseSvgColor(v);
                    if (c != null) st.strokeColor = c;
                }
                break;
            case "stroke-width":
                float sw = parseLength(v, -1f);
                if (sw >= 0f) st.strokeWidth = sw;
                break;
            case "fill-opacity":
                st.fillOpacity = clamp01(parseFloatSafe(v, st.fillOpacity));
                break;
            case "stroke-opacity":
                st.strokeOpacity = clamp01(parseFloatSafe(v, st.strokeOpacity));
                break;
            case "opacity":
                st.opacity = clamp01(parseFloatSafe(v, st.opacity));
                break;
            case "fill-rule":
                st.evenOdd = "evenodd".equalsIgnoreCase(v);
                break;
        }
    }

    private static Path buildShapePath(String tag, XmlPullParser p) {
        try {
            switch (tag) {
                case "path": {
                    String d = p.getAttributeValue(null, "d");
                    if (d == null || d.trim().isEmpty()) return null;
                    return PathParser.createPathFromPathData(d.trim());
                }
                case "rect": {
                    float x = parseLength(p.getAttributeValue(null, "x"), 0f);
                    float y = parseLength(p.getAttributeValue(null, "y"), 0f);
                    float w = parseLength(p.getAttributeValue(null, "width"), 0f);
                    float h = parseLength(p.getAttributeValue(null, "height"), 0f);
                    if (w <= 0f || h <= 0f) return null;
                    float rx = parseLength(p.getAttributeValue(null, "rx"), 0f);
                    float ry = parseLength(p.getAttributeValue(null, "ry"), 0f);
                    if (rx > 0f && ry == 0f) ry = rx;
                    if (ry > 0f && rx == 0f) rx = ry;
                    Path path = new Path();
                    RectF rect = new RectF(x, y, x + w, y + h);
                    if (rx > 0f || ry > 0f) path.addRoundRect(rect, rx, ry, Path.Direction.CW);
                    else path.addRect(rect, Path.Direction.CW);
                    return path;
                }
                case "circle": {
                    float cx = parseLength(p.getAttributeValue(null, "cx"), 0f);
                    float cy = parseLength(p.getAttributeValue(null, "cy"), 0f);
                    float r = parseLength(p.getAttributeValue(null, "r"), 0f);
                    if (r <= 0f) return null;
                    Path path = new Path();
                    path.addCircle(cx, cy, r, Path.Direction.CW);
                    return path;
                }
                case "ellipse": {
                    float cx = parseLength(p.getAttributeValue(null, "cx"), 0f);
                    float cy = parseLength(p.getAttributeValue(null, "cy"), 0f);
                    float rx = parseLength(p.getAttributeValue(null, "rx"), 0f);
                    float ry = parseLength(p.getAttributeValue(null, "ry"), 0f);
                    if (rx <= 0f || ry <= 0f) return null;
                    Path path = new Path();
                    path.addOval(new RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW);
                    return path;
                }
                case "line": {
                    float x1 = parseLength(p.getAttributeValue(null, "x1"), 0f);
                    float y1 = parseLength(p.getAttributeValue(null, "y1"), 0f);
                    float x2 = parseLength(p.getAttributeValue(null, "x2"), 0f);
                    float y2 = parseLength(p.getAttributeValue(null, "y2"), 0f);
                    Path path = new Path();
                    path.moveTo(x1, y1);
                    path.lineTo(x2, y2);
                    return path;
                }
                case "polyline":
                case "polygon": {
                    String pts = p.getAttributeValue(null, "points");
                    if (pts == null || pts.trim().isEmpty()) return null;
                    String[] nums = pts.trim().replace(",", " ").split("\\s+");
                    if (nums.length < 4) return null;
                    Path path = new Path();
                    path.moveTo(parseFloatSafe(nums[0], 0f), parseFloatSafe(nums[1], 0f));
                    for (int i = 2; i + 1 < nums.length; i += 2) {
                        path.lineTo(parseFloatSafe(nums[i], 0f), parseFloatSafe(nums[i + 1], 0f));
                    }
                    if ("polygon".equals(tag)) path.close();
                    return path;
                }
                default:
                    return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void drawPathWithStyle(Canvas canvas, Paint paint, Path path, StyleState st) {
        path.setFillType(st.evenOdd ? Path.FillType.EVEN_ODD : Path.FillType.WINDING);
        if (st.hasFill && st.fillColor != null) {
            int alpha = Math.round(Color.alpha(st.fillColor) * st.fillOpacity * st.opacity);
            if (alpha > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((st.fillColor & 0x00FFFFFF) | (alpha << 24));
                canvas.drawPath(path, paint);
            }
        }
        if (st.strokeColor != null && st.strokeWidth > 0f) {
            int alpha = Math.round(Color.alpha(st.strokeColor) * st.strokeOpacity * st.opacity);
            if (alpha > 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(st.strokeWidth);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setColor((st.strokeColor & 0x00FFFFFF) | (alpha << 24));
                canvas.drawPath(path, paint);
            }
        }
    }

    private static void applyTransform(Canvas canvas, String transform) {
        Matcher m = Pattern.compile("([a-zA-Z]+)\\s*\\(([^)]*)\\)").matcher(transform);
        Matrix mat = new Matrix();
        while (m.find()) {
            String fn = m.group(1).toLowerCase(Locale.ROOT);
            String argsStr = m.group(2).trim().replace(",", " ");
            String[] parts = argsStr.split("\\s+");
            if ("translate".equals(fn) && parts.length >= 1) {
                float tx = parseFloatSafe(parts[0], 0f);
                float ty = parts.length >= 2 ? parseFloatSafe(parts[1], 0f) : 0f;
                mat.preTranslate(tx, ty);
            } else if ("scale".equals(fn) && parts.length >= 1) {
                float sx = parseFloatSafe(parts[0], 1f);
                float sy = parts.length >= 2 ? parseFloatSafe(parts[1], sx) : sx;
                mat.preScale(sx, sy);
            } else if ("rotate".equals(fn) && parts.length >= 1) {
                float deg = parseFloatSafe(parts[0], 0f);
                if (parts.length >= 3) {
                    mat.preRotate(deg, parseFloatSafe(parts[1], 0f), parseFloatSafe(parts[2], 0f));
                } else {
                    mat.preRotate(deg);
                }
            } else if ("matrix".equals(fn) && parts.length >= 6) {
                float a = parseFloatSafe(parts[0], 1f);
                float b = parseFloatSafe(parts[1], 0f);
                float c = parseFloatSafe(parts[2], 0f);
                float d = parseFloatSafe(parts[3], 1f);
                float e = parseFloatSafe(parts[4], 0f);
                float f = parseFloatSafe(parts[5], 0f);
                Matrix sub = new Matrix();
                sub.setValues(new float[]{a, c, e, b, d, f, 0f, 0f, 1f});
                mat.preConcat(sub);
            }
        }
        canvas.concat(mat);
    }

    public static float[] parseViewBox(String vb) {
        if (vb == null || vb.trim().isEmpty()) return null;
        String[] parts = vb.trim().replace(",", " ").split("\\s+");
        if (parts.length < 4) return null;
        float x = parseFloatSafe(parts[0], 0f);
        float y = parseFloatSafe(parts[1], 0f);
        float w = parseFloatSafe(parts[2], 0f);
        float h = parseFloatSafe(parts[3], 0f);
        if (w <= 0f || h <= 0f) return null;
        return new float[]{x, y, w, h};
    }

    public static Integer parseSvgColor(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || "none".equals(s) || "currentcolor".equals(s) || s.startsWith("url(")) {
            return null;
        }
        Integer named = NAMED_COLORS.get(s);
        if (named != null) return named;
        if (s.startsWith("#")) {
            String hex = s.substring(1);
            try {
                if (hex.length() == 3) {
                    char r = hex.charAt(0), g = hex.charAt(1), b = hex.charAt(2);
                    hex = "" + r + r + g + g + b + b;
                } else if (hex.length() == 4) {
                    char r = hex.charAt(0), g = hex.charAt(1), b = hex.charAt(2), a = hex.charAt(3);
                    hex = "" + a + a + r + r + g + g + b + b;
                }
                return Color.parseColor("#" + hex);
            } catch (Throwable ignored) {
                return null;
            }
        }
        if (s.startsWith("rgb(") && s.endsWith(")")) {
            String[] p = s.substring(4, s.length() - 1).split(",");
            if (p.length >= 3) {
                int r = Math.max(0, Math.min(255, Math.round(parseFloatSafe(p[0], 0f))));
                int g = Math.max(0, Math.min(255, Math.round(parseFloatSafe(p[1], 0f))));
                int b = Math.max(0, Math.min(255, Math.round(parseFloatSafe(p[2], 0f))));
                return Color.rgb(r, g, b);
            }
        }
        return null;
    }

    private static float parseLength(String raw, float fallback) {
        if (raw == null) return fallback;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return fallback;
        if (s.endsWith("px") || s.endsWith("pt") || s.endsWith("dp")) {
            s = s.substring(0, s.length() - 2).trim();
        } else if (s.endsWith("%")) {
            return fallback;
        }
        return parseFloatSafe(s, fallback);
    }

    private static float parseFloatSafe(String raw, float fallback) {
        try {
            return Float.parseFloat(raw.trim());
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
