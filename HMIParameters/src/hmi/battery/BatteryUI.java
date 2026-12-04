package hmi.battery;

import de.vw.mib.view.internal.*;
import de.vw.mib.widgets.*;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.interfaces.*;
import de.vw.mib.widgets.list.ListItemTransfer;
import de.vw.mib.widgets.event.OutEventListener;
import de.vw.mib.widgets.internal.ServiceManager;
import java.util.*;
import java.io.*;

/** Explicit lifecycle integration in AbstractViewHandler; scoped to the Sport and Offroad displays. */
public final class BatteryUI implements Runnable {
    private static final Hashtable sessions = new Hashtable();
    private static final Properties choices = new Properties();
    private static final File CHOICES_FILE = new File(System.getProperty(
        "hmi.parameters.selection.path", "/tsd/var/hmi-battery.selection"));
    private static final File CHOICES_TEMP = new File(CHOICES_FILE.getPath() + ".tmp");
    private static final File CHOICES_BACKUP = new File(CHOICES_FILE.getPath() + ".bak");
    private static boolean choicesLoaded;
    private static long choicesSaveAt;
    final AbstractViewHandler owner;
    final boolean sport;
    private final boolean driveModeOffroad;
    private final Gauge[] gauges;
    private final String template;
    private final Vector slots = new Vector();
    private de.vw.mib.timer.Timer timer;
    private boolean active;
    private boolean fallbackScaleReported;
    private final int[] signalState = new int[4];
    private BatteryUI(AbstractViewHandler h, boolean sport, boolean driveModeOffroad) {
        owner = h;
        this.sport = sport;
        this.driveModeOffroad = driveModeOffroad;
        gauges = sport ? Gauge.SPORT : Gauge.OFFROAD;
        template = sport ? "ListItem_Power" : "ListItem_OilTemp";
    }

    public static void install(AbstractViewHandler h) {
        boolean sport = "CAR_SPORT_DISPLAY".equals(h.getName());
        boolean driveModeOffroad = isDriveModeOffroad(h.getName(), h.getClass().getName());
        boolean offroad = (h.getName() != null && h.getName().startsWith("CAR_MAIN_OFFROAD"))
            || h.getClass().getName().endsWith(".Cmop");
        if ((!sport && !offroad && !driveModeOffroad) || sessions.containsKey(h))
            return;
        BatteryUI s = new BatteryUI(h, sport, driveModeOffroad);
        try {
            s.scan(h.getView());
            if (s.slots.size() != 3)
                throw new IllegalStateException("expected 3 tube lists, found " + s.slots.size());
            loadChoices();
            sessions.put(h, s);
            for (int i = 0; i < s.slots.size(); i++)
                ((Slot) s.slots.elementAt(i)).install();
            GaugeLog.info("GAUGES INSTALLED " + s.gauges.length + " items per tube; view=" + h.getName());
        } catch (Throwable e) {
            GaugeLog.error("GAUGES INSTALL_FAILED view=" + h.getName() + " " + e);
            s.rollback();
            sessions.remove(h);
        }
    }

    static boolean isDriveModeOffroad(String viewName, String handlerName) {
        return "PO_MISC_FPA_SKODA_OFFROAD".equals(viewName) || handlerName.endsWith(".Pmfso");
    }

    private void scan(WidgetModel w) {
        if (w instanceof FlowList) {
            FlowList flow = (FlowList) w;
            boolean namedTube = w.get_name() != null && w.get_name().indexOf("Tube") >= 0;
            if (driveModeOffroad || namedTube) {
                ListItemModel source = findTemplate(flow);
                if (source != null)
                    slots.addElement(new Slot(flow, source, slots.size()));
                else if (!driveModeOffroad)
                    throw new IllegalStateException("unexpected tube structure: " + flow.get_name());
            }
        }
        if (w instanceof ContainerModel) {
            WidgetModel[] c = ((ContainerModel) w).getChildren();
            if (c != null)
                for (int i = 0; i < c.length; i++)
                    scan(c[i]);
        }
    }

