package com.modpro;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TimeUtil {

    private static final Pattern P = Pattern.compile("(\\d+)(sn|sa|dk|hf|ay|s|m|h|g|d|w|y)");

    private TimeUtil() {}

    /** "1d12sa30dk" gibi bir süreyi ms'ye çevirir. Geçersizse -1 döner. */
    public static long parse(String input) {
        if (input == null) return -1;
        String s = input.toLowerCase(Locale.ROOT).replace(" ", "");
        if (s.isEmpty()) return -1;
        Matcher m = P.matcher(s);
        long total = 0;
        int end = 0;
        try {
            while (m.find()) {
                if (m.start() != end) return -1;
                end = m.end();
                total += Long.parseLong(m.group(1)) * unit(m.group(2));
            }
        } catch (NumberFormatException e) {
            return -1;
        }
        return (end == s.length() && total > 0) ? total : -1;
    }

    private static long unit(String u) {
        return switch (u) {
            case "s", "sn" -> 1000L;
            case "m", "dk" -> 60_000L;
            case "h", "sa" -> 3_600_000L;
            case "d", "g" -> 86_400_000L;
            case "w", "hf" -> 7 * 86_400_000L;
            case "ay" -> 30 * 86_400_000L;
            case "y" -> 365 * 86_400_000L;
            default -> 0L;
        };
    }

    /** ms değerini "1 gün 2 saat" şeklinde yazar. */
    public static String format(long ms) {
        long s = ms / 1000;
        if (s <= 0) return "1 saniye";
        long d = s / 86400; s %= 86400;
        long h = s / 3600;  s %= 3600;
        long m = s / 60;    s %= 60;
        List<String> parts = new ArrayList<>();
        if (d > 0) parts.add(d + " gün");
        if (h > 0) parts.add(h + " saat");
        if (m > 0) parts.add(m + " dakika");
        if (s > 0 && d == 0 && h == 0) parts.add(s + " saniye");
        if (parts.size() > 3) parts = parts.subList(0, 3);
        return String.join(" ", parts);
    }
}
