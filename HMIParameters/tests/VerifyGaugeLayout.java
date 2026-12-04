package hmi.battery;

import de.vw.mib.configuration.ConfigurationManager;
import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.drawable.DrawableManager;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.Image;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.log4mib.internal.EmptyLoggerFactory;
import de.vw.mib.datapool.ModelDatapool;
import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.view.internal.AbstractWithServicesViewHandler;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.view.internal.ViewHandlerServices;
import de.vw.mib.widgets.FlowList;
import de.vw.mib.widgets.Instruments;
import de.vw.mib.widgets.StaticImage;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.TextArea;
import de.vw.mib.widgets.controller.DefaultFlowListController;
import de.vw.mib.widgets.interfaces.WidgetCloneFactory;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.FlowListModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.WidgetModel;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Vector;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;
import org.dsi.ifc.global.CarViewOption;

public final class VerifyGaugeLayout {
    private static BufferImage currentIcon;
    private static int drawCount;
    private static int primaryFuel;

    private static Object proxy(Class<?> type, InvocationHandler handler) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    public static void main(String[] args) throws Exception {
        Path selections = Files.createTempFile("hmi-gauges-", ".properties");
        System.setProperty("hmi.parameters.selection.path", selections.toString());
        selections.toFile().deleteOnExit();
        ServiceManager.loggerFactory = new EmptyLoggerFactory();
        de.vw.mib.animation.internal.ServiceManager.loggerFactory = ServiceManager.loggerFactory;
        ServiceManager.configurationManager = (ConfigurationManager) proxy(ConfigurationManager.class,
                (p,m,a) -> {
                    if (m.getName().equals("getPrimaryFuelType")) return primaryFuel;
                    return m.getName().equals("getCurrentGuiLanguage") ? "en" : false;
                });
        try (JarFile jar = new JarFile(args[0])) {
            for (String filename : new String[]{"battery.png", "gearbox-c.png", "gearbox-f.png"}) {
                BufferedImage image = ImageIO.read(jar.getInputStream(jar.getJarEntry("hmi/gauges/" + filename)));
                ByteBuffer buffer = IconPixels.buffer(filename);
                check(buffer.isDirect() && buffer.remaining() == 54 * 54 * 4, "RGBA buffer");
                for (int y = 0; y < 54; y++) {
                    for (int x = 0; x < 54; x++) {
                        int argb = image.getRGB(x, y);
                        check(buffer.getInt() == ((argb << 8) | (argb >>> 24)), filename);
                    }
                }
            }
        }

        CloneData torque = gauge(Gauge.TORQUE);
        ListItem torqueList = (ListItem) torque.widgets[0];
        TextArea torqueValue = (TextArea) torque.widgets[1];
        GaugeDecoration.attachUnit(torque, Gauge.TORQUE, true);
        check(torqueList.getChildCount() == 2, "missing separate unit");
        TextArea torqueUnit = (TextArea) torqueList.getChild(1);
        check(torqueUnit.isPaintable(), "invisible unit");
        check(torqueUnit.get_y() >= torqueValue.get_y() + torqueValue.get_height(), "unit overlaps value");
        paintTorque(torque);
        check("212".equals(torqueValue.get_text()), "unexpected inline unit: " + torqueValue.get_text());
        check(Gauge.TORQUE.label().equals(torqueUnit.get_text()), "incorrect separate unit");

        ImageDrawable drawable = (ImageDrawable) proxy(ImageDrawable.class, (p,m,a) -> {
            if (m.getName().equals("setImage")) currentIcon = (BufferImage) a[0];
            if (m.getName().equals("draw")) drawCount++;
            return null;
        });
        DrawableManager manager = (DrawableManager) proxy(DrawableManager.class,
                (p,m,a) -> m.getName().equals("createImageDrawable") ? drawable : null);
        Graphics3D graphics = (Graphics3D) proxy(Graphics3D.class,
                (p,m,a) -> m.getName().equals("getDrawableManager") ? manager : null);

        CloneData gearbox = gauge(Gauge.GEARBOX);
        ListItem gearboxList = (ListItem) gearbox.widgets[0];
        TextArea gearboxValue = (TextArea) gearbox.widgets[1];
        gearboxValue.set_x(20);
        gearboxValue.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_LEFT);
        gearboxValue.set_padding(new Insets(2, 6, 3, 0));
        GaugeDecoration.attachUnit(gearbox, Gauge.GEARBOX, true);
        check(gearboxValue.get_x() * 2 + gearboxValue.get_width() == gearboxList.get_width(),
                "gearbox label centered within the gauge");
        check(gearboxValue.get_alignmentHorizontal() == TextAreaModel.ALIGNMENTHORIZONTAL_CENTER,
                "gearbox text centered inside the label");
        check(gearboxValue.get_padding().left == gearboxValue.get_padding().right,
                "gearbox horizontal padding is balanced");
        check(gearboxList.getChildCount() == 1, "gearbox must not get a text unit");
        GaugeIcon.attach(gearboxList, "gearbox-c.png", true, gearbox);
        GaugeIcon icon = (GaugeIcon) gearboxList.getChild(1);
        check(icon.isPaintable() && icon.get_y() == 119, "screenshot fallback geometry");
        icon.paint(graphics, null, null, null, 1f);
        BufferImage celsius = currentIcon;
        GaugeIcon.update(gearboxList, "gearbox-f.png");
        icon.paint(graphics, null, null, null, 1f);
        check(drawCount == 2 && currentIcon != celsius, "°C/°F icon update");
        icon.deInit();