    private ListItemModel findTemplate(FlowList flow) {
        if (flow.getWidgetCloneFactory() == null || flow.getChildren() == null)
            return null;
        int count = 0;
        ListItemModel preferred = null;
        ListItemModel fallback = null;
        WidgetModel[] c = flow.getChildren();
        for (int i = 0; i < c.length; i++) {
            if (c[i] instanceof ListItemModel) {
                count++;
                ListItemModel item = (ListItemModel) c[i];
                if (template.equals(item.get_name()))
                    preferred = item;
                else if (driveModeOffroad && fallback == null && isInstrumentTemplate(item))
                    fallback = item;
            }
        }
        // The popup uses the same stock instrument IDs, but its skin can name the widgets differently.
        if (!driveModeOffroad && count != 5)
            return null;
        return preferred != null ? preferred : fallback;
    }

    private static boolean isInstrumentTemplate(ListItemModel item) {
        Object data = item.getCloneData();
        if (!(data instanceof CloneData))
            return false;
        WidgetModel[] widgets = ((CloneData) data).widgets;
        boolean instrument = false;
        boolean value = false;
        for (int i = 1; i < widgets.length; i++) {
            if (widgets[i] instanceof InstrumentsModel)
                instrument = true;
            if (widgets[i] instanceof TextAreaModel && isValueLabel(widgets[i]))
                value = true;
        }
        return instrument && value;
    }

    private static boolean isValueLabel(WidgetModel widget) {
        String name = widget.get_name();
        return "TextLabel_Value".equals(name) || "TextArea_Value".equals(name);
    }

    public static void activate(AbstractViewHandler h) {
        BatteryUI s = (BatteryUI) sessions.get(h);
        if (s == null)
            return;
        try {
            s.active = true;
            for (int i = 0; i < s.slots.size(); i++)
                ((Slot) s.slots.elementAt(i)).activate();
            s.run();
            if (!s.active)
                return;
            s.timer = ServiceManager.timerManager.createTimer(
                "HMI Battery UI", 250, true, s, ServiceManager.eventDispatcher);
            s.timer.start();
            GaugeLog.info("GAUGES ACTIVE UI timer");
        } catch (Throwable e) {
            GaugeLog.error("GAUGES ACTIVATE_FAILED " + e);
            s.stop();
        }
    }

    public static void deactivate(AbstractViewHandler h) {
        BatteryUI s = (BatteryUI) sessions.get(h);
        if (s != null) {
            s.stop();
            saveChoices(true);
        }
    }

    // FlowList applies this to absolute index writes from the stock view and layout.
    // User scrolling uses the target selection and updates offroadChoice through its event.
    public static int offroadSelection(FlowList flow, int requested) {
        WidgetCloneFactory factory = flow.getWidgetCloneFactory();
        if (requested < 0 || !(factory instanceof Slot))
            return requested;
        Slot slot = (Slot) factory;
        if (!slot.listening || slot.offroadChoice == null)
            return requested;
        int saved = slot.findChoice(slot.offroadChoice);
        return saved >= 0 ? saved : requested;
    }

    public static void dispose(AbstractViewHandler h) {
        BatteryUI s = (BatteryUI) sessions.remove(h);
        if (s == null)
            return;
        s.stop();
        saveChoices(true);
        for (int i = 0; i < s.slots.size(); i++)
            try {
                ((Slot) s.slots.elementAt(i)).dispose(true);
            } catch (Throwable e) {
                GaugeLog.error("GAUGES DISPOSE_FAILED " + e);
            }
        GaugeLog.info("GAUGES DISPOSED");
    }

    private void stop() {
        active = false;
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        for (int i = 0; i < slots.size(); i++)
            ((Slot) slots.elementAt(i)).deactivate();
    }

    private void rollback() {
        stop();
        for (int i = slots.size() - 1; i >= 0; i--)
            try {
                ((Slot) slots.elementAt(i)).dispose(false);
            } catch (Throwable e) {
                GaugeLog.error("GAUGES ROLLBACK_FAILED " + e);
            }
    }

    public void run() {
        if (!active)
            return;
        try {
            long now = System.currentTimeMillis();
            reportSignals(now);
            for (int i = 0; i < slots.size(); i++)
                ((Slot) slots.elementAt(i)).refresh(now);
            saveChoices(false);
        } catch (Throwable e) {
            GaugeLog.error("GAUGES UPDATE_FAILED view=" + owner.getName() + " " + e);
            stop();
        }
    }

