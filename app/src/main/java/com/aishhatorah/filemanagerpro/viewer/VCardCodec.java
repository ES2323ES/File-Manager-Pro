package com.aishhatorah.filemanagerpro.viewer;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * מפענח וכותב טהור (Java) של קבצי גיבוי אנשי קשר בפורמט vCard (.vcf / .vcard),
 * כולל תמיכה מלאה בגרסאות 2.1 / 3.0 / 4.0, פענוח QUOTED-PRINTABLE לעברית,
 * שורות מתקפלות (folded lines) ושמירת שדות נוספים (כגון PHOTO, UID, BDAY) בעריכה ושמירה.
 */
public final class VCardCodec {

    private VCardCodec() {
    }

    public static final class LabeledValue {
        public String label;
        public String value;
        public String rawTypeParam;

        public LabeledValue(String label, String value, String rawTypeParam) {
            this.label = label == null ? "" : label;
            this.value = value == null ? "" : value;
            this.rawTypeParam = rawTypeParam == null ? "" : rawTypeParam;
        }
    }

    public static final class VCardContact {
        public String version = "3.0";
        public String fullName = "";
        public String familyName = "";
        public String givenName = "";
        public String middleName = "";
        public String organization = "";
        public String jobTitle = "";
        public String address = "";
        public String note = "";
        public boolean hasPhoto = false;
        public final List<LabeledValue> phones = new ArrayList<>();
        public final List<LabeledValue> emails = new ArrayList<>();
        public final List<String> preservedExtraLines = new ArrayList<>();

        public String getDisplayName() {
            if (fullName != null && !fullName.trim().isEmpty()) {
                return fullName.trim();
            }
            String combined = joinNonEmpty(" ", givenName, middleName, familyName);
            if (!combined.isEmpty()) {
                return combined;
            }
            if (!phones.isEmpty() && !phones.get(0).value.trim().isEmpty()) {
                return phones.get(0).value.trim();
            }
            if (!emails.isEmpty() && !emails.get(0).value.trim().isEmpty()) {
                return emails.get(0).value.trim();
            }
            if (!organization.trim().isEmpty()) {
                return organization.trim();
            }
            return "איש קשר ללא שם";
        }

        public String getInitials() {
            String name = getDisplayName().trim();
            if (name.isEmpty()) return "?";
            String[] parts = name.split("\\s+");
            if (parts.length >= 2) {
                char c1 = firstLetterOrDigit(parts[0]);
                char c2 = firstLetterOrDigit(parts[parts.length - 1]);
                if (c1 != 0 && c2 != 0) {
                    return String.valueOf(c1) + c2;
                }
            }
            char c = firstLetterOrDigit(name);
            return c != 0 ? String.valueOf(c) : "?";
        }

