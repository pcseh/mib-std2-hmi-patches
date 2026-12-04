package hmi.battery;
/** Thread-safe snapshot. No GUI work on DSI callback threads. */
public final class BatteryState {
    // Battery voltage comes with the mid-frequency vehicle data: keep the last good value
    // through gaps and short invalid periods (see Hold).
    private static final Hold hold = new Hold("BATTERY", 30000, 3000);
    private static float voltage;

    public static synchronized void value(float v, int validity, long now) {
        boolean ok = validity == 1 && !Float.isNaN(v) && !Float.isInfinite(v) && v >= 0 && v <= 30;
        if (ok)
            voltage = v;
        hold.sample(ok, now, "value=" + v + " validity=" + validity);
    }

    public static synchronized void availability(boolean enabled) {
        hold.availability(enabled, System.currentTimeMillis(), "");
    }

    public static synchronized int hundredths(long now) {
        return hold.fresh(now) ? Math.round(voltage * 100) : -1;
    }

    public static String text(int v) {
        if (v < 0)
            return "- - -";
        return String.valueOf(v / 100) + "." + (v % 100 < 10 ? "0" : "") + (v % 100);
    }

    private BatteryState() {
    }
}