    private static synchronized void loadChoices() {
        if (choicesLoaded)
            return;
        choicesLoaded = true;
        try {
            File file = CHOICES_FILE.exists() ? CHOICES_FILE : CHOICES_BACKUP;
            FileInputStream in = new FileInputStream(file);
            try {
                choices.load(in);
            } finally {
                in.close();
            }
        } catch (FileNotFoundException absent) {
        } catch (Exception e) {
            GaugeLog.warn("GAUGES CHOICES_READ_FAILED " + e);
        }
    }

    private static synchronized boolean rememberChoice(String key, String name) {
        if (name.equals(choices.getProperty(key)))
            return false;
        choices.setProperty(key, name);
        choicesSaveAt = System.currentTimeMillis() + 500;
        return true;
    }

    private static synchronized void saveChoices(boolean force) {
        if (choicesSaveAt == 0 || (!force && System.currentTimeMillis() < choicesSaveAt))
            return;
        try {
            FileOutputStream out = new FileOutputStream(CHOICES_TEMP);
            try {
                choices.store(out, "HMI Parameters: instrument names per tube");
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!CHOICES_TEMP.renameTo(CHOICES_FILE)) {
                // Some JVMs require the rename destination to be absent.
                if (!CHOICES_FILE.exists() || (CHOICES_BACKUP.exists() && !CHOICES_BACKUP.delete())
                        || !CHOICES_FILE.renameTo(CHOICES_BACKUP))
                    throw new IOException("cannot replace " + CHOICES_FILE);
                if (!CHOICES_TEMP.renameTo(CHOICES_FILE)) {
                    CHOICES_BACKUP.renameTo(CHOICES_FILE);
                    throw new IOException("cannot publish " + CHOICES_FILE);
                }
            }
            if (CHOICES_BACKUP.exists())
                CHOICES_BACKUP.delete();
            choicesSaveAt = 0;
            hmi.diag.Probe.debugEvent("GAUGES CHOICES_SAVED");
        } catch (Exception e) {
            choicesSaveAt = System.currentTimeMillis() + 5000;
            GaugeLog.warn("GAUGES CHOICES_SAVE_FAILED " + e);
        }
    }

    private void reportSignals(long now) {
        for (int i = 0; i < gauges.length; i++) {
            Gauge spec = gauges[i];
            int state = spec.reading(now) >= 0 ? 1 : 2;
            int previous = signalState[spec.index];
            if (previous == state)
                continue;
            signalState[spec.index] = state;
            String signal = "GAUGES " + owner.getName() + " " + spec.name;
            if (state == 1)
                GaugeLog.info(signal + " DATA_AVAILABLE");
            else if (previous == 1)
                GaugeLog.warn(signal + " DATA_LOST");
            else
                GaugeLog.info(signal + " WAITING_FOR_DATA");
        }
    }
    private final class Slot implements WidgetCloneFactory, ListItemTransfer, OutEventListener {
        final FlowList flow;
        final WidgetModel[] originalChildren;
        final WidgetCloneFactory factory;
        final ListItemTransfer transfer;
        final Vector owned = new Vector();
        final ListItemModel source;
        final int position;
        boolean installed;
        final Vector masters = new Vector();
        int mapping = -1;
        boolean listening;
        String pendingChoice;
        String offroadChoice;
        long restoreFrom;
        long restoreUntil;
        Slot(FlowList f, ListItemModel source, int position) {
            flow = f;
            this.source = source;
            this.position = position;
            originalChildren = f.getChildren();
            factory = f.getWidgetCloneFactory();
            transfer = f.getListItemTransfer();
        }

        // Keep the generated widget factory for stock entries. The added entries
        // use separate clone data so stock scripts cannot overwrite their readings.
        void install() {
            installed = true;
            WidgetModel[] children = new WidgetModel[originalChildren.length + gauges.length];
            System.arraycopy(originalChildren, 0, children, 0, originalChildren.length);
            for (int i = 0; i < gauges.length; i++) {
                ListItemModel item = make(gauges[i], true);
                masters.addElement(item);
                children[originalChildren.length + i] = item;
            }
            flow.setWidgetCloneFactory(this);
            flow.setListItemTransfer(this);
            flow.setChildren(children);
        }

