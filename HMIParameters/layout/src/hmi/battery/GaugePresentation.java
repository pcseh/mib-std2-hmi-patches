package hmi.battery;

import de.vw.mib.configuration.ConfigurationManager;
import de.vw.mib.graphics.Color;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.widgets.models.TextAreaModel;
import java.util.Arrays;
import java.util.WeakHashMap;

final class GaugePresentation {
    private static final WeakHashMap redPointers = new WeakHashMap();
    private static final WeakHashMap redValues = new WeakHashMap();
    private static int loggedFuel = Integer.MIN_VALUE;

    private GaugePresentation() {
    }

    private static int fuel() {
        ConfigurationManager configuration = ServiceManager.configurationManager;
        return configuration == null ? ConfigurationManager.FUELTYPE_NONE : configuration.getPrimaryFuelType();
    }

    static int maximum(int fuel) {
        return fuel == ConfigurationManager.FUELTYPE_DIESEL ? 6000 : 8000;
    }

    static int redline(int fuel) {
        return fuel == ConfigurationManager.FUELTYPE_DIESEL ? 5000 : 6000;
    }

    static void paintNeedle(InstrumentsModel instrument, int needle, Gauge gauge, int raw, long now) {
        if (gauge == Gauge.RPM) {
            int fuel = fuel();
            int max = maximum(fuel);
            int threshold = redline(fuel);
            if (loggedFuel != fuel) {
                loggedFuel = fuel;
                GaugeDecoration.log("RPM_SCALE primaryFuel=" + fuel + " max=" + max + " redline=" + threshold);
            }
            if (instrument.get_valueMax() != max) {
                instrument.set_scaleValues(new int[] {0, max});
                instrument.set_valueMax(max);
            }
            needle = Math.max(0, Math.min(max, raw));
        }
        if (gauge == Gauge.RPM || gauge == Gauge.BATTERY || gauge == Gauge.GEARBOX) {
            tintPointer(instrument, isRed(gauge, raw, now));
        }
        instrument.set_value(needle);
    }

    static boolean isRed(Gauge gauge, int raw, long now) {
        if (raw < 0) return false;
        if (gauge == Gauge.BATTERY) {
            int low = Gauge.RPM.reading(now) > 0 ? 1180 : 1150;
            return raw <= low || raw >= 1520;
        }
        if (gauge == Gauge.GEARBOX) return raw > 135;
        return gauge == Gauge.RPM && raw >= redline(fuel());
    }

    static String text(Gauge gauge, int raw, boolean fahrenheit, TextAreaModel label,
            boolean sport, long now) {
        if (gauge == Gauge.RPM || gauge == Gauge.BATTERY || gauge == Gauge.GEARBOX) {
            tintValue(label, isRed(gauge, raw, now));
        }
        if (sport) {
            String segments = SportStyle.sevenSegment(gauge, raw, fahrenheit, label);
            if (segments != null) return segments;
        }
        String number = gauge.text(raw, fahrenheit);
        if (gauge != Gauge.GEARBOX || raw < 0) return number;
        if (!sport) return number + "\u00b0";
        if (number.length() == 1) return "00" + number;
        if (number.length() == 2) return "0" + number;
        return number;
    }

    static void tintPointer(InstrumentsModel instrument, boolean red) {
        PointerStyle style = (PointerStyle) redPointers.get(instrument);
        Color[] current = instrument.get_pointerColors();
        if (red) {
            if (style != null && current == style.red) return;
            int count = current == null ? 1 : current.length;
            if (instrument.get_pointerImages() != null) count = Math.max(count, instrument.get_pointerImages().length);
            style = new PointerStyle(current, Math.max(count, instrument.get_pointerIdx() + 1));
            redPointers.put(instrument, style);
            instrument.set_pointerColors(style.red);
        } else if (style != null) {
            redPointers.remove(instrument);
            if (current == style.red) instrument.set_pointerColors(style.original);
        }
    }

    static void tintValue(TextAreaModel label, boolean red) {
        Color current = label.get_colorForeground();
        if (red) {
            if (current == Color.RED && redValues.containsKey(label)) return;
            redValues.put(label, current);
            label.set_colorForeground(Color.RED);
        } else if (redValues.containsKey(label)) {
            Color original = (Color) redValues.remove(label);
            if (current == Color.RED) label.set_colorForeground(original);
        }
    }

    private static final class PointerStyle {
        final Color[] original;
        final Color[] red;

        PointerStyle(Color[] original, int count) {
            this.original = original;
            red = new Color[count];
            Arrays.fill(red, Color.RED);
        }
    }
}
