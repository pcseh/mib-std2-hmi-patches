package hmi.battery;

/**
 * Seven-segment digits of the stock Sport values. The VW font draws them for private-use
 * characters; the firmware builds the strings in FixFormatBaseImpl.fmt*7Segment with the
 * constants of de.vw.mib.format.internal.MonospaceConstants: a fixed number of digits,
 * zero padded, CHAR_7SEGMENT_0 + digit, CHAR_7SEGMENT_POINT for the decimal point and
 * CHAR_7SEGMENT_HYPHEN for every digit while no value is known (-1). The skin puts the
 * same number of lit "8" characters behind the value in a dark colour.
 */
final class SevenSegment {
    static final char ZERO = '';
    static final char POINT = '';
    static final char HYPHEN = '';
    static final char EIGHT = (char) (ZERO + 8);

    private SevenSegment() {
    }

    /** Integer digits and decimals shown for the gauge. */
    static int[] layout(Gauge gauge) {
        if (gauge == Gauge.BATTERY) return new int[] {2, 2};
        if (gauge == Gauge.RPM) return new int[] {4, 0};
        return new int[] {3, 0};
    }

    // Advance widths in the unit's VWThesis_MIB_Regular.ttf (unitsPerEm 1000, read from the
    // font on a P0480T unit): digits, hyphen and "8" 541, point and colon 159.
    static final int DIGIT_ADVANCE = 541;
    static final int POINT_ADVANCE = 159;

    /** Width in pixels of the gauge's digits at a font size. */
    static int width(Gauge gauge, int size) {
        int[] layout = layout(gauge);
        int units = (layout[0] + layout[1]) * DIGIT_ADVANCE + (layout[1] > 0 ? POINT_ADVANCE : 0);
        return (units * size + 999) / 1000;
    }

    /** The stock size, or smaller if the gauge's digits would not fit the room. */
    static int fittingSize(Gauge gauge, int size, int room) {
        int width = width(gauge, size);
        if (room <= 0 || width <= room) return size;
        return Math.max(10, size * room / width);
    }

    /** The reading as the stock formatter would write it (raw < 0: no value). */
    static String text(Gauge gauge, int raw, boolean fahrenheit) {
        int shown = raw;
        if (raw >= 0 && gauge == Gauge.GEARBOX && fahrenheit) shown = Gauge.fahrenheit(raw);
        int[] layout = layout(gauge);
        return format(shown, layout[0], layout[1]);
    }

    static String format(int value, int integers, int decimals) {
        StringBuffer out = new StringBuffer();
        if (value < 0) {
            for (int i = 0; i < integers + decimals; i++) out.append(HYPHEN);
        } else {
            String digits = Integer.toString(value);
            for (int i = digits.length(); i < integers + decimals; i++) out.append(ZERO);
            for (int i = 0; i < digits.length(); i++) out.append((char) (ZERO + digits.charAt(i) - '0'));
        }
        if (decimals > 0) out.insert(out.length() - decimals, POINT);
        return out.toString();
    }

    /** The unlit background for a value: every digit place an "8", points stay points. */
    static String background(String value) {
        StringBuffer out = new StringBuffer(value.length());
        for (int i = 0; i < value.length(); i++) out.append(value.charAt(i) == POINT ? POINT : EIGHT);
        return out.toString();
    }

    /** True for a text made of seven-segment characters only, like the stock "888" background. */
    static boolean isSegments(String text) {
        if (text == null || text.length() == 0) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < ZERO || c > HYPHEN) return false;
        }
        return true;
    }
}
