package space.ajcool.ardapaths.core.data;

import net.minecraft.network.chat.Component;
import space.ajcool.ardapaths.screens.widgets.TextValidationError;

import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Simplified Shire Reckoning calendar used for marker date-times: twelve months of thirty days each, 360 days a year.
 *
 * <p><strong>Shire Reckoning is the default marker time.</strong> Markers store it under the
 * {@code shire_reckoning_time_of_day} NBT key. The Gregorian calendar ({@link TimeOfDay}, NBT key {@code time_of_day})
 * is still supported, but only as a legacy fallback: when a marker has no Shire Reckoning time, its Gregorian time is
 * converted with {@link #fromGregorianTicks(long)}.</p>
 *
 * <p>Ticks share {@link TimeOfDay}'s anchor and clock mapping: tick zero is 01/01/3006 06:00, one day is
 * {@link TimeOfDay#DAY_TICKS} ticks, and the calendar date rolls over at midnight.</p>
 */
public final class ShireReckoningCalendar {
    /**
     * Number of days in every Shire Reckoning month.
     */
    public static final int DAYS_PER_MONTH = 30;

    /**
     * Number of months in a Shire Reckoning year.
     */
    public static final int MONTHS_PER_YEAR = 12;

    /**
     * Number of days in a Shire Reckoning year.
     */
    public static final int DAYS_PER_YEAR = DAYS_PER_MONTH * MONTHS_PER_YEAR;

    /**
     * Number of ticks in a Shire Reckoning year. A multiple of the eight-day moon cycle.
     */
    public static final long YEAR_TICKS = (long) DAYS_PER_YEAR * TimeOfDay.DAY_TICKS;

    /**
     * Year represented by absolute tick zero.
     */
    public static final int EPOCH_YEAR = 3006;

    /**
     * Default date used when anchoring the current world time before a marker sets an explicit date-time.
     */
    public static final ShireDate DEFAULT_BASELINE_DATE = new ShireDate(3006, 9, 4);

    /**
     * Full date-time input pattern in DD/MM/YYYY HH:MM format.
     */
    private static final Pattern TIME_PATTERN = Pattern.compile("^(\\d{1,2})/(\\d{1,2})/(\\d{1,4}) ([01]\\d|2[0-3]):([0-5]\\d)$");

    /**
     * Prevents construction of this utility class.
     */
    private ShireReckoningCalendar() {
    }

    /**
     * Parses user-entered Shire Reckoning date-time text into absolute ticks.
     *
     * @param text the date-time text in DD/MM/YYYY HH:MM format, or blank for unset
     * @return absolute ticks, or {@link TimeOfDay#UNSET} when blank
     * @throws TextValidationError when the text is not a valid Shire Reckoning date-time
     */
    public static long parse(String text) throws TextValidationError {
        if (text == null || text.isBlank()) {
            return TimeOfDay.UNSET;
        }

        Matcher matcher = TIME_PATTERN.matcher(text);
        if (!matcher.matches()) {
            throw invalid();
        }

        int day = Integer.parseInt(matcher.group(1));
        int month = Integer.parseInt(matcher.group(2));
        int year = Integer.parseInt(matcher.group(3));
        int hours = Integer.parseInt(matcher.group(4));
        int minutes = Integer.parseInt(matcher.group(5));

        if (!ShireDate.isValid(month, day)) {
            throw invalid();
        }

        return toTicks(new ShireDate(year, month, day), hours, minutes);
    }

    /**
     * Formats absolute Shire Reckoning ticks as user-editable date-time text.
     *
     * @param ticks absolute ticks, or {@link TimeOfDay#UNSET} when unset
     * @return DD/MM/YYYY HH:MM date-time text, or an empty string when unset
     */
    public static String format(long ticks) {
        if (ticks == TimeOfDay.UNSET) {
            return "";
        }

        DateTimeParts parts = parts(ticks);
        return String.format("%02d/%02d/%04d %02d:%02d", parts.date().day(), parts.date().month(), parts.date().year(), parts.hours(), parts.minutes());
    }

    /**
     * Snaps absolute ticks onto the minute grid used by {@link #format} and {@link #parse}.
     *
     * @param ticks absolute ticks, or {@link TimeOfDay#UNSET}
     * @return the canonical tick value for the displayed date-time, or {@link TimeOfDay#UNSET}
     */
    public static long snap(long ticks) {
        return TimeOfDay.snap(ticks);
    }

    /**
     * Returns the Shire Reckoning date represented by absolute ticks.
     *
     * @param ticks absolute ticks
     * @return calendar date containing the supplied ticks
     */
    public static ShireDate date(long ticks) {
        return parts(ticks).date();
    }

    /**
     * Decomposes absolute ticks into Shire Reckoning date and clock time.
     *
     * <p>The calendar date rolls over at midnight, while Minecraft's own day index rolls over at dawn, so the date is
     * derived from wall-clock minutes rather than from the tick day index.</p>
     *
     * @param ticks absolute ticks to decompose
     * @return date and clock-time parts represented by the ticks
     */
    public static DateTimeParts parts(long ticks) {
        long clockMinutes = TimeOfDay.toClockMinutes(ticks);
        long day = Math.floorDiv(clockMinutes, TimeOfDay.DAY_MINUTES);
        int minuteOfDay = (int) Math.floorMod(clockMinutes, (long) TimeOfDay.DAY_MINUTES);

        return new DateTimeParts(ShireDate.fromDayIndex(day), minuteOfDay / 60, minuteOfDay % 60);
    }

    /**
     * Places a world's day-relative time on a chosen Shire Reckoning date.
     *
     * @param date         calendar date to assign to the world time
     * @param worldDayTime world time whose time-of-day should be preserved
     * @return absolute ticks on the supplied date
     */
    public static long fromDayTime(ShireDate date, long worldDayTime) {
        return (date.dayIndex() * TimeOfDay.DAY_TICKS) + Math.floorMod(worldDayTime, TimeOfDay.DAY_TICKS);
    }

    /**
     * Converts legacy Gregorian ticks into Shire Reckoning ticks showing the same day, month, year and time.
     *
     * <p>17 February in Gregorian becomes 17 February in Shire Reckoning. Gregorian 31st days have no Shire Reckoning
     * counterpart and are clamped to the 30th of the same month, keeping their time of day. The exact tick within the
     * day is preserved.</p>
     *
     * @param gregorianTicks absolute ticks on the legacy Gregorian timeline, or {@link TimeOfDay#UNSET}
     * @return absolute Shire Reckoning ticks, or {@link TimeOfDay#UNSET} when the input is unset
     */
    public static long fromGregorianTicks(long gregorianTicks) {
        if (gregorianTicks == TimeOfDay.UNSET) {
            return TimeOfDay.UNSET;
        }

        long clockMinutes = TimeOfDay.toClockMinutes(gregorianTicks);
        long gregorianDayIndex = Math.floorDiv(clockMinutes, TimeOfDay.DAY_MINUTES);
        LocalDate gregorianDate = TimeOfDay.EPOCH.plusDays(gregorianDayIndex);
        ShireDate shireDate = new ShireDate(
                gregorianDate.getYear(),
                gregorianDate.getMonthValue(),
                Math.min(gregorianDate.getDayOfMonth(), DAYS_PER_MONTH)
        );

        return gregorianTicks + ((shireDate.dayIndex() - gregorianDayIndex) * TimeOfDay.DAY_TICKS);
    }

    /**
     * Resolves the time a marker should use: its Shire Reckoning time when set, otherwise its converted Gregorian time.
     *
     * @param shireTicks     Shire Reckoning ticks, or {@link TimeOfDay#UNSET}
     * @param gregorianTicks legacy Gregorian ticks, or {@link TimeOfDay#UNSET}
     * @return effective Shire Reckoning ticks, or {@link TimeOfDay#UNSET} when neither is set
     */
    public static long effective(long shireTicks, long gregorianTicks) {
        if (shireTicks != TimeOfDay.UNSET) {
            return shireTicks;
        }

        return fromGregorianTicks(gregorianTicks);
    }

    /**
     * Converts a Shire Reckoning date and clock time into absolute ticks.
     *
     * @param date    Shire Reckoning date
     * @param hours   hour of day
     * @param minutes minute of hour
     * @return absolute ticks for the supplied date and clock time
     */
    public static long toTicks(ShireDate date, int hours, int minutes) {
        return TimeOfDay.fromClockMinutes((date.dayIndex() * TimeOfDay.DAY_MINUTES) + (hours * 60L) + minutes);
    }

    /**
     * Builds the localized validation error for invalid date-time text.
     *
     * @return validation error shown under the input
     */
    private static TextValidationError invalid() {
        return new TextValidationError(Component.translatable("ardapaths.generic.validation.error.time").getString());
    }

    /**
     * A Shire Reckoning calendar date.
     *
     * @param year  calendar year
     * @param month month of year, 1 to {@link #MONTHS_PER_YEAR}
     * @param day   day of month, 1 to {@link #DAYS_PER_MONTH}
     */
    public record ShireDate(int year, int month, int day) {
        /**
         * Validates the month and day ranges.
         *
         * @param year  calendar year
         * @param month month of year
         * @param day   day of month
         */
        public ShireDate {
            if (!isValid(month, day)) {
                throw new IllegalArgumentException("Invalid Shire Reckoning date " + day + "/" + month + "/" + year);
            }
        }

        /**
         * Checks whether a month and day form a valid Shire Reckoning date.
         *
         * @param month month of year
         * @param day   day of month
         * @return true when both fields are in range
         */
        @SuppressWarnings("BooleanMethodIsAlwaysInverted")
        public static boolean isValid(int month, int day) {
            return month >= 1 && month <= MONTHS_PER_YEAR && day >= 1 && day <= DAYS_PER_MONTH;
        }

        /**
         * Resolves the date at a day index counted from 01/01/3006.
         *
         * @param dayIndex days since the epoch date, possibly negative
         * @return Shire Reckoning date at the index
         */
        public static ShireDate fromDayIndex(long dayIndex) {
            long yearOffset = Math.floorDiv(dayIndex, DAYS_PER_YEAR);
            int dayOfYear = (int) Math.floorMod(dayIndex, (long) DAYS_PER_YEAR);
            return new ShireDate(
                    Math.toIntExact(EPOCH_YEAR + yearOffset),
                    (dayOfYear / DAYS_PER_MONTH) + 1,
                    (dayOfYear % DAYS_PER_MONTH) + 1
            );
        }

        /**
         * Returns the number of days between 01/01/3006 and this date.
         *
         * @return day index, negative before the epoch year
         */
        public long dayIndex() {
            return ((long) (year - EPOCH_YEAR) * DAYS_PER_YEAR) + ((long) (month - 1) * DAYS_PER_MONTH) + (day - 1);
        }

        /**
         * Returns this date's position within its year.
         *
         * @return day of year, 1 to {@link #DAYS_PER_YEAR}
         */
        public int dayOfYear() {
            return ((month - 1) * DAYS_PER_MONTH) + day;
        }
    }

    /**
     * Shire Reckoning date and clock fields decoded from absolute ticks.
     *
     * @param date    calendar date
     * @param hours   clock hour
     * @param minutes clock minute
     */
    public record DateTimeParts(ShireDate date, int hours, int minutes) {
    }
}