        CloneData plainBattery = gauge(Gauge.BATTERY);
        CloneData battery = new CloneData(3, 1);
        System.arraycopy(plainBattery.widgets, 0, battery.widgets, 0, 2);
        battery.widgets[2] = (StaticImageModel) proxy(StaticImageModel.class, (p,m,a) -> {
            switch (m.getName()) {
                case "get_width":
                case "get_height": return 48;
                case "get_image": return new Image();
                case "get_name": return "Image_StockIcon";
                case "get_y": return 122;
                default: return null;
            }
        });
        ListItem batteryList = (ListItem) battery.widgets[0];
        GaugeDecoration.attachUnit(battery, Gauge.BATTERY, true);
        check(batteryList.getChildCount() == 1, "battery must not get a text unit");
        GaugeIcon.attach(batteryList, "battery.png", true, battery);
        GaugeIcon batteryIcon = (GaugeIcon) batteryList.getChild(1);
        check(batteryIcon.get_y() == 119, "alignment with stock icon center");
        batteryIcon.paint(graphics, null, null, null, 1f);
        check(drawCount == 3, "battery icon draw");
        checkReadingPresentation();
        checkStockTemperatures();
        checkSportStyle();
        checkSevenSegment();
        checkSportRealTubes();
        checkHold();
        checkSelections(selections);
        System.out.println("Offroad unit, icon alignment, temperature text and RPM verified.");
    }

    private static void checkSelections(Path file) throws Exception {
        Constructor<BatteryUI> uiConstructor = BatteryUI.class.getDeclaredConstructor(
                AbstractViewHandler.class, boolean.class, boolean.class);
        uiConstructor.setAccessible(true);
        Class<?> slotType = Class.forName("hmi.battery.BatteryUI$Slot");
        Constructor<?> slotConstructor = slotType.getDeclaredConstructor(
                BatteryUI.class, FlowList.class, ListItemModel.class, int.class);
        slotConstructor.setAccessible(true);
        Method activate = accessibleMethod(slotType, "activate");
        Method refresh = accessibleMethod(slotType, "refresh", long.class);
        Method save = accessibleMethod(BatteryUI.class, "saveChoices", boolean.class);
        Field storedChoices = BatteryUI.class.getDeclaredField("choices");
        storedChoices.setAccessible(true);
        Properties choices = (Properties) storedChoices.get(null);

        check(BatteryUI.isDriveModeOffroad("skin name", "generated.de.vw.mib.car.view.internal.Pmfso"),
                "drive mode popup handler");
        check(!BatteryUI.isDriveModeOffroad("CAR_MAIN_OFFROAD", "generated.de.vw.mib.car.view.internal.Cmop"),
                "menu Off-road must keep its existing keys");
        BatteryUI popup = uiConstructor.newInstance(null, false, true);
        Method findTemplate = accessibleMethod(BatteryUI.class, "findTemplate", FlowList.class);
        FlowList popupFlow = new FlowList();
        popupFlow.setWidgetCloneFactory((WidgetCloneFactory) slotConstructor.newInstance(popup, popupFlow, null, 0));
        CloneData labelOnly = gauge("PopupListItem_Title");
        ((ListItem) labelOnly.widgets[0]).setCloneData(labelOnly);
        popupFlow.setChildren(new WidgetModel[] {labelOnly.widgets[0]});
        check(findTemplate.invoke(popup, popupFlow) == null, "popup title is not an instrument template");
        CloneData sample = gauge("PopupListItem_Temperature");
        CloneData instrument = new CloneData(3, 1);
        instrument.widgets[0] = sample.widgets[0];
        instrument.widgets[1] = sample.widgets[1];
        instrument.widgets[2] = (WidgetModel) proxy(InstrumentsModel.class, (p, m, a) -> null);
        ((ListItem) instrument.widgets[0]).setCloneData(instrument);
        popupFlow.setChildren(new WidgetModel[] {labelOnly.widgets[0], instrument.widgets[0]});
        check(findTemplate.invoke(popup, popupFlow) == instrument.widgets[0], "popup template with alternate skin name");

        AbstractViewHandler owner = new SelectionView();
        for (int screen = 0; screen < 3; screen++) {
            boolean sport = screen == 0;
            boolean driveModeOffroad = screen == 2;
            SelectionFlow flow = new SelectionFlow(sport ? FlowListModel.OUTLINE_CARROUSEL : FlowListModel.OUTLINE_VERTICAL);
            flow.set_name("TubeTest");
            flow.setChildren(new WidgetModel[0]);
            flow.set_itemCount(2); // FlowList exposes the enabled count, but the battery's absolute index is 2.
            flow.set_absSelectedIndex(0);
            DefaultFlowListController controller = new DefaultFlowListController();
            flow.setController(controller);
            String key = driveModeOffroad ? "FPA_OFFROAD.Tube1"
                    : sport ? "TubeTest" : "CAR_MAIN_OFFROAD.TubeTest";
            choices.setProperty(key, Gauge.BATTERY.name);
            Object slot = slotConstructor.newInstance(uiConstructor.newInstance(owner, sport, driveModeOffroad), flow, null, 0);
            flow.setWidgetCloneFactory((WidgetCloneFactory) slot);
            activate.invoke(slot);
            long now = System.currentTimeMillis();
            fireSelection(controller, sport);
            refresh.invoke(slot, now + (driveModeOffroad ? 0 : 750));
            check(flow.get_absSelectedIndex() == 0, "applied selection before the list was ready");
            flow.ready = true;
            refresh.invoke(slot, now + (driveModeOffroad ? 1 : 1000));
            check(flow.get_absSelectedIndex() == 2, "did not restore saved gauge");
            check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "startup changed saved choice");
            if (!sport) {
                refresh.invoke(slot, now + 10000);
                flow.set_absSelectedIndex(0);
                fireSelection(controller, false);
                check(flow.get_absSelectedIndex() == 2, "late stock setter reset the restored off-road gauge");
                check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "late stock setter overwrote saved choice");
            }

            flow.moveTo(0);
            fireSelection(controller, sport);
            check(Gauge.TORQUE.name.equals(choices.getProperty(key)), "selection listener did not record the first item");
            flow.moveTo(2);
            fireSelection(controller, sport);
            check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "selected the wrong item after skipping a disabled one");
            String finalChoice = Gauge.BATTERY.name;
            if (driveModeOffroad) {
                flow.moveTo(0);
                fireSelection(controller, false);
                finalChoice = Gauge.TORQUE.name;
            }
            save.invoke(null, false);
            Field saveAt = BatteryUI.class.getDeclaredField("choicesSaveAt");
            saveAt.setAccessible(true);
            check(saveAt.getLong(null) > 0, "selection missing deferred save");
            saveAt.setLong(null, now - 1);
            save.invoke(null, false);
            Properties written = new Properties();
            try (java.io.InputStream input = Files.newInputStream(file)) {
                written.load(input);
            }
            check(finalChoice.equals(written.getProperty(key)), "active-screen save did not reach disk");
        }
        choices.clear();
        accessibleMethod(BatteryUI.class, "loadChoices").invoke(null);
        check(Gauge.BATTERY.name.equals(choices.getProperty("TubeTest")), "Sport selection did not reload");
        check(Gauge.BATTERY.name.equals(choices.getProperty("CAR_MAIN_OFFROAD.TubeTest")), "Off-road selection did not reload");
        check(Gauge.TORQUE.name.equals(choices.getProperty("FPA_OFFROAD.Tube1")), "drive mode popup selection did not reload");
        System.out.println("Sport, Off-road and drive mode popup selections verified.");
    }

    private static Method accessibleMethod(Class<?> type, String name, Class<?>... arguments) throws Exception {
        Method method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static void fireSelection(DefaultFlowListController controller, boolean sport) {
        if (sport)
            controller.fire_selectionChanged();
        else
            controller.fireAbsSelectionChanged();
    }

    private static final class SelectionView extends AbstractWithServicesViewHandler {
        SelectionView() {
            ModelDatapool datapool = (ModelDatapool) proxy(ModelDatapool.class, (p, m, a) -> 0);
            services = (ViewHandlerServices) proxy(ViewHandlerServices.class, (p, m, a) -> datapool);
        }

        public String getName() { return "CAR_MAIN_OFFROAD"; }
        public void datapoolValueChanged(int propertyId) { }
        protected int getInternalViewId() { return 0; }
        protected short[][] getUITypes() { return new short[0][]; }
        protected void initWidgets() { }
    }

    private static final class SelectionFlow extends FlowList {
        private final int outline;
        private final ListItemModel[] items = {
            (ListItemModel) gauge(Gauge.TORQUE).widgets[0],
            (ListItemModel) gauge(Gauge.GEARBOX).widgets[0],
            (ListItemModel) gauge(Gauge.BATTERY).widgets[0],
        };
        private int targetIndex;
        boolean ready;

        SelectionFlow(int outline) { this.outline = outline; }

        public int get_outline() { return outline; }
        public int getEnabledItemCount() { return ready ? 2 : 0; }
        public int getAbsIndexByEnabledIndex(int index) { return index == 1 ? 2 : index; }
        public int getEnabledIndexByAbsIndex(int index) { return index == 2 ? 1 : index == 0 ? 0 : -1; }
        public ListItemModel getItemMaster(int index) { return ready ? items[index] : null; }
        public int getTargetSelectedIndex() { return targetIndex; }
        public void setTargetSelectedIndex(int index, int direction) { targetIndex = index; }
        protected void selectedIndexChanged(int previousIndex) { }

        void moveTo(int index) {
            set_selectedIndex(getEnabledIndexByAbsIndex(index));
            setTargetSelectedIndex(getEnabledIndexByAbsIndex(index), 0);
        }
    }

    private static void checkReadingPresentation() {
        long now = System.currentTimeMillis();
        TextArea temperature = (TextArea) gauge(Gauge.GEARBOX).widgets[1];
        check("42°".equals(GaugePresentation.text(Gauge.GEARBOX, 42, false, temperature, false, now)), "Celsius degree");
        check("108°".equals(GaugePresentation.text(Gauge.GEARBOX, 42, true, temperature, false, now)), "Fahrenheit degree");
        check(Gauge.GEARBOX.text(-1, false).equals(GaugePresentation.text(Gauge.GEARBOX, -1, false, temperature, false, now)),
                "degree shown for missing data");

        check("042".equals(GaugePresentation.text(Gauge.GEARBOX, 42, false, temperature, true, now)), "Sport Celsius");
        check("039".equals(GaugePresentation.text(Gauge.GEARBOX, 4, true, temperature, true, now)), "Sport Fahrenheit");
        check(!GaugePresentation.isRed(Gauge.GEARBOX, 135, now), "gearbox at limit");
        check(GaugePresentation.isRed(Gauge.GEARBOX, 136, now), "gearbox over limit");
        check(GaugePresentation.isRed(Gauge.BATTERY, 1150, now), "battery low");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1151, now), "battery above low");
        check(GaugePresentation.isRed(Gauge.BATTERY, 1520, now), "battery high");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1519, now), "battery below high");
        check(!GaugePresentation.isRed(Gauge.BATTERY, -1, now), "battery unavailable");
        GaugeSignals.availability(3, new CarViewOption(2, 0), 1);
        GaugeSignals.update(3, 750, 1);
        now = System.currentTimeMillis();
        check(GaugePresentation.isRed(Gauge.BATTERY, 1180, now), "battery with live RPM");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1181, now), "battery above running threshold");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1180, now + 6000), "stale RPM");
        GaugeSignals.update(3, 0, 1);
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1180, System.currentTimeMillis()), "zero RPM");

        final int[] state = new int[]{8000, 0};
        final Color[] basePointer = new Color[]{Color.WHITE};
        final Color[][] pointer = new Color[][]{basePointer};
        InstrumentsModel instrument = (InstrumentsModel) proxy(InstrumentsModel.class, (p,m,a) -> {
            switch (m.getName()) {
                case "get_valueMax": return state[0];
                case "set_valueMax": state[0] = (Integer) a[0]; return null;
                case "set_value": state[1] = (Integer) a[0]; return null;
                case "get_pointerColors": return pointer[0];
                case "set_pointerColors": pointer[0] = (Color[]) a[0]; return null;
                case "get_pointerIdx":
                case "hashCode": return 1;
                case "equals": return p == a[0];
                default: return null;
            }
        });
        TextArea rpm = (TextArea) gauge(Gauge.RPM).widgets[1];
        for (int fuel : new int[]{0, 1}) {
            primaryFuel = fuel;
            int max = fuel == 1 ? 6000 : 8000;
            int threshold = fuel == 1 ? 5000 : 6000;
            check(GaugePresentation.redline(fuel) == threshold, "incorrect redline");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold - 1, now);
            GaugePresentation.text(Gauge.RPM, threshold - 1, false, rpm, true, now);
            check(state[0] == max && state[1] == threshold - 1, "incorrect RPM scale");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold, now);
            GaugePresentation.text(Gauge.RPM, threshold, false, rpm, true, now);
            check(pointer[0][1] == Color.RED && rpm.get_colorForeground() == Color.RED, "red not activated");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, max + 500, now);
            check(state[1] == max, "needle beyond scale");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold - 1, now);
            GaugePresentation.text(Gauge.RPM, threshold - 1, false, rpm, true, now);
            check(pointer[0] == basePointer && rpm.get_colorForeground() == Color.WHITE, "normal colors not restored");
        }
    }

    private static void checkStockTemperatures() {
        for (String name : new String[] {"ListItem_OilTemp", "ListItem_WaterTemp", "ListItem_CoolantTemp"}) {
            boolean oil = name.indexOf("Oil") >= 0;
            int celsius = oil ? 125 : 115;
            CloneData data = gauge(name);
            ListItem master = (ListItem) data.widgets[0];
            CloneData cloneData = gauge(name);
            master.getItemClones().add(cloneData.widgets[0]);
            TextArea value = (TextArea) cloneData.widgets[1];
            for (boolean fahrenheit : new boolean[] {false, true}) {
                int limit = fahrenheit ? Gauge.fahrenheit(celsius) : celsius;
                value.set_text(Integer.toString(limit));
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.WHITE, name + " at limit");
                value.set_text(Integer.toString(limit + 1));
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.RED, name + " over limit");
                value.set_text("- - -");
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.WHITE, name + " invalid restored");
            }
        }
    }

    private static void checkSportStyle() {
        // Stock engine oil entry of the same tube, as laid out by the skin.
        CloneData power = gauge("ListItem_Power");
        CloneData oil = gauge("ListItem_OilTemp");
        TextArea oilValue = (TextArea) oil.widgets[1];
        oilValue.set_x(40);
        oilValue.set_y(70);
        oilValue.set_width(160);
        oilValue.set_height(56);
        oilValue.set_font(new FontAttribs("Digital", 48));
        WidgetModel[] stock = {power.widgets[0], oil.widgets[0]};
        check(SportStyle.donor(stock) == oil.widgets[0], "sport donor is the stock oil entry");
        int stockCenter = 40 + 160 / 2;

        CloneData battery = gauge(Gauge.BATTERY);
        ListItem batteryList = (ListItem) battery.widgets[0];
        TextArea batteryValue = (TextArea) battery.widgets[1];
        GaugeIcon.attach(batteryList, "battery.png", true, battery);
        SportStyle.apply(stock, battery, Gauge.BATTERY);
        check(batteryValue.get_x() + batteryValue.get_width() / 2 == stockCenter, "sport value centered on the stock value");
        check(batteryValue.get_y() == 70 && batteryValue.get_height() == 56, "sport value uses the stock value box");
        check(batteryValue.get_alignmentHorizontal() == TextAreaModel.ALIGNMENTHORIZONTAL_CENTER, "sport value text centered");
        check("Digital".equals(batteryValue.get_font().getName()), "sport value uses the stock font");
        check(batteryValue.get_font().getSize() == 36, "battery font scaled for five characters");
        GaugeIcon batteryIcon = (GaugeIcon) batteryList.getChild(1);
        check(batteryIcon.get_x() + batteryIcon.get_width() / 2 == stockCenter, "sport icon centered under the value");
        check(batteryIcon.get_y() >= 70 + 56, "sport icon below the value");
        batteryIcon.deInit();

        CloneData gearbox = gauge(Gauge.GEARBOX);
        TextArea gearboxValue = (TextArea) gearbox.widgets[1];
        SportStyle.apply(stock, gearbox, Gauge.GEARBOX);
        check(gearboxValue.get_font().getSize() == 48, "gearbox keeps the stock font size");
        check(gearboxValue.get_x() + gearboxValue.get_width() / 2 == stockCenter, "gearbox value centered");

        // Small side tube: besides the icon centred under the value, the stock entry holds other
        // images (a unit sign, a red zone) away from the centre. Only the centred one counts.
        WidgetModel[] parent = new WidgetModel[1];
        WidgetModel offCentre = image(parent, "Image_Unit", 176, 140, 24, 24);
        WidgetModel centred = image(parent, "Image_Temperature", 93, 130, 54, 54);
        WidgetModel[][] kids = {{oilValue, offCentre, centred}};
        parent[0] = (WidgetModel) proxy(ListItemModel.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getChildren": return kids[0];
                case "get_name": return "ListItem_OilTemp";
                case "get_width": return 250;
                case "get_height": return 240;
                default: return primitiveDefault(p, m, a);
            }
        });
        WidgetModel[] sideStock = {power.widgets[0], parent[0]};
        CloneData side = gauge(Gauge.BATTERY);
        ListItem sideList = (ListItem) side.widgets[0];
        GaugeIcon.attach(sideList, "battery.png", true, side);
        SportStyle.apply(sideStock, side, Gauge.BATTERY);
        GaugeIcon sideIcon = (GaugeIcon) sideList.getChild(1);
        check(sideIcon.get_x() + sideIcon.get_width() / 2 == stockCenter, "side tube icon centred, off-centre unit image ignored");
        check(sideIcon.get_y() + sideIcon.get_height() / 2 == 130 + 27, "side tube icon at the height of the centred stock icon");
        sideIcon.deInit();

        kids[0] = new WidgetModel[] {oilValue, offCentre};
        CloneData lone = gauge(Gauge.BATTERY);
        ListItem loneList = (ListItem) lone.widgets[0];
        GaugeIcon.attach(loneList, "battery.png", true, lone);
        SportStyle.apply(sideStock, lone, Gauge.BATTERY);
        GaugeIcon loneIcon = (GaugeIcon) loneList.getChild(1);
        check(loneIcon.get_x() + loneIcon.get_width() / 2 == stockCenter, "only an off-centre image: icon still centred");
        check(loneIcon.get_y() == 70 + 56 + 2, "only an off-centre image: icon just below the value");
        loneIcon.deInit();

        CloneData torque = gauge(Gauge.TORQUE);
        TextArea torqueValue = (TextArea) torque.widgets[1];
        int x = torqueValue.get_x();
        SportStyle.apply(new WidgetModel[] {power.widgets[0]}, torque, Gauge.TORQUE);
        check(torqueValue.get_x() == x && "default".equals(torqueValue.get_font().getName()),
                "without a stock temperature entry the clone stays unchanged");
        System.out.println("Sport stock value box, font and icon position verified.");
    }

    private static void checkHold() {
        // Battery voltage and gearbox oil: mid-frequency data, held through gaps and short glitches.
        long t0 = System.currentTimeMillis();
        BatteryState.availability(true);
        BatteryState.value(14.7f, 1, t0);
        check(BatteryState.hundredths(t0) == 1470, "battery shown");
        check(BatteryState.hundredths(t0 + 6000) == 1470, "battery held through a 6 s gap");
        check(BatteryState.hundredths(t0 + 31000) == -1, "battery hidden after 30 s without data");
        BatteryState.value(14.6f, 1, t0);
        BatteryState.value(Float.NaN, 0, t0 + 100);
        check(BatteryState.hundredths(t0 + 1000) == 1460, "single invalid battery sample ignored");
        check(BatteryState.hundredths(t0 + 3200) == -1, "battery hidden after 3 s of invalid data");
        BatteryState.value(14.5f, 1, t0 + 3300);
        check(BatteryState.hundredths(t0 + 3400) == 1450, "battery back after a valid sample");
        long off = System.currentTimeMillis();
        BatteryState.availability(false);
        BatteryState.value(14.4f, 1, off);
        check(BatteryState.hundredths(off + 1000) == 1440, "short availability drop ignored");
        check(BatteryState.hundredths(off + 3500) == -1, "battery hidden when unavailable for 3 s");
        BatteryState.availability(true);
        check(BatteryState.hundredths(off + 100) == 1440, "battery back when available again");

        GaugeSignals.availability(1, new CarViewOption(2, 0), 1);
        GaugeSignals.update(1, 85, 1);
        long t1 = System.currentTimeMillis();
        check(GaugeSignals.read(1, t1) == 85, "gearbox shown");
        check(GaugeSignals.read(1, t1 + 6000) == 85, "gearbox held through a 6 s gap");
        check(GaugeSignals.read(1, t1 + 31000) == -1, "gearbox hidden after 30 s without data");
        GaugeSignals.update(1, 255, 1);
        check(GaugeSignals.read(1, System.currentTimeMillis() + 1000) == 85, "single out-of-range gearbox sample ignored");
        check(GaugeSignals.read(1, System.currentTimeMillis() + 3500) == -1, "gearbox hidden after 3 s of invalid data");
        GaugeSignals.update(1, 86, 1);
        check(GaugeSignals.read(1, System.currentTimeMillis()) == 86, "gearbox back");

        // Torque and RPM keep the original behaviour: 5 s freshness, no grace.
        GaugeSignals.availability(2, new CarViewOption(2, 0), 1);
        GaugeSignals.update(2, 100, 1);
        long t2 = System.currentTimeMillis();
        check(GaugeSignals.read(2, t2 + 4000) == 100 && GaugeSignals.read(2, t2 + 6000) == -1, "torque 5 s freshness");
        GaugeSignals.update(2, 100, 0);
        check(GaugeSignals.read(2, System.currentTimeMillis()) == -1, "invalid torque hidden at once");
        GaugeSignals.update(2, 100, 1);
        System.out.println("Signal hold verified.");
    }

    // Sport tubes as a P0480T unit reported them in the gauge log: the middle tube's
    // entries are 300x300, the side tubes' 234x234. In both, the stock children of the gauge keep
    // the coordinates of the 300 px skin background, and the gauge paints its children scaled by
    // its width / 300 (AbstractInstrumentsUI.calcScaleFactor + paintContent). Widgets on the list
    // item itself are painted unscaled.
    private static final int SKIN_BACKGROUND = 300;

    private static void checkSportRealTubes() {
        int[] sizes = {300, 234};
        for (int t = 0; t < sizes.length; t++) {
            int size = sizes[t];
            FontAttribs digits = new FontAttribs("VWThesis_MIB_Regular.ttf", 63);
            ListItem oilList = list("ListItem_OilTemp", size);
            Instruments oilGauge = gaugeWidget("Instruments_OilTemp", size);
            TextArea oilValue = text("TextArea_Value", 86, 108, 128, 74, digits);
            StaticImage oilIcon = staticImage("Icon_OilTemp_C", 122, 170, 54, 54);
            TextArea oilBackground = text("TextArea_Value_Background", 86, 108, 128, 74, digits);
            oilBackground.set_colorForeground(UNLIT);
            // As logged on a P0480T unit: "888" = U+F818 x3, value "---" = U+F81C x3.
            oilBackground.set_text("\uf818\uf818\uf818");
            oilValue.set_text("\uf81c\uf81c\uf81c");
            oilGauge.setChildren(new WidgetModel[] {oilBackground,
                    oilValue, oilIcon, staticImage("Icon_OilTemp_F", 122, 170, 54, 54)});
            oilList.setChildren(new WidgetModel[] {oilGauge});
            ListItem coolantList = list("ListItem_CoolantTemp", size);
            Instruments coolantGauge = gaugeWidget("Instruments_CoolantTemp", size);
            coolantGauge.setChildren(new WidgetModel[] {text("TextArea_Value", 86, 108, 128, 74, digits)});
            coolantList.setChildren(new WidgetModel[] {coolantGauge});
            WidgetModel[] stock = {list("ListItem_BoostPressure", size), list("ListItem_GMeter", size),
                    coolantList, gauge("ListItem_Power").widgets[0], oilList};

            Gauge[] specs = {Gauge.BATTERY, Gauge.GEARBOX};
            for (int g = 0; g < specs.length; g++) {
                ListItem cloneList = list(specs[g].name, size);
                Instruments cloneGauge = gaugeWidget("Instruments_Power", size);
                TextArea value = text("TextLabel_Value", 54, 108, 146, 74, digits);
                TextArea unit = text("TextLabel_Unit", 114, 178, 70, 32, new FontAttribs("VWThesis_MIB_Light.ttf", 27));
                TextArea background = text("TextLabel_Value_Background", 86, 108, 130, 74, digits);
                cloneGauge.setChildren(new WidgetModel[] {background, value, unit});
                cloneList.setChildren(new WidgetModel[] {cloneGauge});
                CloneData data = new CloneData(5, 1);
                data.widgets[0] = cloneList;
                data.widgets[1] = cloneGauge;
                data.widgets[2] = background;
                data.widgets[3] = value;
                data.widgets[4] = unit;
                GaugeIcon.attach(cloneList, specs[g] == Gauge.BATTERY ? "battery.png" : "gearbox-c.png", true, data);
                GaugeIcon icon = GaugeIcon.find(cloneList);
                check(icon != null && icon.getParent() == cloneList, "icon starts on the list item");
                SportStyle.apply(stock, data, specs[g]);

                String where = specs[g].name + " in the " + size + " px tube: ";
                check(GaugeIcon.find(cloneList) == icon, where + "icon still found after the move");
                check(icon.getParent() == cloneGauge, where + "icon sits in the gauge next to the value, like the stock icon");
                check(cloneList.getChildCount() == 1 && cloneGauge.getChildCount() == 4, where + "icon moved, not copied");
                double[] iconBox = painted(icon, cloneList);
                double[] stockIconBox = painted(oilIcon, oilList);
                double[] valueBox = painted(value, cloneList);
                double[] stockValueBox = painted(oilValue, oilList);
                double centre = size / 2.0;
                check(near(valueBox[0] + valueBox[2] / 2, centre, 1), where + "value centred in the tube, got "
                        + (valueBox[0] + valueBox[2] / 2) + " of " + centre);
                check(near(stockValueBox[0] + stockValueBox[2] / 2, centre, 1), where + "stock value centred (model check)");
                check(near(iconBox[0] + iconBox[2] / 2, centre, 1), where + "icon centred in the tube, got "
                        + (iconBox[0] + iconBox[2] / 2) + " of " + centre);
                check(near(iconBox[1] + iconBox[3] / 2, stockIconBox[1] + stockIconBox[3] / 2, 1),
                        where + "icon at the height of the stock icon, got " + (iconBox[1] + iconBox[3] / 2)
                        + " vs " + (stockIconBox[1] + stockIconBox[3] / 2));
                check(near(iconBox[2], stockIconBox[2], 1) && near(iconBox[3], stockIconBox[3], 1),
                        where + "icon painted as large as the stock icon, got " + iconBox[2] + " vs " + stockIconBox[2]);
                // The stock value box is taller than its digits; the stock icon overlaps its bottom too.
                check(iconBox[1] > valueBox[1] + valueBox[3] / 2, where + "icon below the middle of the value");
                GaugeIcon.update(cloneList, "gearbox-f.png");
                check(GaugeIcon.find(cloneList) == icon, where + "unit switch updates the moved icon");
                icon.deInit();

                // Seven-segment digits over a dark "888" background, like the stock values.
                check(value.get_font().getSize() == 63, where + "seven-segment digits at the stock size, got "
                        + value.get_font().getSize());
                check(SevenSegment.width(specs[g], 63) <= value.get_width(), where + "digits fit the value box");
                long now = System.currentTimeMillis();
                boolean battery = specs[g] == Gauge.BATTERY;
                int reading = battery ? 1210 : 18;
                String shown = GaugePresentation.text(specs[g], reading, false, value, true, now);
                check(shown.equals(seg(battery ? "12.10" : "018")), where + "seven-segment value, got " + hex(shown));
                check(background.get_text().equals(SevenSegment.background(shown)), where + "unlit background, got "
                        + hex(background.get_text()));
                check(background.get_text().equals(battery ? seg("88.88") : oilBackground.get_text()),
                        where + "background like the stock one");
                double[] backBox = painted(background, cloneList);
                check(java.util.Arrays.equals(backBox, painted(value, cloneList)), where + "background box = value box");
                check(background.get_alignmentHorizontal() == value.get_alignmentHorizontal()
                        && background.get_alignmentVertical() == value.get_alignmentVertical()
                        && background.get_baselineOffset() == value.get_baselineOffset(), where + "background aligned like the value");
                check(background.get_font().getName().equals(value.get_font().getName())
                        && background.get_font().getSize() == value.get_font().getSize(), where + "background font = value font");
                check(background.get_colorForeground() == UNLIT, where + "background in the stock unlit colour");
                check(cloneGauge.getChild(0) == background && cloneGauge.getChild(1) == value,
                        where + "background painted before the value");
                String missing = GaugePresentation.text(specs[g], -1, false, value, true, now);
                check(missing.equals(seg(battery ? "--.--" : "---")), where + "no value: hyphens, got " + hex(missing));
                check(background.get_text().equals(SevenSegment.background(shown)), where + "background unchanged without a value");
                if (!battery) {
                    check(GaugePresentation.text(specs[g], 18, true, value, true, now).equals(seg("064")), where + "Fahrenheit");
                    check(GaugePresentation.text(specs[g], 136, false, value, true, now).equals(seg("136"))
                            && value.get_colorForeground() == Color.RED, where + "red over the limit");
                    GaugePresentation.text(specs[g], 18, false, value, true, now);
                }
                check(GaugePresentation.text(specs[g], reading, false, value, false, now).indexOf(SevenSegment.ZERO) < 0,
                        where + "Offroad keeps the plain text");
            }
        }
        System.out.println("Sport icon in the gauge container: centred and stock size in the 300 and 234 px tubes.");
    }

    private static final Color UNLIT = new Color(0xff242424);

    // Stock formatter output (FixFormatBaseImpl.fmt*7Segment): fixed digit count, zero padded,
    // U+F810 + digit, U+F81B point, U+F81C hyphen.
    private static void checkSevenSegment() {
        check(SevenSegment.ZERO == '\uf810' && SevenSegment.POINT == '\uf81b' && SevenSegment.HYPHEN == '\uf81c'
                && SevenSegment.EIGHT == '\uf818', "firmware MonospaceConstants");
        check(SevenSegment.text(Gauge.BATTERY, 1210, false).equals(seg("12.10")), "battery 12.10");
        check(SevenSegment.text(Gauge.BATTERY, 985, false).equals(seg("09.85")), "battery below 10 V zero padded");
        check(SevenSegment.text(Gauge.BATTERY, 1405, false).equals(seg("14.05")), "battery 14.05");
        check(SevenSegment.text(Gauge.BATTERY, -1, false).equals(seg("--.--")), "battery missing");
        check(SevenSegment.text(Gauge.GEARBOX, 7, false).equals(seg("007")), "gearbox zero padded");
        check(SevenSegment.text(Gauge.GEARBOX, 150, true).equals(seg("302")), "gearbox Fahrenheit");
        check(SevenSegment.text(Gauge.GEARBOX, -1, true).equals(seg("---")), "gearbox missing");
        check(SevenSegment.text(Gauge.TORQUE, 45, false).equals(seg("045")), "torque");
        check(SevenSegment.text(Gauge.RPM, 850, false).equals(seg("0850")), "rpm idle");
        check(SevenSegment.text(Gauge.RPM, 6500, false).equals(seg("6500")), "rpm high");
        check(SevenSegment.text(Gauge.RPM, -1, false).equals(seg("----")), "rpm missing");
        // Advances of the unit's own font (VWThesis_MIB_Regular.ttf on a P0480T unit).
        check(SevenSegment.width(Gauge.BATTERY, 63) == 147, "12.10 width at the stock size");
        check(SevenSegment.width(Gauge.RPM, 63) == 137, "four RPM digits width at the stock size");
        check(SevenSegment.width(Gauge.GEARBOX, 63) == 103, "three digits like the stock 090");
        check(SevenSegment.fittingSize(Gauge.BATTERY, 63, 192) == 63, "12.10 fits the Sport value box");
        check(SevenSegment.fittingSize(Gauge.BATTERY, 63, 100) == 42, "too narrow a box shrinks the digits");
        check(SevenSegment.background(seg("12.10")).equals(seg("88.88")), "background keeps the point");
        check(SevenSegment.background(seg("---")).equals(seg("888")), "background of hyphens");
        check(SevenSegment.isSegments(seg("888")) && !SevenSegment.isSegments("888") && !SevenSegment.isSegments(""),
                "seven-segment detection");
        System.out.println("Seven-segment strings match the firmware formatter.");
    }

    private static String seg(String ascii) {
        StringBuilder out = new StringBuilder();
        for (char c : ascii.toCharArray()) {
            if (c == '.') out.append('\uf81b');
            else if (c == '-') out.append('\uf81c');
            else out.append((char) ('\uf810' + c - '0'));
        }
        return out.toString();
    }

    private static String hex(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) out.append(Integer.toHexString(c)).append(' ');
        return out.toString().trim();
    }

    // Painted box in the list item's pixels: children of a gauge are scaled by its width / skin.
    private static double[] painted(WidgetModel widget, WidgetModel root) {
        double x = widget.get_x(), y = widget.get_y(), w = widget.get_width(), h = widget.get_height();
        WidgetModel parent = widget.getParent();
        while (parent != null && parent != root) {
            double scale = parent instanceof InstrumentsModel ? parent.get_width() / (double) SKIN_BACKGROUND : 1;
            x = parent.get_x() + x * scale;
            y = parent.get_y() + y * scale;
            w *= scale;
            h *= scale;
            parent = parent.getParent();
        }
        check(parent == root, "widget is inside the list item");
        return new double[] {x, y, w, h};
    }

    private static boolean near(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static ListItem list(String name, int size) {
        ListItem list = new ListItem();
        list.init(false, 255, true, null, true, size, false, name, 0, new Insets(), true, size, 0, 0);
        return list;
    }

    private static Instruments gaugeWidget(String name, int size) {
        Instruments gauge = new Instruments();
        gauge.init(false, 255, true, null, true, size, false, name, 0, new Insets(), true, size, 0, 0);
        return gauge;
    }

    private static StaticImage staticImage(String name, int x, int y, int w, int h) {
        StaticImage image = new StaticImage();
        image.init(false, 255, true, null, true, h, false, name, 0, new Insets(), true, w, x, y);
        try {
            // set_image needs a running view; the stock skin sets the field at init.
            Field field = StaticImage.class.getDeclaredField("image");
            field.setAccessible(true);
            field.set(image, new Image());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return image;
    }

    private static TextArea text(String name, int x, int y, int w, int h, FontAttribs font) {
        TextArea text = new TextArea();
        text.init(false, 1, 0, 255, true, 0, 0, 0, Color.BLACK, Color.WHITE, Color.BLACK,
                Color.BLACK, 0, 0, null, true, font,
                Color.BLACK, 0, false, h, false, 0, 0, name, new Insets(), false,
                false, 0, "", new Insets(), true, 1, w, x, y);
        return text;
    }

    private static Object primitiveDefault(Object p, Method m, Object[] a) {
        switch (m.getName()) {
            case "hashCode": return System.identityHashCode(p);
            case "equals": return p == a[0];
            case "toString": return "proxy";
            case "is_visible": return true;
            case "get_alpha": return 255;
        }
        Class<?> r = m.getReturnType();
        if (r == boolean.class) return false;
        if (r == int.class) return 0;
        if (r == long.class) return 0L;
        if (r == float.class) return 0f;
        return null;
    }

    private static WidgetModel image(WidgetModel[] parent, String name, int x, int y, int w, int h) {
        return (WidgetModel) proxy(StaticImageModel.class, (p, m, a) -> {
            switch (m.getName()) {
                case "get_x": return x;
                case "get_y": return y;
                case "get_width": return w;
                case "get_height": return h;
                case "get_name": return name;
                case "get_image": return new Image();
                case "getParent": return parent[0];
                default: return primitiveDefault(p, m, a);
            }
        });
    }

    private static CloneData gauge(Gauge gauge) {
        return gauge(gauge.name);
    }

    private static CloneData gauge(String name) {
        ListItem list = new ListItem();
        list.init(false, 255, true, null, true, 240, false, name, 0, new Insets(), true, 250, 0, 0);
        TextArea value = new TextArea();
        value.init(false, 1, 0, 255, true, 0, 0, 0, Color.BLACK, Color.WHITE, Color.BLACK,
                Color.BLACK, 0, 0, null, true, new FontAttribs("default", 30),
                Color.BLACK, 0, false, 40, false, 0, 0, "TextArea_Value", new Insets(), false,
                false, 0, "", new Insets(), true, 1, 146, 54, 90);
        list.setChildren(new WidgetModel[]{value});
        CloneData data = new CloneData(2, 1);
        data.widgets[0] = list;
        data.widgets[1] = value;
        return data;
    }

    private static void paintTorque(CloneData data) throws Exception {
        Constructor<BatteryUI> ctor = BatteryUI.class.getDeclaredConstructor(
                AbstractViewHandler.class, boolean.class, boolean.class);
        ctor.setAccessible(true);
        BatteryUI owner = ctor.newInstance(null, false, false);
        Class<?> type = Class.forName("hmi.battery.BatteryUI$Slot");
        Constructor<?> slotCtor = type.getDeclaredConstructor(BatteryUI.class, FlowList.class, ListItemModel.class, int.class);
        slotCtor.setAccessible(true);
        FlowList flow = new FlowList();
        Object slot = slotCtor.newInstance(owner, flow, null, 0);
        Field owned = type.getDeclaredField("owned");
        owned.setAccessible(true);
        ((Vector) owned.get(slot)).addElement(data);
        GaugeSignals.availability(2, new CarViewOption(2, 0), 1);
        GaugeSignals.update(2, 212, 1);
        Method paint = type.getDeclaredMethod("paint", CloneData.class, long.class);
        paint.setAccessible(true);
        paint.invoke(slot, data, System.currentTimeMillis());
    }
}
