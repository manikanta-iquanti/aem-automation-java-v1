package com.aem.bulkauthoring.docadapt.content;

import java.util.regex.Pattern;

/** Estimated reading time label for an article, such as {@code "9 mins read"}. */
public final class ReadingTime {

    /** Average adult silent reading speed used for the estimate. */
    public static final int WORDS_PER_MINUTE = 200;

    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}'’\\-]*");

    private ReadingTime() {
    }

    /** Words in {@code text}; HTML tags are ignored and HTML entities count as separators. */
    public static int wordCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String plain = TAGS.matcher(text).replaceAll(" ").replaceAll("&[a-zA-Z#0-9]+;", " ");
        int count = 0;
        java.util.regex.Matcher m = WORD.matcher(plain);
        while (m.find()) {
            count++;
        }
        return count;
    }

    /** Whole minutes, rounded to the nearest, never below 1. */
    public static int minutes(int words) {
        return Math.max(1, Math.round(words / (float) WORDS_PER_MINUTE));
    }

    /** {@code "1 min read"} or {@code "N mins read"}. */
    public static String label(String text) {
        int minutes = minutes(wordCount(text));
        return minutes + (minutes == 1 ? " min read" : " mins read");
    }
}
