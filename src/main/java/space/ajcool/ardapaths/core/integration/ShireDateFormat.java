package space.ajcool.ardapaths.core.integration;

import org.jetbrains.annotations.NotNull;
import space.ajcool.ardapaths.core.data.ShireReckoningCalendar;
import space.ajcool.ardapaths.core.data.TimeOfDay;

import java.io.Serial;
import java.text.DateFormatSymbols;
import java.text.FieldPosition;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Date formatter installed into DaylightChangerStruggle's {@code DaylightUtils.DATE_FORMAT} so its date readout shows
 * Shire Reckoning dates.
 *
 * <p>DaylightChangerStruggle builds a {@link java.util.Calendar}-based {@link Date} from its static time, which cannot
 * represent dates such as 30 February. This formatter keeps the wrapped formatter's pattern but renders the date and
 * clock fields from the Shire Reckoning ticks ArdaPaths last sent, so 30 February displays as such. Pattern letters it
 * does not understand are delegated to the wrapped formatter using DaylightChangerStruggle's own {@link Date}.</p>
 */
class ShireDateFormat extends SimpleDateFormat {
    /**
     * Serialization identifier for the formatter subclass.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Number of wall-clock seconds in one day.
     */
    private static final long DAY_SECONDS = 86_400L;

    /**
     * Wall-clock second of day represented by daytime tick zero (06:00).
     */
    private static final long DAWN_SECONDS = 6L * 3_600L;

    /**
     * Formatter that was installed by DaylightChangerStruggle before ArdaPaths wrapped it.
     */
    private final SimpleDateFormat original;

    /**
     * Supplies the Shire Reckoning ticks ArdaPaths last sent, or {@link TimeOfDay#UNSET} when none were sent.
     */
    private final transient LongSupplier shireTicksSupplier;

    /**
     * Pattern of the wrapped formatter split into literal text and date fields.
     */
    private final transient List<Token> tokens;

    /**
     * Whether the pattern prints seconds; without seconds the clock is rounded to the minute like the marker editor.
     */
    private final boolean showsSeconds;

    /**
     * Creates a formatter that renders the Shire Reckoning time last sent through {@link DaylightCycles}.
     *
     * @param original formatter currently installed by DaylightChangerStruggle
     */
    ShireDateFormat(SimpleDateFormat original) {
        this(original, DaylightCycles::lastShireTicks);
    }

    /**
     * Creates a formatter with an explicit Shire Reckoning tick source for tests.
     *
     * @param original           formatter currently installed by DaylightChangerStruggle
     * @param shireTicksSupplier source for the Shire Reckoning ticks to display
     */
    ShireDateFormat(SimpleDateFormat original, LongSupplier shireTicksSupplier) {
        super(original.toPattern(), original.getDateFormatSymbols());
        this.original = (SimpleDateFormat) original.clone();
        this.shireTicksSupplier = Objects.requireNonNull(shireTicksSupplier, "shireTicksSupplier");
        setTimeZone(original.getTimeZone());
        setLenient(original.isLenient());
        this.tokens = tokenize(original);
        this.showsSeconds = tokens.stream().anyMatch(token -> token instanceof FieldToken field && (field.letter() == 's' || field.letter() == 'S'));
    }

    @Override
    public StringBuffer format(@NotNull Date date, @NotNull StringBuffer toAppendTo, @NotNull FieldPosition pos) {
        long ticks = shireTicksSupplier.getAsLong();
        if (ticks == TimeOfDay.UNSET) {
            return original.format(date, toAppendTo, pos);
        }

        ShireDateTime dateTime = ShireDateTime.of(ticks, showsSeconds);
        for (Token token : tokens) {
            token.append(toAppendTo, dateTime, date, original.getDateFormatSymbols());
        }

        return toAppendTo;
    }

    /**
     * Splits a {@link SimpleDateFormat} pattern into literal text and field tokens.
     *
     * @param original formatter whose pattern should be split
     * @return ordered pattern tokens
     */
    static List<Token> tokenize(SimpleDateFormat original) {
        String pattern = original.toPattern();
        List<Token> tokens = new ArrayList<>();
        int index = 0;

        while (index < pattern.length()) {
            char current = pattern.charAt(index);

            if (current == '\'') {
                StringBuilder literal = new StringBuilder();
                int next = index + 1;
                if (next < pattern.length() && pattern.charAt(next) == '\'') {
                    tokens.add(new LiteralToken("'"));
                    index = next + 1;
                    continue;
                }

                while (next < pattern.length()) {
                    char quoted = pattern.charAt(next);
                    if (quoted == '\'') {
                        if (next + 1 < pattern.length() && pattern.charAt(next + 1) == '\'') {
                            literal.append('\'');
                            next += 2;
                            continue;
                        }
                        break;
                    }
                    literal.append(quoted);
                    next++;
                }

                tokens.add(new LiteralToken(literal.toString()));
                index = next + 1;
            } else if ((current >= 'a' && current <= 'z') || (current >= 'A' && current <= 'Z')) {
                int end = index;
                while (end < pattern.length() && pattern.charAt(end) == current) {
                    end++;
                }

                tokens.add(new FieldToken(current, end - index, delegateFor(original, current, end - index)));
                index = end;
            } else {
                tokens.add(new LiteralToken(String.valueOf(current)));
                index++;
            }
        }

        return tokens;
    }

