package hmi.battery;

import hmi.patches.log.PatchLogger;
import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Color4b;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.TextArea;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.ui.TextAreaUI;

final class GaugeDecoration {
    private static final String UNIT_NAME = "HmiGaugeUnit";
    private static final Color TRANSPARENT = new Color(Color4b.BLACK_TRANSPARENT);
    private static boolean unitFailureLogged;

    private GaugeDecoration() {
    }

    static void attachUnit(CloneData data, Gauge gauge, boolean master) {
        try {
            ListItem list = (ListItem) data.widgets[0];
            TextAreaModel value = findValue(data);
            if (value == null) return;
            if (gauge == Gauge.GEARBOX) centerValue(list, value);
            if (gauge.icon != null) return;

            TextAreaModel unit = findUnit(data);
            if (unit != null) {
                int height = unit.get_height();
                int y = belowValue(list, data, height);
                makeRoom(list, data, y);
                int top = bottomInList(unit, list) - height;
                unit.set_y(unit.get_y() + y - top);
                unit.set_visible(true);
                unit.set_alpha(255);
                return;
            }

            FontAttribs font = new FontAttribs(value.get_font());
            Color foreground = value.get_colorForeground();
            if (foreground == null) foreground = Color.WHITE;
            font.setSize(Math.max(10, font.getSize() * 2 / 3));
            int height = font.getSize() + 6;
            int y = belowValue(list, data, height);
            TextArea label = new TextArea();
            label.init(false, 1, TextAreaModel.ALIGNMENTVERTICAL_CENTER, 255, true,
                    0, 0, 0, TRANSPARENT, foreground,
                    TRANSPARENT, TRANSPARENT, 0, 0, null, true, font,
                    TRANSPARENT, 0, false, height, false, TextAreaModel.LINEBREAKMODE_NONE,
                    0, UNIT_NAME, new Insets(), false, false, 0, gauge.label(),
                    new Insets(), true, 1, Math.max(value.get_width(), list.get_width()), 0, y);
            label.setUI(new TextAreaUI());
            addChild(list, label, master);
            makeRoom(list, data, y);
        } catch (RuntimeException e) {
            reportUnitFailure(e);
        } catch (LinkageError e) {
            reportUnitFailure(e);
        }
    }

    private static void centerValue(ListItem list, TextAreaModel value) {
        int listWidth = list.get_width();
        if (listWidth <= 0) return;
        int parentX = 0;
        WidgetModel parent = value.getParent();
        while (parent != null && parent != list) {
            parentX += parent.get_x();
            parent = parent.getParent();
        }
        if (parent != list) return;
        int width = Math.min(value.get_width(), listWidth);
        value.set_x((listWidth - width) / 2 - parentX);
        value.set_width(width);
        value.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_CENTER);
        Insets padding = value.get_padding();
        if (padding != null && padding.left != padding.right) {
            int side = Math.min(padding.left, padding.right);
            value.set_padding(new Insets(padding.top, side, padding.bottom, side));
        }
    }

    static void updateUnit(CloneData data, Gauge gauge, String text) {
        if (gauge.icon != null) return;
        TextAreaModel unit = findUnit(data);
        if (unit == null) {
            WidgetModel[] children = ((ListItem) data.widgets[0]).getChildren();
            for (int i = 0; i < children.length; i++) {
                if (UNIT_NAME.equals(children[i].get_name()) && children[i] instanceof TextAreaModel) {
                    unit = (TextAreaModel) children[i];
                    break;
                }
            }
        }
        if (unit != null && !text.equals(unit.get_text())) unit.set_text(text);
    }

    private static TextAreaModel findValue(CloneData data) {
        TextAreaModel value = findText(data, "TextLabel_Value");
        return value == null ? findText(data, "TextArea_Value") : value;
    }

    private static TextAreaModel findUnit(CloneData data) {
        TextAreaModel unit = findText(data, "TextLabel_Unit");
        return unit == null ? findText(data, "TextArea_Unit") : unit;
    }

    private static TextAreaModel findText(CloneData data, String name) {
        for (int i = 1; i < data.widgets.length; i++) {
            WidgetModel widget = data.widgets[i];
            if (widget instanceof TextAreaModel && name.equals(widget.get_name())) {
                return (TextAreaModel) widget;
            }
        }
        return null;
    }

    static int belowValue(ListItem list, CloneData data, int decorationHeight) {
        TextAreaModel value = findValue(data);
        int y = value == null ? 140 : bottomInList(value, list) + 2;
        if (list.get_height() > 0) y = Math.min(y, list.get_height() - decorationHeight);
        return Math.max(0, y);
    }

    static void makeRoom(ListItem list, CloneData data, int y) {
        TextAreaModel value = findValue(data);
        if (value == null) return;
        int overlap = bottomInList(value, list) + 2 - y;
        if (overlap > 0) value.set_y(Math.max(0, value.get_y() - overlap));
    }

    private static int bottomInList(WidgetModel value, ListItem list) {
        int bottom = value.get_height();
        WidgetModel widget = value;
        while (widget != null && widget != list) {
            bottom += widget.get_y();
            widget = widget.getParent();
        }
        return bottom;
    }

    static void addChild(ListItem list, AbstractWidget child, boolean master) {
        WidgetModel[] original = list.getChildren();
        WidgetModel[] combined = new WidgetModel[original.length + 1];
        System.arraycopy(original, 0, combined, 0, original.length);
        combined[original.length] = child;
        child.init(list.getView());
        list.setChildren(combined);
        child.set_visible(true);
        if (!master) child.activate();
    }

    private static void reportUnitFailure(Throwable error) {
        if (!unitFailureLogged) {
            unitFailureLogged = true;
            log("UNIT_ATTACH_FAILED " + error);
        }
    }

    static void log(String message) {
        GaugeLog.info(message);
    }
}
