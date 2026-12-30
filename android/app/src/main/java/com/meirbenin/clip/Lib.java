package com.meirbenin.clip;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure helpers, same rules as lib.js. Self-check: java Lib.java */
public final class Lib {
    // Tags are words that start with # after whitespace. URL fragments (page#x) and headings ("# Title") are not tags.
    static final Pattern TAG = Pattern.compile("(?:^|\\s)#([\\p{L}\\p{N}_/-]*\\p{L}[\\p{L}\\p{N}_/-]*)");
    static final Pattern URL = Pattern.compile("https?://\\S+");
    static final Pattern JUNK = Pattern.compile("utm_\\w+|si|fbclid|gclid|igshid|feature|pp");

    static List<String> parseTags(String text) {
        TreeSet<String> s = new TreeSet<>();
        Matcher m = TAG.matcher(text);
        while (m.find()) s.add(m.group(1));
        return new ArrayList<>(s);
    }

    static String extractUrl(String s) {
        Matcher m = URL.matcher(s == null ? "" : s);
        return m.find() ? m.group() : "";
    }

    static String cleanUrl(String u) {
        int h = u.indexOf("#:~:"); // Chrome "link to highlight"
        if (h >= 0) u = u.substring(0, h);
        int q = u.indexOf('?');
        if (q < 0) return u;
        String base = u.substring(0, q), rest = u.substring(q + 1), frag = "";
        int f = rest.indexOf('#');
        if (f >= 0) { frag = rest.substring(f); rest = rest.substring(0, f); }
        StringJoiner keep = new StringJoiner("&");
        for (String p : rest.split("&"))
            if (!p.isEmpty() && !JUNK.matcher(p.split("=", 2)[0]).matches()) keep.add(p);
        return base + (keep.length() > 0 ? "?" + keep : "") + frag;
    }

    static String cleanTitle(String t) {
        return t == null ? "" : t.replaceAll("^\\(\\d+\\)\\s*", "").replaceAll("\\s+-\\s+YouTube$", "").trim();
    }

    static boolean isYouTube(String u) {
        return u.matches("^https?://([\\w-]+\\.)?(youtube\\.com|youtu\\.be)/.*");
    }

    static String normTag(String t) {
        return t.trim().replaceAll("^#+", "").replaceAll("\\s+", "-");
    }