        ListItemModel make(Gauge spec, boolean master) {
            CloneData data = owner.hmiBatteryClone(source);
            owned.addElement(data);
            ListItemModel item = (ListItemModel) data.widgets[0];
            item.set_name(spec.name);
            item.setListItemControl(null);
            item.set_limitation(-1);
            item.set_visible(true);
            item.set_enabled(true);
            item.setDummy(false);
            for (int i = 1; i < data.widgets.length; i++) {
                WidgetModel widget = data.widgets[i];
                if (widget instanceof InstrumentsModel) {
                    InstrumentsModel gauge = (InstrumentsModel) widget;
                    configureScale(gauge, spec);
                    gauge.set_valueMin(spec.min);
                    gauge.set_valueMax(spec.max);
                    gauge.set_warningZoneAngles(new int[] {0, 0});
                    gauge.set_performEnterAnimation(false);
                    ((AbstractWidget) gauge).set_easing(null);
                    gauge.set_value(spec.min + 1);
                    gauge.set_alpha(255);
                    gauge.set_visible(true);
                } else if (widget instanceof StaticImageModel) {
                    widget.set_visible(false);
                } else if (widget instanceof TextAreaModel) {
                    TextAreaModel label = (TextAreaModel) widget;
                    label.set_text("");
                    if (isValueLabel(widget)) {
                        label.set_visible(true);
                        label.set_alpha(255);
                    }
                    if (isValueLabel(widget) && (!sport || spec.icon != null)) {
                        label.set_x(54);
                        label.set_width(146);
                    }
                }
            }
            if (spec.icon != null)
                GaugeIcon.attach(
                    (ListItem) item, spec.icon(spec == Gauge.GEARBOX && owner.hmiUsesFahrenheit()), master);
            paint(data, System.currentTimeMillis());
            return item;
        }

        void configureScale(InstrumentsModel gauge, Gauge spec) {
            int[] angles = null;
            WidgetModel[] original = ((CloneData) source.getCloneData()).widgets;
            for (int i = 1; i < original.length; i++) {
                if (original[i] instanceof InstrumentsModel) {
                    angles = endpoints(((InstrumentsModel) original[i]).get_scaleParams());
                    if (angles != null)
                        break;
                }
            }
            if (angles == null)
                angles = endpoints(gauge.get_scaleParams());
            if (angles == null) {
                String field = sport ? "carSportDisplayInstrumentsPowerKWScaleParamsSkinValue"
                                     : "carMainOffroadInstrumentsOilTempCScaleParamsSkinValue";
                try {
                    java.lang.reflect.Field skin = owner.getClass().getDeclaredField(field);
                    skin.setAccessible(true);
                    angles = endpoints((int[]) skin.get(owner));
                } catch (Exception e) {
                    hmi.diag.Probe.debugEvent("GAUGES SCALE_SKIN_UNAVAILABLE " + field + " " + e);
                }
            }
            if (angles == null) {
                if (!fallbackScaleReported) {
                    GaugeLog.warn("GAUGES " + owner.getName() + " using fallback scale angles");
                    fallbackScaleReported = true;
                }
                angles = new int[] {225, 135};
            }
            gauge.set_scaleParams(angles);
            gauge.set_scaleValues(new int[] {spec.min, spec.max});
            // Align ticks with the exact arc used for the pointer.
            int span = (angles[1] - angles[0] + 360) % 360;
            int[] ticks = new int[9];
            int[] types = new int[ticks.length];
            for (int i = 0; i < ticks.length; i++) {
                ticks[i] = (angles[0] + i * span / (ticks.length - 1)) % 360;
                types[i] = i % 2;
            }
            gauge.set_scaleStrokeAngles(ticks);
            gauge.set_scaleStrokeTypes(types);
        }

        int[] endpoints(int[] angles) {
            if (angles == null || angles.length < 2)
                return null;
            int start = ((angles[0] % 360) + 360) % 360;
            int end = ((angles[angles.length - 1] % 360) + 360) % 360;
            return start == end ? null : new int[] {start, end};
        }