        private static char firstLetterOrDigit(String s) {
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (Character.isLetterOrDigit(ch)) {
                    return Character.toUpperCase(ch);
                }
            }
            return 0;
        }
    }

    public static List<VCardContact> parse(String content) {
        List<VCardContact> result = new ArrayList<>();
        if (content == null || content.isEmpty()) return result;

        String clean = content;
        if (clean.charAt(0) == '\uFEFF') {
            clean = clean.substring(1);
        }

        List<String> lines = unfoldVCardLines(clean);
        VCardContact current = null;

        for (String line : lines) {
            if (line.isEmpty()) continue;
            String upper = line.toUpperCase(Locale.ROOT);
            if ("BEGIN:VCARD".equals(upper)) {
                current = new VCardContact();
                continue;
            }
            if ("END:VCARD".equals(upper)) {
                if (current != null) {
                    finalizeParsedContact(current);
                    result.add(current);
                    current = null;
                }
                continue;
            }
            if (current == null) continue;

            int colonIdx = findUnquotedColon(line);
            if (colonIdx <= 0) continue;

            String header = line.substring(0, colonIdx);
            String rawValue = line.substring(colonIdx + 1);

            String[] headerParts = header.split(";");
            String propName = stripGroupPrefix(headerParts[0]).toUpperCase(Locale.ROOT).trim();

            boolean isQuotedPrintable = false;
            String charsetName = "UTF-8";
            List<String> typeTokens = new ArrayList<>();

            for (int i = 1; i < headerParts.length; i++) {
                String param = headerParts[i].trim();
                if (param.isEmpty()) continue;
                String pUp = param.toUpperCase(Locale.ROOT);
                if (pUp.equals("QUOTED-PRINTABLE") || pUp.equals("ENCODING=QUOTED-PRINTABLE")) {
                    isQuotedPrintable = true;
                } else if (pUp.startsWith("CHARSET=")) {
                    charsetName = param.substring("CHARSET=".length()).replace("\"", "").trim();
                } else if (pUp.startsWith("TYPE=")) {
                    String tVal = param.substring("TYPE=".length()).replace("\"", "");
                    for (String t : tVal.split(",")) {
                        if (!t.trim().isEmpty()) typeTokens.add(t.trim().toUpperCase(Locale.ROOT));
                    }
                } else if (!pUp.contains("=")) {
                    typeTokens.add(pUp);
                }
            }

            if ("VERSION".equals(propName)) {
                current.version = rawValue.trim();
                continue;
            }
            if ("PHOTO".equals(propName)) {
                current.hasPhoto = true;
                current.preservedExtraLines.add(line);
                continue;
            }

            switch (propName) {
                case "FN":
                    current.fullName = decodePropertyValue(rawValue, isQuotedPrintable, charsetName).trim();
                    break;
                case "N": {
                    List<String> nameComps = splitEscapedSemicolons(rawValue);
                    current.familyName = nameComps.size() > 0 ? decodePropertyValue(nameComps.get(0), isQuotedPrintable, charsetName).trim() : "";
                    current.givenName = nameComps.size() > 1 ? decodePropertyValue(nameComps.get(1), isQuotedPrintable, charsetName).trim() : "";
                    current.middleName = nameComps.size() > 2 ? decodePropertyValue(nameComps.get(2), isQuotedPrintable, charsetName).trim() : "";
                    break;
                }
                case "TEL": {
                    String tel = decodePropertyValue(rawValue, isQuotedPrintable, charsetName).trim();
                    if (!tel.isEmpty()) {
                        String rawType = joinTypeTokens(typeTokens, "CELL");
                        current.phones.add(new LabeledValue(mapPhoneTypeToHebrew(typeTokens), tel, rawType));
                    }
                    break;
                }
                case "EMAIL": {
                    String mail = decodePropertyValue(rawValue, isQuotedPrintable, charsetName).trim();
                    if (!mail.isEmpty()) {
                        String rawType = joinTypeTokens(typeTokens, "HOME");
                        current.emails.add(new LabeledValue(mapEmailTypeToHebrew(typeTokens), mail, rawType));
                    }
                    break;
                }
                case "ORG": {
                    List<String> orgParts = splitEscapedSemicolons(rawValue);
                    StringBuilder orgSb = new StringBuilder();
                    for (String p : orgParts) {
                        String dec = decodePropertyValue(p, isQuotedPrintable, charsetName).trim();
                        if (!dec.isEmpty()) {
                            if (orgSb.length() > 0) orgSb.append(" • ");
                            orgSb.append(dec);
                        }
                    }
                    current.organization = orgSb.toString();
                    break;
                }
                case "TITLE":
                case "ROLE":
                    if (current.jobTitle.isEmpty()) {
                        current.jobTitle = decodePropertyValue(rawValue, isQuotedPrintable, charsetName).trim();
                    }
                    break;
                case "ADR": {
                    List<String> adrParts = splitEscapedSemicolons(rawValue);
                    StringBuilder adrSb = new StringBuilder();
                    for (String p : adrParts) {
                        String dec = decodePropertyValue(p, isQuotedPrintable, charsetName).trim();
                        if (!dec.isEmpty()) {
                            if (adrSb.length() > 0) adrSb.append(", ");
                            adrSb.append(dec);
                        }
                    }
                    if (current.address.isEmpty()) {
                        current.address = adrSb.toString();
                    }
                    break;
                }
                case "NOTE":
                    current.note = decodePropertyValue(rawValue, isQuotedPrintable, charsetName).trim();
                    break;
                default:
                    current.preservedExtraLines.add(line);
                    break;
            }
        }

        if (current != null) {
            finalizeParsedContact(current);
            result.add(current);
        }

        return result;
    }

    public static String serialize(List<VCardContact> contacts) {
        if (contacts == null || contacts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < contacts.size(); i++) {
            VCardContact c = contacts.get(i);
            if (c == null) continue;
            if (sb.length() > 0) sb.append("\r\n");
            sb.append("BEGIN:VCARD\r\n");
            sb.append("VERSION:3.0\r\n");

            String fn = c.getDisplayName();
            String family = c.familyName != null ? c.familyName.trim() : "";
            String given = c.givenName != null ? c.givenName.trim() : "";
            String middle = c.middleName != null ? c.middleName.trim() : "";
            if (family.isEmpty() && given.isEmpty() && !fn.isEmpty()) {
                given = fn;
            }
            sb.append("N:")
                    .append(escapeValue(family)).append(';')
                    .append(escapeValue(given)).append(';')
                    .append(escapeValue(middle)).append(";;\r\n");
            sb.append("FN:").append(escapeValue(fn)).append("\r\n");

            if (c.organization != null && !c.organization.trim().isEmpty()) {
                sb.append("ORG:").append(escapeValue(c.organization.trim())).append("\r\n");
            }
            if (c.jobTitle != null && !c.jobTitle.trim().isEmpty()) {
                sb.append("TITLE:").append(escapeValue(c.jobTitle.trim())).append("\r\n");
            }
            for (LabeledValue p : c.phones) {
                if (p == null || p.value == null || p.value.trim().isEmpty()) continue;
                String rawType = (p.rawTypeParam != null && !p.rawTypeParam.trim().isEmpty())
                        ? p.rawTypeParam.trim()
                        : hebrewLabelToPhoneType(p.label);
                sb.append("TEL;TYPE=").append(rawType).append(':').append(p.value.trim()).append("\r\n");
            }
            for (LabeledValue e : c.emails) {
                if (e == null || e.value == null || e.value.trim().isEmpty()) continue;
                String rawType = (e.rawTypeParam != null && !e.rawTypeParam.trim().isEmpty())
                        ? e.rawTypeParam.trim()
                        : hebrewLabelToEmailType(e.label);
                sb.append("EMAIL;TYPE=").append(rawType).append(':').append(e.value.trim()).append("\r\n");
            }
            if (c.address != null && !c.address.trim().isEmpty()) {
                sb.append("ADR;TYPE=HOME:;;").append(escapeValue(c.address.trim())).append(";;;;\r\n");
            }
            if (c.note != null && !c.note.trim().isEmpty()) {
                sb.append("NOTE:").append(escapeValue(c.note.trim())).append("\r\n");
            }
            for (String extra : c.preservedExtraLines) {
                if (extra != null && !extra.trim().isEmpty()) {
                    sb.append(extra.trim()).append("\r\n");
                }
            }
            sb.append("END:VCARD\r\n");
        }
        return sb.toString();
    }

    private static List<String> unfoldVCardLines(String content) {
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = normalized.split("\n", -1);
        List<String> unfolded = new ArrayList<>();
        boolean inQuotedPrintableSoftWrap = false;

        for (String rawLine : rawLines) {
            if (inQuotedPrintableSoftWrap && !unfolded.isEmpty()) {
                String prev = unfolded.get(unfolded.size() - 1);
                String combined = prev.substring(0, prev.length() - 1) + rawLine;
                unfolded.set(unfolded.size() - 1, combined);
                inQuotedPrintableSoftWrap = combined.endsWith("=");
                continue;
            }

            if ((rawLine.startsWith(" ") || rawLine.startsWith("\t")) && !unfolded.isEmpty()) {
                String prev = unfolded.get(unfolded.size() - 1);
                String merged = prev + rawLine.substring(1);
                unfolded.set(unfolded.size() - 1, merged);
                continue;
            }

            unfolded.add(rawLine);
            int colon = findUnquotedColon(rawLine);
            if (colon > 0) {
                String hdr = rawLine.substring(0, colon).toUpperCase(Locale.ROOT);
                inQuotedPrintableSoftWrap = hdr.contains("QUOTED-PRINTABLE") && rawLine.endsWith("=");
            } else {
                inQuotedPrintableSoftWrap = false;
            }
        }
        return unfolded;
    }

    private static int findUnquotedColon(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ':' && !inQuotes) {
                return i;
            }
        }
        return -1;
    }

    private static String stripGroupPrefix(String prop) {
        int dot = prop.lastIndexOf('.');
        return dot >= 0 && dot < prop.length() - 1 ? prop.substring(dot + 1) : prop;
    }

    private static List<String> splitEscapedSemicolons(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                cur.append(c).append(raw.charAt(i + 1));
                i++;
            } else if (c == ';') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    private static String decodePropertyValue(String raw, boolean isQuotedPrintable, String charsetName) {
        if (raw == null) return "";
        String str = raw;
        if (isQuotedPrintable) {
            str = decodeQuotedPrintable(str, charsetName);
        }
        return unescapeValue(str);
    }

    static String decodeQuotedPrintable(String input, String charsetName) {
        if (input == null || input.isEmpty()) return "";
        Charset cs;
        try {
            cs = Charset.forName(charsetName != null && !charsetName.isEmpty() ? charsetName : "UTF-8");
        } catch (Throwable ignored) {
            cs = StandardCharsets.UTF_8;
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int len = input.length();
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (c == '=') {
                if (i + 2 < len) {
                    int hi = Character.digit(input.charAt(i + 1), 16);
                    int lo = Character.digit(input.charAt(i + 2), 16);
                    if (hi >= 0 && lo >= 0) {
                        bos.write((hi << 4) | lo);
                        i += 2;
                        continue;
                    }
                }
                if (i == len - 1) {
                    continue;
                }
            }
            byte[] chBytes = String.valueOf(c).getBytes(cs);
            bos.write(chBytes, 0, chBytes.length);
        }
        return new String(bos.toByteArray(), cs);
    }

    private static String unescapeValue(String val) {
        if (val == null || val.indexOf('\\') < 0) return val == null ? "" : val;
        StringBuilder sb = new StringBuilder(val.length());
        for (int i = 0; i < val.length(); i++) {
            char c = val.charAt(i);
            if (c == '\\' && i + 1 < val.length()) {
                char next = val.charAt(i + 1);
                if (next == 'n' || next == 'N') {
                    sb.append('\n');
                    i++;
                    continue;
                }
                if (next == ',' || next == ';' || next == '\\' || next == ':') {
                    sb.append(next);
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String escapeValue(String val) {
        if (val == null || val.isEmpty()) return "";
        return val.replace("\\", "\\\\")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "")
                .replace(";", "\\;")
                .replace(",", "\\,");
    }

    private static void finalizeParsedContact(VCardContact c) {
        if (c.fullName.isEmpty()) {
            String combined = joinNonEmpty(" ", c.givenName, c.middleName, c.familyName);
            if (!combined.isEmpty()) {
                c.fullName = combined;
            }
        }
    }

    private static String joinNonEmpty(String sep, String... items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (s != null && !s.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(sep);
                sb.append(s.trim());
            }
        }
        return sb.toString();
    }

    private static String joinTypeTokens(List<String> tokens, String fallback) {
        if (tokens == null || tokens.isEmpty()) return fallback;
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            if ("VOICE".equals(t) || "PREF".equals(t) || "INTERNET".equals(t)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        return sb.length() > 0 ? sb.toString() : fallback;
    }

    public static String mapPhoneTypeToHebrew(List<String> tokens) {
        if (tokens != null) {
            for (String t : tokens) {
                if ("CELL".equals(t) || "MOBILE".equals(t) || "IPHONE".equals(t)) return "נייד";
                if ("WORK".equals(t)) return "עבודה";
                if ("HOME".equals(t)) return "בית";
                if ("FAX".equals(t)) return "פקס";
                if ("MAIN".equals(t)) return "ראשי";
            }
        }
        return "טלפון";
    }

    public static String mapEmailTypeToHebrew(List<String> tokens) {
        if (tokens != null) {
            for (String t : tokens) {
                if ("WORK".equals(t)) return "עבודה";
                if ("HOME".equals(t) || "PERSONAL".equals(t)) return "אישי";
            }
        }
        return "דוא״ל";
    }

    public static String hebrewLabelToPhoneType(String label) {
        if ("עבודה".equals(label)) return "WORK";
        if ("בית".equals(label)) return "HOME";
        if ("פקס".equals(label)) return "FAX";
        if ("אחר".equals(label) || "טלפון".equals(label)) return "VOICE";
        return "CELL";
    }

    public static String hebrewLabelToEmailType(String label) {
        if ("עבודה".equals(label)) return "WORK";
        return "HOME";
    }
}