    /** "a, #b c, a" -> [a, b-c] */
    static List<String> splitTags(String s) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String p : s.split(",")) if (!normTag(p).isEmpty()) out.add(normTag(p));
        return new ArrayList<>(out);
    }

    static String formatLine(String date, String title, String url, String note, List<String> tags) {
        String t = (title == null || title.trim().isEmpty() ? url : title).replaceAll("[\\[\\]]", "").trim();
        String u = url.replace("(", "%28").replace(")", "%29").replace(" ", "%20");
        StringBuilder b = new StringBuilder("- " + date + " [" + t + "](" + u + ")");
        if (note != null && !note.trim().isEmpty()) b.append(" — ").append(note.trim());
        for (String x : tags) b.append(" #").append(x);
        return b.toString();
    }

    /** The date and time come from the file name: voice-2026-12-22-140533.m4a */
    static String voiceLine(String file, String title, List<String> tags) {
        String t = title.replaceAll("\\s+", " ").trim();
        StringBuilder b = new StringBuilder("- " + file.substring(6, 16) + " " + file.substring(17, 19) + ":" + file.substring(19, 21) + " ![[" + file + "]]");
        if (!t.isEmpty()) b.append(" — ").append(t);
        for (String x : tags) b.append(" #").append(x);
        return b.toString();
    }

    /** Recordings go to a Voice folder next to the notes file. */
    static String voiceFile(String notesPath, String file) {
        return notesPath.substring(0, notesPath.lastIndexOf('/') + 1) + "Voice/" + file;
    }

    static boolean hasLine(String text, String line) { return ("\n" + text + "\n").contains("\n" + line + "\n"); }

    static final Pattern OG = Pattern.compile("<meta[^>]+property=[\"']og:title[\"'][^>]*content=[\"']([^\"']*)|<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*property=[\"']og:title", Pattern.CASE_INSENSITIVE);
    static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    static String titleFromHtml(String html) {
        Matcher m = OG.matcher(html);
        String t = m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : null;
        if (t == null) { m = TITLE.matcher(html); t = m.find() ? m.group(1) : ""; }
        t = t.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
        Matcher n = Pattern.compile("&#(\\d+);").matcher(t);
        StringBuffer sb = new StringBuffer();
        while (n.find()) n.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(n.group(1))))));
        n.appendTail(sb);
        return sb.toString().replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }

    static final Pattern YT = Pattern.compile("(?:youtu\\.be/|[?&]v=|/shorts/|/live/)([\\w-]{11})");

    static String ytId(String u) {
        Matcher m = YT.matcher(u == null ? "" : u);
        return m.find() ? m.group(1) : "";
    }

    static String domain(String u) {
        Matcher m = Pattern.compile("^https?://([^/?#:]+)").matcher(u == null ? "" : u);
        return m.find() ? m.group(1).replaceFirst("^(www|m)\\.", "") : "";
    }

    static void eq(Object a, Object b) { if (!a.equals(b)) throw new AssertionError(a + " != " + b); }

    public static void main(String[] args) {
        eq(parseTags("# H\n- [A](https://x.com/p#frag) #ai #קריאה\n- [B](https://y.com) — n #ai #dev/js #2026"), Arrays.asList("ai", "dev/js", "קריאה"));
        eq(extractUrl("Cool https://youtu.be/abc?si=XYZ"), "https://youtu.be/abc?si=XYZ");
        eq(extractUrl(null), "");
        eq(cleanUrl("https://youtu.be/abc?si=XYZ&t=42"), "https://youtu.be/abc?t=42");
        eq(cleanUrl("https://a.com/?utm_source=x#top"), "https://a.com/#top");
        eq(cleanUrl("https://h.co/docs#:~:text=abc"), "https://h.co/docs");
        eq(cleanTitle("(3) Great Talk - YouTube"), "Great Talk");
        eq(isYouTube("https://m.youtube.com/watch?v=1") && isYouTube("https://youtu.be/1") && !isYouTube("https://notyoutube.com/"), true);
        eq(splitTags(" #read later, ai,, ai "), Arrays.asList("read-later", "ai"));
        eq(formatLine("2026-12-18", "A [b]", "https://w.org/x_(y)", "hi", Arrays.asList("ai", "dev")), "- 2026-12-18 [A b](https://w.org/x_%28y%29) — hi #ai #dev");
        eq(formatLine("d", "", "https://a.b", "", Arrays.asList()), "- d [https://a.b](https://a.b)");
        eq(voiceLine("voice-2026-12-22-140533.m4a", " An\nidea ", Arrays.asList("ai")), "- 2026-12-22 14:05 ![[voice-2026-12-22-140533.m4a]] — An idea #ai");
        eq(voiceLine("voice-2026-12-22-140533.m4a", "", Arrays.asList()), "- 2026-12-22 14:05 ![[voice-2026-12-22-140533.m4a]]");
        eq(voiceFile("Voice notes.md", "a.m4a"), "Voice/a.m4a");
        eq(voiceFile("vault/in/V.md", "a.m4a"), "vault/in/Voice/a.m4a");
        eq(hasLine("- a\n- b #x\n", "- b #x") && hasLine("- a", "- a") && !hasLine("- b #xy\n", "- b #x") && !hasLine("", "- a"), true);
        eq(titleFromHtml("<head><title>\n Tom &amp; Jerry &#8211; x </title>"), "Tom & Jerry – x");
        eq(titleFromHtml("<meta content=\"OG &quot;t&quot;\" property=\"og:title\"><title>no</title>"), "OG \"t\"");
        for (String u : new String[]{"https://youtu.be/dQw4w9WgXcQ?t=1", "https://m.youtube.com/watch?feature=x&v=dQw4w9WgXcQ", "https://youtube.com/shorts/dQw4w9WgXcQ"})
            eq(ytId(u), "dQw4w9WgXcQ");
        eq(ytId("https://youtube.com/@chan"), "");
        eq(domain("https://www.mako.co.il/x"), "mako.co.il");
        eq(domain("nope"), "");
        System.out.println("ok");
    }
}