        Gauge ownGauge(Object widget) {
            for (int i = 0; i < owned.size(); i++) {
                WidgetModel root = ((CloneData) owned.elementAt(i)).widgets[0];
                if (root != widget)
                    continue;
                for (int k = 0; k < gauges.length; k++) {
                    if (gauges[k].name.equals(root.get_name()))
                        return gauges[k];
                }
            }
            return null;
        }

        public WidgetCloneable createWidgetCloneable(WidgetCloneable widget) {
            Gauge spec = ownGauge(widget);
            return spec == null ? factory.createWidgetCloneable(widget) : (WidgetCloneable) make(spec, false);
        }

        public void destroyWidgetCloneable(WidgetCloneable widget) {
            CloneData data = (CloneData) widget.getCloneData();
            if (owned.removeElement(data))
                owner.hmiBatteryDestroy(data, false);
            else
                factory.destroyWidgetCloneable(widget);
        }

        public boolean transferData(ListItemModel item, int column, int row) {
            if (ownGauge(item) != null) {
                paint((CloneData) item.getCloneData(), System.currentTimeMillis());
                return true;
            }
            return transfer != null && transfer.transferData(item, column, row);
        }

        void refresh(long now) {
            restoreChoice(now);
            for (int i = 0; i < owned.size(); i++)
                paint((CloneData) owned.elementAt(i), now);
        }

        void paint(CloneData data, long now) {
            Gauge spec = ownGauge(data.widgets[0]);
            if (spec == null)
                return;
            int reading = spec.reading(now);
            boolean fahrenheit = spec == Gauge.GEARBOX && owner.hmiUsesFahrenheit();
            String unit = spec.label();
            if (spec == Gauge.GEARBOX) {
                GaugeIcon.update((ListItem) data.widgets[0], spec.icon(fahrenheit));
            }
            for (int i = 1; i < data.widgets.length; i++) {
                WidgetModel widget = data.widgets[i];
                if (widget instanceof InstrumentsModel) {
                    InstrumentsModel gauge = (InstrumentsModel) widget;
                    int value = spec.needle(reading);
                    if (spec == Gauge.GEARBOX) {
                        int min = fahrenheit ? Gauge.GEARBOX_MIN_F : spec.min;
                        int max = fahrenheit ? Gauge.GEARBOX_MAX_F : spec.max;
                        if (gauge.get_valueMin() != min) {
                            gauge.set_scaleValues(new int[] {min, max});
                            gauge.set_valueMin(min);
                            gauge.set_valueMax(max);
                        }
                        if (fahrenheit) {
                            value = reading <= spec.min ? min : Math.min(max, Gauge.fahrenheit(reading));
                        }
                    }
                    gauge.set_value(value);
                } else if (widget instanceof TextAreaModel) {
                    TextAreaModel label = (TextAreaModel) widget;
                    String text = null;
                    if (isValueLabel(widget)) {
                        text = spec.text(reading, fahrenheit);
                        if (!sport && spec.icon == null && reading >= 0)
                            text += " " + unit;
                    } else if ("TextLabel_Unit".equals(widget.get_name())) {
                        text = spec.icon == null ? unit : "";
                    }
                    if (text != null && !text.equals(label.get_text()))
                        label.set_text(text);
                }
            }
        }

        String choiceKey() {
            if (driveModeOffroad)
                return "FPA_OFFROAD.Tube" + (position + 1);
            return sport ? flow.get_name() : "CAR_MAIN_OFFROAD." + flow.get_name();
        }

        void activate() {
            // Stock ASL settings accept only the stock selection IDs.
            // Save the selected widget name separately so the new entries persist.
            pendingChoice = choices.getProperty(choiceKey());
            if (pendingChoice == null && !sport && !driveModeOffroad)
                pendingChoice = choices.getProperty(owner.getName() + "." + flow.get_name());
            if (!sport)
                offroadChoice = pendingChoice;
            long now = System.currentTimeMillis();
            restoreFrom = driveModeOffroad ? now : now + 500;
            restoreUntil = now + 2000;
            mapping = flow.getController().getOutEventMapping("selectionChanged");
            flow.getController().setOutEventMapping("selectionChanged", -1);
            flow.getController().addOutEventListener(this);
            listening = true;
            GaugeLog.info("GAUGES TUBE " + flow.get_name() + " itemCount=" + flow.get_itemCount());
        }

