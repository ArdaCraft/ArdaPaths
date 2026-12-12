package space.ajcool.ardapaths.core.integration;

import org.junit.jupiter.api.Test;
import space.ajcool.ardapaths.core.data.ShireReckoningCalendar;
import space.ajcool.ardapaths.core.data.TimeOfDay;
import space.ajcool.ardapaths.screens.widgets.TextValidationError;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for the DaylightChangerStruggle date formatter that displays Shire Reckoning dates.
 */
class ShireDateFormatTest {
    /**
     * UTC timezone used by deterministic formatter fixtures.
     */
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    /**
     * Date pattern used by upstream DaylightChangerStruggle builds (including 1.20.1).
     */
    private static final String UPSTREAM_PATTERN = "DD yyyy-MM-dd HH:mm:ss";

    /**
     * Date pattern used by the ArdaCraft DaylightChangerStruggle fork.
     */
    private static final String FORK_PATTERN = "dd LLLLLLLLLL 'T.A.' yyyy  HH:mm";

    /**
     * Verifies the upstream pattern shows 30 February with a 360-day day-of-year.
     *
     * @throws TextValidationError when the fixture date is invalid
     */
    @Test
    void upstreamPatternShowsThirtiethOfFebruary() throws TextValidationError {
        long ticks = ShireReckoningCalendar.parse("30/02/3006 12:00");

        assertEquals("60 3006-02-30 12:00:00", format(UPSTREAM_PATTERN, ticks));
    }

    /**
     * Verifies the ArdaCraft fork pattern shows full month names and quoted literals.
     *
     * @throws TextValidationError when the fixture date is invalid
     */
    @Test
    void forkPatternShowsMonthName() throws TextValidationError {
        long ticks = ShireReckoningCalendar.parse("30/02/3019 08:29");

        assertEquals("30 February T.A. 3019  08:29", format(FORK_PATTERN, ticks));
    }

    /**
     * Verifies seconds are derived from sub-minute ticks.
     *
     * @throws TextValidationError when the fixture date is invalid
     */
    @Test
    void rendersSecondsFromTicks() throws TextValidationError {
        long ticks = ShireReckoningCalendar.parse("17/02/3006 12:00") + 10L;

        assertEquals("47 3006-02-17 12:00:36", format(UPSTREAM_PATTERN, ticks));
    }

    /**
     * Verifies escaped quotes and short month names.
     *
     * @throws TextValidationError when the fixture date is invalid
     */
    @Test
    void handlesEscapedQuotesAndShortMonths() throws TextValidationError {
        long ticks = ShireReckoningCalendar.parse("05/11/3006 18:05");

        assertEquals("5 Nov '06 at 6:05 PM", format("d MMM ''yy 'at' h:mm a", ticks));
    }

    /**
     * Verifies unsupported pattern letters are delegated to the wrapped formatter with the provider date.
     *
     * @throws TextValidationError when the fixture date is invalid
     */
    @Test
    void delegatesUnknownLetters() throws TextValidationError {
        long ticks = ShireReckoningCalendar.parse("30/02/3006 12:00");
        SimpleDateFormat original = formatter("EEE dd");
        ShireDateFormat format = new ShireDateFormat(original, () -> ticks);

        assertEquals("Mon 30", format.format(monday()));
    }

    /**
     * Verifies the wrapped formatter is used before any Shire Reckoning time has been sent.
     */
    @Test
    void fallsBackToOriginalBeforeAnyTimeIsSent() {
        SimpleDateFormat original = formatter(UPSTREAM_PATTERN);
        ShireDateFormat format = new ShireDateFormat(original, () -> TimeOfDay.UNSET);

        assertEquals(original.format(monday()), format.format(monday()));
    }

    /**
     * Formats Shire Reckoning ticks through a wrapped formatter.
     *
     * @param pattern wrapped formatter pattern
     * @param ticks   Shire Reckoning ticks to display
     * @return formatted text
     */
    private static String format(String pattern, long ticks) {
        return new ShireDateFormat(formatter(pattern), () -> ticks).format(monday());
    }

    /**
     * Creates a deterministic DaylightChangerStruggle-style formatter.
     *
     * @param pattern formatter pattern
     * @return formatter in UTC with English symbols
     */
    private static SimpleDateFormat formatter(String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ENGLISH);
        format.setTimeZone(UTC);
        return format;
    }

    /**
     * Returns a provider date known to fall on a Monday.
     *
     * @return 1 January 2024, 00:00 UTC
     */
    private static Date monday() {
        GregorianCalendar calendar = new GregorianCalendar(UTC, Locale.ENGLISH);
        calendar.clear();
        calendar.set(2024, GregorianCalendar.JANUARY, 1);
        return calendar.getTime();
    }
}
