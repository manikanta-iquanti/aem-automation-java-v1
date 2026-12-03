package com.aem.bulkauthoring.updater;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Date text as it appears in the page JSON blueprints ({@code Wed Dec 02 2026 12:19:15 GMT+0530})
 * and as a JCR date for FileVault ({@code {Date}2026-12-02T12:19:15.000+05:30}).
 */
public final class JcrDates {

    private static final DateTimeFormatter JSON_FORMAT =
            DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'xx", Locale.ENGLISH);
    private static final DateTimeFormatter JCR_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ENGLISH);

    private JcrDates() {
    }

    public static String jsonNow() {
        return ZonedDateTime.now().format(JSON_FORMAT);
    }

    /** {@code {Date}...} for a blueprint date text, or null when it cannot be parsed. */
    public static String toJcrDate(String jsonDate) {
        if (jsonDate == null || jsonDate.isBlank()) {
            return null;
        }
        try {
            OffsetDateTime parsed = OffsetDateTime.parse(jsonDate.trim(), JSON_FORMAT);
            return "{Date}" + parsed.format(JCR_FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