        void restoreChoice(long now) {
            if (pendingChoice == null || now < restoreFrom)
                return;
            // The active view can still be applying its stock selection or building the list LUT.
            int i = findChoice(pendingChoice);
            if (i >= 0) {
                int enabled = flow.getEnabledIndexByAbsIndex(i);
                flow.disableAnimations();
                try {
                    flow.set_absSelectedIndex(i);
                    if (flow.getTargetSelectedIndex() != enabled)
                        flow.setTargetSelectedIndex(enabled, 0);
                } finally {
                    flow.enableAnimations();
                }
                if (flow.get_absSelectedIndex() == i && flow.getTargetSelectedIndex() == enabled) {
                    hmi.diag.Probe.debugEvent("GAUGES CHOICE_RESTORED " + choiceKey() + " " + pendingChoice);
                    pendingChoice = null;
                    return;
                }
            }
            if (now >= restoreUntil) {
                GaugeLog.warn("GAUGES CHOICE_UNAVAILABLE " + choiceKey() + " " + pendingChoice);
                pendingChoice = null;
            }
        }

        int findChoice(String name) {
            int enabledCount = flow.getEnabledItemCount();
            for (int enabled = 0; enabled < enabledCount; enabled++) {
                int index = flow.getAbsIndexByEnabledIndex(enabled);
                if (index < 0)
                    continue;
                ListItemModel item = flow.getItemMaster(index);
                if (item != null && name.equals(item.get_name()))
                    return index;
            }
            return -1;
        }

        void deactivate() {
            if (listening) {
                flow.getController().removeOutEventListener(this);
                flow.getController().setOutEventMapping("selectionChanged", mapping);
                listening = false;
            }
            pendingChoice = null;
            offroadChoice = null;
        }

        void dispose(boolean alreadyDeinit) {
            if (!installed)
                return;
            deactivate();
            flow.setChildren(originalChildren);
            flow.setWidgetCloneFactory(factory);
            flow.setListItemTransfer(transfer);
            while (owned.size() > 0) {
                CloneData d = (CloneData) owned.lastElement();
                owned.removeElementAt(owned.size() - 1);
                owner.hmiBatteryDestroy(d, alreadyDeinit && masters.contains(d.widgets[0]));
            }
        }

        void selected(String name, int index) {
            if (!listening || pendingChoice != null || !"selectionChanged".equals(name) || index < 0)
                return;
            // The vertical outline reports an absolute index. Other outlines report an enabled index.
            if (flow.get_outline() != FlowListModel.OUTLINE_VERTICAL) {
                index = index < flow.getEnabledItemCount() ? flow.getAbsIndexByEnabledIndex(index) : -1;
            } else {
                int enabled = 0;
                while (enabled < flow.getEnabledItemCount() && flow.getAbsIndexByEnabledIndex(enabled) != index)
                    enabled++;
                if (enabled == flow.getEnabledItemCount())
                    return;
            }
            if (index < 0)
                return;
            ListItemModel m = flow.getItemMaster(index);
            if (m == null || m.get_name() == null)
                return;
            if (!sport)
                offroadChoice = m.get_name();
            if (rememberChoice(choiceKey(), m.get_name()))
                GaugeLog.info("GAUGES SELECT " + flow.get_name() + " " + m.get_name());
        }

        public void outListItemEventFired(String n, int a, int b, int c, int d, String s, long id) {
            selected(n, a);
        }

        public void outIntegerEventFired(String n, int v) {
            selected(n, v);
        }

        public void outHMIEventFired(String n) {
        }

        public void outBooleanEventFired(String n, boolean v) {
        }

        public void outStringEventFired(String n, String v) {
        }

        public void outPointEventFired(String n, int a, int b, int c, int d) {
        }

        public void outSpellerEventFired(String n, String s, int a, int b, int c) {
        }
    }
}
