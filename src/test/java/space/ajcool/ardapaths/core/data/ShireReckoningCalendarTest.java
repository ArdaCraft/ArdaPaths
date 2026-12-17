package space.ajcool.ardapaths.core.data;

import org.junit.jupiter.api.Test;
import space.ajcool.ardapaths.screens.widgets.TextValidationError;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests for the simplified Shire Reckoning calendar and its Gregorian conversion helper.
 */
class ShireReckoningCalendarTest {
    /**
     * Verifies every month accepts its 29th and 30th days, including February.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void acceptsThirtiethOfFebruary() throws TextValidationError {
        assertEquals("29/02/3006 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.parse("29/02/3006 12:00")));
        assertEquals("30/02/3006 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.parse("30/02/3006 12:00")));
        assertEquals("30/12/3019 23:59", ShireReckoningCalendar.format(ShireReckoningCalendar.parse("30/12/3019 23:59")));
    }

    /**
     * Verifies dates outside thirty-day months and malformed values are rejected.
     */
    @Test
    void rejectsInvalidValues() {
        assertThrows(TextValidationError.class, () -> ShireReckoningCalendar.parse("31/01/3006 12:00"));
        assertThrows(TextValidationError.class, () -> ShireReckoningCalendar.parse("00/02/3006 12:00"));
        assertThrows(TextValidationError.class, () -> ShireReckoningCalendar.parse("01/13/3006 12:00"));
        assertThrows(TextValidationError.class, () -> ShireReckoningCalendar.parse("04/09/3006 24:00"));
        assertThrows(TextValidationError.class, () -> ShireReckoningCalendar.parse("12:00"));
    }

    /**
     * Verifies blank text means no time and formats back to blank.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void blankIsUnset() throws TextValidationError {
        assertEquals(TimeOfDay.UNSET, ShireReckoningCalendar.parse(" "));
        assertEquals("", ShireReckoningCalendar.format(TimeOfDay.UNSET));
    }

    /**
     * Verifies the epoch anchor and thirty-day month arithmetic.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void usesThirtyDayMonthsFromTheEpoch() throws TextValidationError {
        assertEquals(0L, ShireReckoningCalendar.parse("01/01/3006 06:00"));
        assertEquals((8L * 30L + 3L) * TimeOfDay.DAY_TICKS + 6_000L, ShireReckoningCalendar.parse("04/09/3006 12:00"));
        assertEquals(ShireReckoningCalendar.YEAR_TICKS, ShireReckoningCalendar.parse("01/01/3007 06:00"));
        assertEquals("30/12/3005 23:00", ShireReckoningCalendar.format(-7_000L));
    }

    /**
     * Verifies parse and format round-trip across every minute of a day, including the midnight date rollover.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void roundTripsEveryMinuteOfADay() throws TextValidationError {
        for (int minute = 0; minute < 1_440; minute++) {
            String text = String.format("30/02/3006 %02d:%02d", minute / 60, minute % 60);
            long ticks = ShireReckoningCalendar.parse(text);

            assertEquals(text, ShireReckoningCalendar.format(ticks));
            assertEquals(ticks, ShireReckoningCalendar.snap(ticks));
        }
    }

    /**
     * Verifies Gregorian dates convert to the same day, month, year and time.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void convertsGregorianToSameDate() throws TextValidationError {
        assertEquals("17/02/3006 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("17/02/3006 12:00"))));
        assertEquals("04/09/3006 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("04/09/3006 12:00"))));
        assertEquals("28/02/3020 05:45", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("28/02/3020 05:45"))));
        assertEquals("29/02/3020 06:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("29/02/3020 06:00"))));
        assertEquals("25/12/1989 18:30", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("25/12/1989 18:30"))));
    }

    /**
     * Verifies Gregorian 31st days clamp to the 30th while keeping their time, before and after dawn.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void clampsThirtyFirstToThirtieth() throws TextValidationError {
        assertEquals("30/01/3006 23:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("31/01/3006 23:00"))));
        assertEquals("30/01/3006 03:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("31/01/3006 03:00"))));
        assertEquals("30/12/3018 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("31/12/3018 12:00"))));
        assertEquals("01/02/3006 00:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.parse("01/02/3006 00:00"))));
    }

    /**
     * Verifies conversion keeps the exact tick within the day, not just the displayed minute.
     *
     * @throws TextValidationError when parsing unexpectedly fails
     */
    @Test
    void conversionKeepsSubMinuteTicks() throws TextValidationError {
        long gregorian = TimeOfDay.parse("17/02/3006 12:00") + 7L;
        long shire = ShireReckoningCalendar.parse("17/02/3006 12:00") + 7L;

        assertEquals(shire, ShireReckoningCalendar.fromGregorianTicks(gregorian));
    }

    /**
     * Verifies unset values pass through conversion and the effective time prefers Shire Reckoning.
     */
    @Test
    void effectivePrefersShireReckoning() {
        assertEquals(TimeOfDay.UNSET, ShireReckoningCalendar.fromGregorianTicks(TimeOfDay.UNSET));
        assertEquals(TimeOfDay.UNSET, ShireReckoningCalendar.effective(TimeOfDay.UNSET, TimeOfDay.UNSET));
        assertEquals(42L, ShireReckoningCalendar.effective(42L, 5_910_000L));
        assertEquals(ShireReckoningCalendar.fromGregorianTicks(5_910_000L), ShireReckoningCalendar.effective(TimeOfDay.UNSET, 5_910_000L));
    }

    /**
     * Verifies world time is placed on a Shire Reckoning baseline date.
     */
    @Test
    void fromDayTimeAnchorsWorldTimeOnBaselineDate() {
        assertEquals("04/09/3006 12:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromDayTime(ShireReckoningCalendar.DEFAULT_BASELINE_DATE, 6_000L)));
        assertEquals("30/02/3006 23:00", ShireReckoningCalendar.format(ShireReckoningCalendar.fromDayTime(new ShireReckoningCalendar.ShireDate(3006, 2, 30), -7_000L)));
    }

    /**
     * Verifies day-of-year and day-index helpers on the 360-day year.
     */
    @Test
    void dateHelpersUseThreeHundredSixtyDayYears() {
        ShireReckoningCalendar.ShireDate date = new ShireReckoningCalendar.ShireDate(3007, 2, 30);

        assertEquals(60, date.dayOfYear());
        assertEquals(360L + 59L, date.dayIndex());
        assertEquals(date, ShireReckoningCalendar.ShireDate.fromDayIndex(date.dayIndex()));
        assertEquals(new ShireReckoningCalendar.ShireDate(3005, 12, 30), ShireReckoningCalendar.ShireDate.fromDayIndex(-1L));
        assertThrows(IllegalArgumentException.class, () -> new ShireReckoningCalendar.ShireDate(3006, 2, 31));
    }
}
