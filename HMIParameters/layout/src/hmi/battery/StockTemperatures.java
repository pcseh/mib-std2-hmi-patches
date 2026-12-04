package hmi.battery;

import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.widgets.models.ContainerModel;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.WidgetModel;
import java.util.List;
import java.util.Locale;

final class StockTemperatures {
    private StockTemperatures() {}

    static void refresh(WidgetModel[] masters, AbstractViewHandler owner) {
        refresh(masters, owner.hmiUsesFahrenheit());
    }

    static void refresh(WidgetModel[] masters, boolean fahrenheit) {
        for (int i = 0; i < masters.length; i++) {
            if (!(masters[i] instanceof ListItemModel)) continue;
            ListItemModel master = (ListItemModel) masters[i];
            int threshold = threshold(master.get_name());
            if (threshold == 0) continue;
            if (fahrenheit) threshold = Gauge.fahrenheit(threshold);
            tint(master, threshold);
            List clones = master.getItemClones();
            for (int j = 0; j < clones.size(); j++) {
                Object clone = clones.get(j);
                if (clone instanceof ListItemModel) tint((ListItemModel) clone, threshold);
            }
        }
    }

    static int threshold(String name) {
        if (name == null) return 0;
        name = name.toLowerCase(Locale.ENGLISH);
        if (name.startsWith("listitem_")) name = name.substring(9);
        if (name.startsWith("oiltemp") || name.startsWith("engineoiltemp")) return 125;
        if (name.startsWith("coolant") || name.startsWith("watertemp")
                || name.startsWith("coolingwatertemp")) return 115;
        return 0;
    }

    private static void tint(ListItemModel item, int threshold) {
        TextAreaModel value = findValue(item);
        if (value == null) return;
        SportStyle.logStockText(item, value);
        boolean red = number(value.get_text()) > threshold;
        GaugePresentation.tintValue(value, red);
        tintNeedles(item, red);
    }

    private static TextAreaModel findValue(ContainerModel container) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof TextAreaModel && ("TextLabel_Value".equals(child.get_name())
                    || "TextArea_Value".equals(child.get_name()))) return (TextAreaModel) child;
            if (child instanceof ContainerModel) {
                TextAreaModel nested = findValue((ContainerModel) child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static void tintNeedles(ContainerModel container, boolean red) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof InstrumentsModel) {
                GaugePresentation.tintPointer((InstrumentsModel) child, red);
            } else if (child instanceof ContainerModel) {
                tintNeedles((ContainerModel) child, red);
            }
        }
    }

    static int number(String text) {
        if (text == null) return -1;
        text = text.trim();
        int value = 0;
        int i = 0;
        while (i < text.length() && i < 3) {
            char digit = text.charAt(i);
            if (digit < '0' || digit > '9') break;
            value = value * 10 + digit - '0';
            i++;
        }
        return i > 0 && (i == text.length() || (i + 1 == text.length()
                && text.charAt(i) == '\u00b0')) ? value : -1;
    }
}