    /**
     * Builds a single-field formatter for pattern letters this class does not render itself.
     *
     * @param original formatter supplying symbols, calendar and time zone
     * @param letter   pattern letter
     * @param count    number of repeated letters
     * @return delegate formatter, or null when the letter is rendered from Shire Reckoning fields
     */
    private static SimpleDateFormat delegateFor(SimpleDateFormat original, char letter, int count) {
        if (FieldToken.isShireField(letter)) {
            return null;
        }

        SimpleDateFormat delegate = new SimpleDateFormat(String.valueOf(letter).repeat(count), original.getDateFormatSymbols());
        delegate.setCalendar((Calendar) original.getCalendar().clone());
        delegate.setTimeZone(original.getTimeZone());
        delegate.setLenient(original.isLenient());
        return delegate;
    }

    /**
     * Left-pads a number with zeros to the requested width, as {@link SimpleDateFormat} does for numeric fields.
     *
     * @param value number to print
     * @param width minimum number of digits
     * @return padded number text
     */
    private static String pad(long value, int width) {
        String digits = Long.toString(Math.abs(value));
        String padded = digits.length() >= width ? digits : "0".repeat(width - digits.length()) + digits;
        return value < 0 ? "-" + padded : padded;
    }

    /**
     * One piece of a date pattern.
     */
    interface Token {
        /**
         * Appends this token's text for a date-time.
         *
         * @param out      destination buffer
         * @param dateTime Shire Reckoning date-time being displayed
         * @param date     DaylightChangerStruggle's own date, used for delegated fields
         * @param symbols  locale symbols of the wrapped formatter
         */
        void append(StringBuffer out, ShireDateTime dateTime, Date date, DateFormatSymbols symbols);
    }

    /**
     * Literal pattern text, including unquoted punctuation and quoted text.
     *
     * @param text text copied verbatim
     */
    record LiteralToken(String text) implements Token {
        @Override
        public void append(StringBuffer out, ShireDateTime dateTime, Date date, DateFormatSymbols symbols) {
            out.append(text);
        }
    }

    /**
     * A run of one repeated pattern letter.
     *
     * @param letter   pattern letter
     * @param count    number of repeated letters
     * @param delegate formatter for letters not rendered from Shire Reckoning fields, otherwise null
     */
    record FieldToken(char letter, int count, SimpleDateFormat delegate) implements Token {
        /**
         * Checks whether a pattern letter is rendered from Shire Reckoning fields.
         *
         * @param letter pattern letter
         * @return true for year, month, day, day-of-year and clock letters
         */
        static boolean isShireField(char letter) {
            return switch (letter) {
                case 'y', 'Y', 'M', 'L', 'd', 'D', 'H', 'k', 'K', 'h', 'm', 's', 'S', 'a' -> true;
                default -> false;
            };
        }

        @Override
        public void append(StringBuffer out, ShireDateTime dateTime, Date date, DateFormatSymbols symbols) {
            ShireReckoningCalendar.ShireDate shireDate = dateTime.date();
            int hour = dateTime.hour();

            switch (letter) {
                case 'y', 'Y' -> out.append(count == 2 ? pad(Math.floorMod(shireDate.year(), 100), 2) : pad(shireDate.year(), count));
                case 'M', 'L' -> {
                    if (count >= 4) {
                        out.append(symbols.getMonths()[shireDate.month() - 1]);
                    } else if (count == 3) {
                        out.append(symbols.getShortMonths()[shireDate.month() - 1]);
                    } else {
                        out.append(pad(shireDate.month(), count));
                    }
                }
                case 'd' -> out.append(pad(shireDate.day(), count));
                case 'D' -> out.append(pad(shireDate.dayOfYear(), count));
                case 'H' -> out.append(pad(hour, count));
                case 'k' -> out.append(pad(hour == 0 ? 24 : hour, count));
                case 'K' -> out.append(pad(hour % 12, count));
                case 'h' -> out.append(pad(hour % 12 == 0 ? 12 : hour % 12, count));
                case 'm' -> out.append(pad(dateTime.minute(), count));
                case 's' -> out.append(pad(dateTime.second(), count));
                case 'S' -> out.append(pad(0, count));
                case 'a' -> out.append(symbols.getAmPmStrings()[hour < 12 ? 0 : 1]);
                default -> out.append(delegate.format(date));
            }
        }
    }

    /**
     * Shire Reckoning date and clock fields, down to the second, for one displayed instant.
     *
     * @param date   Shire Reckoning date
     * @param hour   clock hour
     * @param minute clock minute
     * @param second clock second
     */
    record ShireDateTime(ShireReckoningCalendar.ShireDate date, int hour, int minute, int second) {
        /**
         * Decomposes Shire Reckoning ticks into date and clock fields.
         *
         * @param ticks       absolute Shire Reckoning ticks
         * @param withSeconds whether to keep second precision; otherwise the clock is rounded to the minute exactly as
         *                    {@link ShireReckoningCalendar#format(long)} does, so the readout matches the marker editor
         * @return displayed date-time
         */
        static ShireDateTime of(long ticks, boolean withSeconds) {
            if (!withSeconds) {
                ShireReckoningCalendar.DateTimeParts parts = ShireReckoningCalendar.parts(ticks);
                return new ShireDateTime(parts.date(), parts.hours(), parts.minutes(), 0);
            }

            long clockSeconds = Math.round(ticks * (double) DAY_SECONDS / TimeOfDay.DAY_TICKS) + DAWN_SECONDS;
            long day = Math.floorDiv(clockSeconds, DAY_SECONDS);
            int secondOfDay = (int) Math.floorMod(clockSeconds, DAY_SECONDS);
            return new ShireDateTime(
                    ShireReckoningCalendar.ShireDate.fromDayIndex(day),
                    secondOfDay / 3_600,
                    (secondOfDay / 60) % 60,
                    secondOfDay % 60
            );
        }
    }
}
