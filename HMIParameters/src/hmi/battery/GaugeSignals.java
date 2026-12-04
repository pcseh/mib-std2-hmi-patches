package hmi.battery;

import org.dsi.ifc.global.CarViewOption;

public final class GaugeSignals {
    private static final int[] values = new int[4];
    // Index 1 (gearbox oil) comes with the mid-frequency vehicle data: it arrives rarely and
    // changes slowly, so keep the last good value through gaps and short invalid periods.
    // Torque and RPM keep the original 5 s freshness and no grace.
    private static final Hold[] holds = {
        null,
        new Hold("GEARBOX", 30000, 3000),
        new Hold("TORQUE", 5000, 0),
        new Hold("RPM", 5000, 0),
    };

    private GaugeSignals() {
    }

    public static synchronized void update(int index, int value, int validity) {
        boolean ok = validity == 1 && value >= 0 && (index != 1 || value <= 180);
        if (ok)
            values[index] = value;
        holds[index].sample(ok, System.currentTimeMillis(), "value=" + value + " validity=" + validity);
    }

    public static synchronized void availability(int index, CarViewOption option, int validity) {
        boolean ok = validity == 1 && option != null && option.state == 2;
        holds[index].availability(ok, System.currentTimeMillis(),
            "state=" + (option == null ? "null" : String.valueOf(option.state)) + " validity=" + validity);
    }

    // DSI callbacks update the sample; the UI reads it on its timer thread.
    static synchronized int read(int index, long now) {
        return holds[index].fresh(now) ? values[index] : -1;
    }
}
