package hmi.battery;

import hmi.patches.log.PatchLogger;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Vector;

/**
 * Gauge diagnostics. Each line goes to slog like every patch log and also to a small RAM file
 * that survives until the next reboot, because slog is a ring buffer that other services overwrite
 * within minutes. The toolbox script copies the file to the SD card. A daemon thread does the file
 * work, so callers on DSI and UI threads only queue the line.
 */
final class GaugeLog implements Runnable {
    static final String FILE = "/dev/shmem/hmiparameters-gauges.log";
    private static final int MAX_LINES = 600;
    private static final Vector pending = new Vector();
    private static int queued;
    private static boolean started;

    private GaugeLog() {
    }

    static void info(String message) {
        PatchLogger.PARAMETERS.info(message);
        queue(message);
    }

    static void warn(String message) {
        PatchLogger.PARAMETERS.warn(message);
        queue("WARN " + message);
    }

    static void error(String message) {
        PatchLogger.PARAMETERS.error(message);
        queue("ERROR " + message);
    }

    private static void queue(String message) {
        synchronized (pending) {
            if (queued >= MAX_LINES)
                return;
            if (!started) {
                try {
                    Thread writer = new Thread(new GaugeLog(), "HMIParameters gauge log");
                    writer.setDaemon(true);
                    writer.start();
                } catch (Throwable e) {
                    queued = MAX_LINES;
                    return;
                }
                started = true;
            }
            queued++;
            pending.addElement(System.currentTimeMillis() + " " + message
                + (queued == MAX_LINES ? " (file limit reached)" : "") + "\n");
            pending.notifyAll();
        }
    }

    public void run() {
        try {
            for (;;) {
                Object[] batch;
                synchronized (pending) {
                    while (pending.isEmpty())
                        pending.wait();
                    batch = pending.toArray();
                    pending.removeAllElements();
                }
                FileOutputStream out = null;
                try {
                    out = new FileOutputStream(FILE, true);
                    for (int i = 0; i < batch.length; i++)
                        out.write(((String) batch[i]).getBytes());
                } catch (IOException e) {
                    PatchLogger.PARAMETERS.warn("GAUGES LOG_FILE_FAILED " + e);
                    synchronized (pending) {
                        queued = MAX_LINES;
                        pending.removeAllElements();
                    }
                    return;
                } finally {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            }
        } catch (InterruptedException e) {
            // Daemon thread; ends with the VM.
        } catch (RuntimeException e) {
            PatchLogger.PARAMETERS.warn("GAUGES LOG_FILE_FAILED " + e);
        }
    }
}
