package com.jeps.common.util;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Context-aware HTML allowlist sanitizer preserving Japanese educational formatting
 * (<ruby>, <rt>, <rp>, basic rich text) while stripping scripts, unsafe tags, event handlers,
 * and dangerous URI schemes (javascript:, vbscript:, data:).
 */
@Component("htmlSanitizer")
public final class HtmlSanitizer {

    private static final Set<String> ALLOWED_TAGS = Set.of(
            "ruby", "rt", "rp", "rb", "rtc",
            "b", "strong", "i", "em", "u", "s", "del", "ins", "mark", "small", "sub", "sup",
            "br", "hr", "p", "div", "span", "ul", "ol", "li", "blockquote", "code", "pre",
            "h1", "h2", "h3", "h4", "h5", "h6",
            "table", "thead", "tbody", "tfoot", "tr", "th", "td",
            "a", "img"
    );

    private static final Set<String> VOID_TAGS = Set.of("br", "hr", "img");

    private static final Set<String> DISCARD_BODY_TAGS = Set.of(
            "script", "style", "iframe", "object", "embed", "applet",
            "svg", "math", "template", "noscript", "textarea", "title", "xmp"
    );

    private static final Set<String> GLOBAL_SAFE_ATTRS = Set.of("class", "lang", "dir");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);?");

    private HtmlSanitizer() {
    }

    public static String sanitize(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String current = input.replace("\0", "");
        for (int pass = 0; pass < 3; pass++) {
            String next = sanitizePass(current);
            if (next.equals(current)) {
                return next;
            }
            current = next;
        }
        return current;
    }

    public static String escapeJsonForHtmlScript(String json) {
        if (json == null || json.isEmpty()) {
            return json;
        }
        return json
                .replace("&", "\\u0026")
                .replace("<", "\\u003c")
                .replace(">", "\\u003e")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
    }

    private static String sanitizePass(String input) {
        StringBuilder out = new StringBuilder(input.length());
        int n = input.length();
        int i = 0;

        while (i < n) {
            int lt = input.indexOf('<', i);
            if (lt < 0) {
                out.append(input, i, n);
                break;
            }
            out.append(input, i, lt);

            // HTML comment <!-- ... -->
            if (input.startsWith("<!--", lt)) {
                int endComment = input.indexOf("-->", lt + 4);
                i = (endComment >= 0) ? endComment + 3 : n;
                continue;
            }

            // Plain '<' not starting a tag/declaration (e.g., "A < B" or trailing "<")
            if (lt + 1 >= n || (!isTagStartChar(input.charAt(lt + 1)) && input.charAt(lt + 1) != '/' && input.charAt(lt + 1) != '!')) {
                out.append("&lt;");
                i = lt + 1;
                continue;
            }

            int gt = findTagEnd(input, lt + 1);
            if (gt < 0) {
                out.append("&lt;");
                i = lt + 1;
                continue;
            }

            String rawInside = input.substring(lt + 1, gt).trim();
            i = gt + 1;

            if (rawInside.isEmpty() || rawInside.startsWith("!")) {
                continue;
            }

            boolean closing = rawInside.startsWith("/");
            String tagBody = closing ? rawInside.substring(1).trim() : rawInside;
            if (tagBody.endsWith("/") && !closing) {
                tagBody = tagBody.substring(0, tagBody.length() - 1).trim();
            }

            int splitIdx = findFirstWhitespace(tagBody);
            String tagName = (splitIdx < 0 ? tagBody : tagBody.substring(0, splitIdx)).toLowerCase(Locale.ROOT);
            String attrSegment = (splitIdx < 0) ? "" : tagBody.substring(splitIdx + 1);

            if (!closing && DISCARD_BODY_TAGS.contains(tagName)) {
                i = skipUntilClosingTag(input, i, tagName);
                continue;
            }
            if (!ALLOWED_TAGS.contains(tagName)) {
                continue;
            }
            if (closing) {
                if (!VOID_TAGS.contains(tagName)) {
                    out.append("</").append(tagName).append('>');
                }
                continue;
            }

            Map<String, String> cleanAttrs = filterAttributes(tagName, attrSegment);
            if ("img".equals(tagName) && !cleanAttrs.containsKey("src")) {
                continue;
            }

            out.append('<').append(tagName);
            for (Map.Entry<String, String> entry : cleanAttrs.entrySet()) {
                out.append(' ').append(entry.getKey()).append("=\"").append(escapeAttr(entry.getValue())).append('"');
            }
            out.append('>');
        }
        return out.toString();
    }

    private static boolean isTagStartChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static int findTagEnd(String s, int start) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int idx = start; idx < s.length(); idx++) {
            char ch = s.charAt(idx);
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (ch == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (ch == '>' && !inSingle && !inDouble) {
                return idx;
            }
        }
        return -1;
    }

    private static int findFirstWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int skipUntilClosingTag(String input, int from, String tagName) {
        String lower = input.toLowerCase(Locale.ROOT);
        String target = "</" + tagName;
        int pos = from;
        while (pos < lower.length()) {
            int idx = lower.indexOf(target, pos);
            if (idx < 0) {
                return input.length();
            }
            int end = idx + target.length();
            if (end >= lower.length()) {
                return input.length();
            }
            char next = lower.charAt(end);
            if (next == '>' || Character.isWhitespace(next)) {
                int closeGt = input.indexOf('>', end);
                return closeGt >= 0 ? closeGt + 1 : input.length();
            }
            pos = end;
        }
        return input.length();
    }

    private static Map<String, String> filterAttributes(String tagName, String attrSegment) {
        Map<String, String> attrs = new LinkedHashMap<>();
        if (attrSegment == null || attrSegment.isBlank()) {
            return attrs;
        }
        int idx = 0;
        int len = attrSegment.length();
        while (idx < len) {
            while (idx < len && (Character.isWhitespace(attrSegment.charAt(idx)) || attrSegment.charAt(idx) == '/')) {
                idx++;
            }
            if (idx >= len) {
                break;
            }
            int nameStart = idx;
            while (idx < len && !Character.isWhitespace(attrSegment.charAt(idx))
                    && attrSegment.charAt(idx) != '=' && attrSegment.charAt(idx) != '/') {
                idx++;
            }
            String attrName = attrSegment.substring(nameStart, idx).toLowerCase(Locale.ROOT);
            while (idx < len && Character.isWhitespace(attrSegment.charAt(idx))) {
                idx++;
            }
            String attrVal = "";
            if (idx < len && attrSegment.charAt(idx) == '=') {
                idx++;
                while (idx < len && Character.isWhitespace(attrSegment.charAt(idx))) {
                    idx++;
                }
                if (idx < len) {
                    char q = attrSegment.charAt(idx);
                    if (q == '"' || q == '\'') {
                        idx++;
                        int valStart = idx;
                        while (idx < len && attrSegment.charAt(idx) != q) {
                            idx++;
                        }
                        attrVal = attrSegment.substring(valStart, idx);
                        if (idx < len) {
                            idx++;
                        }
                    } else {
                        int valStart = idx;
                        while (idx < len && !Character.isWhitespace(attrSegment.charAt(idx))) {
                            idx++;
                        }
                        attrVal = attrSegment.substring(valStart, idx);
                    }
                }
            }

            if (attrName.isEmpty() || attrName.startsWith("on") || "style".equals(attrName)) {
                continue;
            }
            if (GLOBAL_SAFE_ATTRS.contains(attrName)) {
                attrs.put(attrName, attrVal);
            } else if ("a".equals(tagName) && "href".equals(attrName) && isSafeUrl(attrVal)) {
                attrs.put("href", attrVal.trim());
                attrs.put("rel", "noopener noreferrer");
            } else if ("a".equals(tagName) && "target".equals(attrName)
                    && ("_blank".equals(attrVal.trim()) || "_self".equals(attrVal.trim()))) {
                attrs.put("target", attrVal.trim());
            } else if ("img".equals(tagName)) {
                if ("src".equals(attrName) && isSafeUrl(attrVal)) {
                    attrs.put("src", attrVal.trim());
                } else if (("alt".equals(attrName) || "width".equals(attrName) || "height".equals(attrName))) {
                    attrs.put(attrName, attrVal);
                }
            } else if (("td".equals(tagName) || "th".equals(tagName))
                    && ("colspan".equals(attrName) || "rowspan".equals(attrName))
                    && attrVal.trim().matches("\\d{1,3}")) {
                attrs.put(attrName, attrVal.trim());
            }
        }
        return attrs;
    }

    public static boolean isSafeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return false;
        }
        String decoded = decodeNumericEntities(rawUrl);
        StringBuilder compact = new StringBuilder(decoded.length());
        for (int i = 0; i < decoded.length(); i++) {
            char c = decoded.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isISOControl(c)) {
                compact.append(c);
            }
        }
        String norm = compact.toString().toLowerCase(Locale.ROOT);
        if (norm.startsWith("//")) {
            return false;
        }
        return norm.startsWith("https://") || norm.startsWith("http://")
                || (norm.startsWith("/") && !norm.startsWith("/\\"));
    }

    private static String decodeNumericEntities(String s) {
        Matcher m = NUMERIC_ENTITY.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String tok = m.group(1);
            try {
                int code = tok.startsWith("x") || tok.startsWith("X")
                        ? Integer.parseInt(tok.substring(1), 16)
                        : Integer.parseInt(tok, 10);
                m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf((char) code)));
            } catch (NumberFormatException ignored) {
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String escapeAttr(String val) {
        return val
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
