package hmi.battery;

import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.Container;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.models.ContainerModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.WidgetModel;
import java.util.Hashtable;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Sport screen: the added gauges are cloned from the power tube, whose value label
 * uses the regular UI font. Copy the value box, font and icon position from a stock
 * temperature entry of the same tube so the added values look like the stock ones.
 * Leaves the clone unchanged when no usable stock entry is found.
 */
final class SportStyle {
    private static final Hashtable LOGGED = new Hashtable();

    private SportStyle() {
    }

    static void apply(WidgetModel[] stock, CloneData data, Gauge gauge) {
        try {
            ListItem list = (ListItem) data.widgets[0];
            TextAreaModel value = cloneValue(data);
            ListItemModel donor = donor(stock);
            if (value == null || donor == null) {
                once("STYLE_NO_DONOR " + gauge.name, "GAUGES STYLE_NO_DONOR gauge=" + gauge.name
                        + " value=" + (value != null) + " items=" + names(stock));
                return;
            }
            logTree("STOCK", donor);
            logTree("CLONE", list);
            TextAreaModel stockValue = findValue(donor);
            if (stockValue == null || stockValue.get_width() < 10 || stockValue.get_height() < 10) {
                once("STYLE_NO_VALUE " + donor.get_name(), "GAUGES STYLE_NO_VALUE donor=" + donor.get_name());
                return;
            }
            StaticImageModel stockIcon = findIcon(donor, stockValue);
            TextAreaModel unit = cloneUnit(data);
            String before = box(value, list) + " font=" + value.get_font()
                    + (unit == null ? "" : " unit=" + box(unit, list));

            // Both entries live in the same tube; centre the donor geometry if sizes differ.
            int offsetX = (list.get_width() - donor.get_width()) / 2;
            int offsetY = (list.get_height() - donor.get_height()) / 2;

            int width = stockValue.get_width();
            int height = stockValue.get_height();
            int centerX = xIn(stockValue, donor) + offsetX + width / 2;
            int top = yIn(stockValue, donor) + offsetY;
            // Stock values have three digits; give longer readings room on both sides.
            int boxWidth = Math.min(Math.max(list.get_width(), width), width * 3 / 2);
            value.set_x(centerX - boxWidth / 2 - xIn(value.getParent(), list));
            value.set_y(top - yIn(value.getParent(), list));
            value.set_width(boxWidth);
            value.set_height(height);
            value.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_CENTER);
            value.set_alignmentVertical(stockValue.get_alignmentVertical());
            value.set_baselineOffset(stockValue.get_baselineOffset());
            Insets padding = stockValue.get_padding();
            int side = padding == null ? 0 : Math.min(padding.left, padding.right);
            if (padding != null)
                value.set_padding(new Insets(padding.top, side, padding.bottom, side));
            value.set_shorten(false);
            if (stockValue.get_colorForeground() != null)
                value.set_colorForeground(stockValue.get_colorForeground());
            FontAttribs font = stockValue.get_font() == null ? null : new FontAttribs(stockValue.get_font());
            if (font != null) {
                // Seven-segment digits are narrow (the unit's font: 541/1000 em, point 159/1000):
                // 12.10 and four RPM digits fit the value box at the stock size. The plain UI digits
                // of longer readings get three quarters of it.
                if (segmentLook(stockValue))
                    font.setSize(SevenSegment.fittingSize(gauge, font.getSize(), boxWidth - 2 * side));
                else if (longReading(gauge))
                    font.setSize(Math.max(10, font.getSize() * 3 / 4));
                value.set_font(font);
            }
            String segments = segments(data, list, value, stockValue);

            // Icon (and the unit text of gauges without an icon) go centred under the value, at
            // the height of the stock icon, or just below the value when no stock icon fits.
            // The stock icons sit centred under their value on every tube; an image elsewhere
            // in the entry (small side tubes) is not the icon.
            int markCenterX = centerX;
            int markCenterY;
            if (stockIcon != null)
                markCenterY = yIn(stockIcon, donor) + offsetY + stockIcon.get_height() / 2;
            else
                markCenterY = top + height + 2 + 27;
            // The stock icon is a child of the gauge (Instruments), like the value. The gauge paints
            // its children scaled to its size (AbstractInstrumentsUI: own width / skin background
            // width), so on the smaller side tubes an icon left on the list item is drawn unscaled,
            // too big and off centre. Put the icon into the value's container, as the stock one is.
            WidgetModel icon = ownIcon(list);
            String host = "list";
            if (icon != null) {
                ContainerModel parent = value.getParent() instanceof ContainerModel
                        ? (ContainerModel) value.getParent() : null;
                if (parent != null && parent != list && parent instanceof Container
                        && icon instanceof AbstractWidget && moveInto(list, (AbstractWidget) icon, (Container) parent))
                    host = parent.get_name();
                int iconX = Math.max(0, markCenterX - icon.get_width() / 2);
                int iconY = stockIcon != null ? Math.max(0, markCenterY - icon.get_height() / 2)
                        : clamp(markCenterY - icon.get_height() / 2, 0, list.get_height() - icon.get_height());
                WidgetModel iconParent = icon.getParent();
                icon.set_x(iconX - xIn(iconParent, list));
                icon.set_y(iconY - yIn(iconParent, list));
            }
            if (unit != null && gauge.icon == null) {
                int unitWidth = Math.max(unit.get_width(), boxWidth);
                unit.set_width(unitWidth);
                unit.set_x(markCenterX - unitWidth / 2 - xIn(unit.getParent(), list));
                int unitTop = clamp(markCenterY - unit.get_height() / 2, top + height, list.get_height() - unit.get_height());
                unit.set_y(unitTop - yIn(unit.getParent(), list));
                unit.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_CENTER);
            }

            once("STYLE " + gauge.name + " " + list.get_width() + "x" + list.get_height(),
                    "GAUGES STYLE gauge=" + gauge.name + " donor=" + donor.get_name()
                    + " items=" + names(stock)
                    + " list=" + list.get_width() + "x" + list.get_height()
                    + " donorList=" + donor.get_width() + "x" + donor.get_height()
                    + " stockValue=" + box(stockValue, donor) + " font=" + stockValue.get_font()
                    + " align=" + stockValue.get_alignmentHorizontal() + "/" + stockValue.get_alignmentVertical()
                    + " pad=" + insets(padding) + " base=" + stockValue.get_baselineOffset()
                    + " stockIcon=" + (stockIcon == null ? "none" : stockIcon.get_name() + "@" + box(stockIcon, donor))
                    + " images=" + images(donor)
                    + " before=" + before
                    + " after=" + box(value, list) + " font=" + value.get_font()
                    + (icon == null ? "" : " icon=" + box(icon, list) + " iconHost=" + host)
                    + (unit == null ? "" : " unit=" + box(unit, list))
                    + " segments=" + segments);
        } catch (RuntimeException e) {
            once("STYLE_FAILED " + gauge.name, "GAUGES STYLE_FAILED gauge=" + gauge.name + " " + e);
        } catch (LinkageError e) {
            once("STYLE_FAILED " + gauge.name, "GAUGES STYLE_FAILED gauge=" + gauge.name + " " + e);
        }
    }

    static boolean longReading(Gauge gauge) {
        return gauge == Gauge.BATTERY || gauge == Gauge.RPM;
    }

    // Seven-segment look: the value label of each styled clone, with its "888" background label
    // (or null) and the stock value / background labels that show whether the skin uses the
    // seven-segment characters.
    private static final WeakHashMap SEGMENTS = new WeakHashMap();

    private static String segments(CloneData data, ListItem list, TextAreaModel value, TextAreaModel stockValue) {
        TextAreaModel stockBackground = background(stockValue);
        TextAreaModel back = cloneBackground(data, value);
        String result;
        if (back == null) {
            result = "no-background";
        } else if (!paintsBefore(back, value)) {
            result = "background-above-value";
            back = null;
        } else {
            back.set_x(xIn(value, list) - xIn(back.getParent(), list));
            back.set_y(yIn(value, list) - yIn(back.getParent(), list));
            back.set_width(value.get_width());
            back.set_height(value.get_height());
            back.set_alignmentHorizontal(value.get_alignmentHorizontal());
            back.set_alignmentVertical(value.get_alignmentVertical());
            back.set_baselineOffset(value.get_baselineOffset());
            back.set_padding(value.get_padding());
            back.set_shorten(false);
            if (value.get_font() != null) back.set_font(new FontAttribs(value.get_font()));
            if (stockBackground != null && stockBackground.get_colorForeground() != null)
                back.set_colorForeground(stockBackground.get_colorForeground());
            back.set_text("");
            result = "background=" + box(back, list);
        }
        synchronized (SEGMENTS) {
            SEGMENTS.put(value, new TextAreaModel[] {back, stockValue, stockBackground});
        }
        return result + " stockBackground=" + (stockBackground == null ? "none" : "'" + hex(stockBackground.get_text()) + "'");
    }

    /**
     * Sport text of an added value in the stock seven-segment look, or null to keep the plain
     * text: the value was not styled from a stock entry, or neither the stock entry's texts
     * nor its font show the seven-segment characters.
     */
    static String sevenSegment(Gauge gauge, int raw, boolean fahrenheit, TextAreaModel value) {
        TextAreaModel[] labels;
        synchronized (SEGMENTS) {
            labels = (TextAreaModel[]) SEGMENTS.get(value);
        }
        if (labels == null) return null;
        TextAreaModel back = labels[0];
        TextAreaModel stockValue = labels[1];
        TextAreaModel stockBackground = labels[2];
        String why = segmentReason(stockValue, stockBackground);
        if (why == null) {
            if (back != null && back.get_text() != null && back.get_text().length() > 0) back.set_text("");
            once("SEGMENTS_OFF " + gauge.name, "GAUGES SEGMENTS_OFF gauge=" + gauge.name
                    + " stockValue='" + hex(stockValue.get_text()) + "' font=" + stockValue.get_font());
            return null;
        }
        String digits = SevenSegment.text(gauge, raw, fahrenheit);
        if (back != null) {
            String unlit = SevenSegment.background(digits);
            if (!unlit.equals(back.get_text())) back.set_text(unlit);
        }
        once("SEGMENTS " + gauge.name + " " + (raw < 0), "GAUGES SEGMENTS gauge=" + gauge.name + " by=" + why
                + " value='" + hex(digits) + "' background=" + (back == null ? "none" : "'" + hex(back.get_text()) + "'"));
        return digits;
    }

    // Why the stock entry counts as seven-segment (null: it does not).
    private static String segmentReason(TextAreaModel stockValue, TextAreaModel stockBackground) {
        if (stockBackground != null && SevenSegment.isSegments(stockBackground.get_text())) return "stockBackground";
        if (SevenSegment.isSegments(stockValue.get_text())) return "stockValue";
        return vwFont(stockValue.get_font()) ? "font" : null;
    }

    static boolean segmentLook(TextAreaModel stockValue) {
        return segmentReason(stockValue, background(stockValue)) != null;
    }

    private static boolean vwFont(FontAttribs font) {
        return font != null && font.getName() != null && font.getName().startsWith("VWThesis_MIB");
    }

    private static boolean isBackgroundName(String name) {
        return name != null && name.endsWith("_Value_Background");
    }

    // The stock "888" label: a sibling of the stock value.
    private static TextAreaModel background(TextAreaModel value) {
        WidgetModel parent = value.getParent();
        if (!(parent instanceof ContainerModel)) return null;
        WidgetModel[] siblings = ((ContainerModel) parent).getChildren();
        for (int i = 0; siblings != null && i < siblings.length; i++)
            if (siblings[i] != value && siblings[i] instanceof TextAreaModel && isBackgroundName(siblings[i].get_name()))
                return (TextAreaModel) siblings[i];
        return null;
    }

    private static TextAreaModel cloneBackground(CloneData data, TextAreaModel value) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isBackgroundName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return background(value);
    }

    // Children paint in array order: the background must come before the value in one container.
    private static boolean paintsBefore(WidgetModel first, WidgetModel second) {
        if (first.getParent() != second.getParent() || !(first.getParent() instanceof ContainerModel)) return false;
        WidgetModel[] children = ((ContainerModel) first.getParent()).getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            if (children[i] == first) return true;
            if (children[i] == second) return false;
        }
        return false;
    }

    private static String hex(String text) {
        StringBuffer out = new StringBuffer();
        for (int i = 0; text != null && i < text.length() && i < 24; i++) {
            if (i > 0) out.append(' ');
            out.append(Integer.toHexString(text.charAt(i)));
        }
        return out.toString();
    }

    static ListItemModel donor(WidgetModel[] stock) {
        ListItemModel best = null;
        int bestRank = Integer.MAX_VALUE;
        for (int i = 0; stock != null && i < stock.length; i++) {
            if (!(stock[i] instanceof ListItemModel)) continue;
            ListItemModel item = (ListItemModel) stock[i];
            int rank = rank(item.get_name());
            if (rank < bestRank && findValue(item) != null) {
                best = item;
                bestRank = rank;
            }
        }
        return best;
    }

    // Engine oil first, then coolant, then any other temperature entry.
    private static int rank(String name) {
        if (name == null) return Integer.MAX_VALUE;
        String lower = name.toLowerCase(Locale.ENGLISH);
        if (lower.startsWith("listitem_")) lower = lower.substring(9);
        if (lower.startsWith("oiltemp") || lower.startsWith("engineoiltemp")) return 0;
        if (lower.startsWith("coolant") || lower.startsWith("watertemp") || lower.startsWith("coolingwatertemp")) return 1;
        if (lower.indexOf("temp") >= 0) return 2;
        return Integer.MAX_VALUE;
    }

    private static boolean isValueName(String name) {
        return "TextLabel_Value".equals(name) || "TextArea_Value".equals(name);
    }

    private static boolean isUnitName(String name) {
        return "TextLabel_Unit".equals(name) || "TextArea_Unit".equals(name);
    }

    private static TextAreaModel cloneValue(CloneData data) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isValueName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return null;
    }

    private static TextAreaModel cloneUnit(CloneData data) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isUnitName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return null;
    }

    static TextAreaModel findValue(ContainerModel container) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof TextAreaModel && isValueName(child.get_name())) return (TextAreaModel) child;
            if (child instanceof ContainerModel) {
                TextAreaModel nested = findValue((ContainerModel) child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    // Same filters as GaugeIcon.stockIcon, searched in the stock entry's widget tree, and only
    // images centred under the stock value (within a quarter of its width) count.
    static StaticImageModel findIcon(ContainerModel donor, TextAreaModel value) {
        StaticImageModel[] best = new StaticImageModel[1];
        int[] bestScore = {Integer.MIN_VALUE};
        int[] place = {
            xIn(value, donor) + value.get_width() / 2,
            Math.max(12, value.get_width() / 4),
            yIn(value, donor) + value.get_height() / 2,
        };
        findIcon(donor, donor, place, best, bestScore);
        return best[0];
    }

    private static void findIcon(ContainerModel donor, ContainerModel container, int[] place,
                                 StaticImageModel[] best, int[] bestScore) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof StaticImageModel) {
                StaticImageModel image = (StaticImageModel) child;
                int width = image.get_width();
                int height = image.get_height();
                if (width < 12 || height < 12 || width > 108 || height > 108 || image.get_image() == null) continue;
                String lower = image.get_name() == null ? "" : image.get_name().toLowerCase(Locale.ENGLISH);
                if (lower.indexOf("background") >= 0 || lower.indexOf("shadow") >= 0
                        || lower.indexOf("needle") >= 0 || lower.indexOf("scale") >= 0) continue;
                int score = -Math.abs(width - 54) - Math.abs(height - 54);
                if (lower.indexOf("icon") >= 0 || lower.indexOf("symbol") >= 0
                        || lower.indexOf("unit") >= 0 || lower.indexOf("picto") >= 0) score += 200;
                if (score < -50) continue;
                if (Math.abs(xIn(image, donor) + width / 2 - place[0]) > place[1]
                        || yIn(image, donor) + height / 2 <= place[2]) continue;
                if (score > bestScore[0]) {
                    best[0] = image;
                    bestScore[0] = score;
                }
            } else if (child instanceof ContainerModel) {
                findIcon(donor, (ContainerModel) child, place, best, bestScore);
            }
        }
    }

    // Detach the icon from the list item first: setChildren clears the parent of every widget
    // of the previous array, so attaching to the new container must come last.
    static boolean moveInto(ListItem list, AbstractWidget icon, Container host) {
        WidgetModel[] children = list.getChildren();
        int index = -1;
        for (int i = 0; children != null && i < children.length; i++)
            if (children[i] == icon) index = i;
        if (index < 0) return false;
        WidgetModel[] rest = new WidgetModel[children.length - 1];
        System.arraycopy(children, 0, rest, 0, index);
        System.arraycopy(children, index + 1, rest, index, children.length - index - 1);
        list.setChildren(rest);
        WidgetModel[] hosted = host.getChildren();
        int count = hosted == null ? 0 : hosted.length;
        WidgetModel[] combined = new WidgetModel[count + 1];
        if (count > 0) System.arraycopy(hosted, 0, combined, 0, count);
        combined[count] = icon;
        host.setChildren(combined);
        return true;
    }

    private static WidgetModel ownIcon(ListItem list) {
        WidgetModel[] children = list.getChildren();
        for (int i = 0; children != null && i < children.length; i++)
            if (children[i] instanceof GaugeIcon) return children[i];
        return null;
    }

    // Position of a widget relative to an ancestor (0 for the ancestor itself or null).
    static int xIn(WidgetModel widget, WidgetModel root) {
        int x = 0;
        while (widget != null && widget != root) {
            x += widget.get_x();
            widget = widget.getParent();
        }
        return x;
    }

    static int yIn(WidgetModel widget, WidgetModel root) {
        int y = 0;
        while (widget != null && widget != root) {
            y += widget.get_y();
            widget = widget.getParent();
        }
        return y;
    }

    private static int clamp(int v, int min, int max) {
        if (max < min) max = min;
        return Math.max(min, Math.min(max, v));
    }

    private static String box(WidgetModel w, WidgetModel root) {
        return xIn(w, root) + "," + yIn(w, root) + "," + w.get_width() + "x" + w.get_height();
    }

    private static String insets(Insets i) {
        return i == null ? "null" : i.top + "/" + i.left + "/" + i.bottom + "/" + i.right;
    }

    private static String names(WidgetModel[] stock) {
        StringBuffer out = new StringBuffer("[");
        for (int i = 0; stock != null && i < stock.length; i++) {
            if (i > 0) out.append(',');
            out.append(stock[i] == null ? "null" : stock[i].get_name());
        }
        return out.append(']').toString();
    }

    private static String images(ContainerModel container) {
        StringBuffer out = new StringBuffer("[");
        images(container, container, out);
        return out.append(']').toString();
    }

    private static void images(ContainerModel root, ContainerModel container, StringBuffer out) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof StaticImageModel) {
                if (out.length() > 1) out.append(',');
                out.append(child.get_name()).append('@').append(box(child, root));
            } else if (child instanceof ContainerModel) {
                images(root, (ContainerModel) child, out);
            }
        }
    }

    // One line per widget of the stock entry / clone, once per entry and size: shows which
    // widget draws the stock digits and the icon.
    private static void logTree(String kind, ContainerModel root) {
        String key = kind + " " + root.get_name() + " " + root.get_width() + "x" + root.get_height();
        synchronized (SportStyle.class) {
            if (LOGGED.put(key, Boolean.TRUE) != null) return;
        }
        GaugeDecoration.log("GAUGES " + key + " class=" + root.getClass().getName());
        logTree(kind, root, root, 1);
    }

    private static void logTree(String kind, ContainerModel root, ContainerModel container, int depth) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child == null) continue;
            String cls = child.getClass().getName();
            cls = cls.substring(cls.lastIndexOf('.') + 1);
            StringBuffer line = new StringBuffer("GAUGES ").append(kind).append(' ').append(root.get_name())
                    .append(" d=").append(depth).append(' ').append(cls).append(' ').append(child.get_name())
                    .append('@').append(box(child, root)).append(" vis=").append(child.is_visible())
                    .append(" a=").append(child.get_alpha());
            if (child instanceof TextAreaModel) {
                TextAreaModel text = (TextAreaModel) child;
                line.append(" font=").append(text.get_font()).append(" align=")
                        .append(text.get_alignmentHorizontal()).append(" text='").append(text.get_text()).append('\'')
                        .append(' ').append(textStyle(text));
            }
            GaugeDecoration.log(line.toString());
            if (child instanceof ContainerModel && depth < 4)
                logTree(kind, root, (ContainerModel) child, depth + 1);
        }
    }

    // Everything besides the font that could make the stock digits look like seven segments.
    static String textStyle(TextAreaModel text) {
        StringBuffer out = new StringBuffer("styles=");
        int[] styles = text.get_fontStyles();
        if (styles == null) {
            out.append("null");
        } else {
            out.append('[');
            for (int i = 0; i < styles.length; i++) {
                if (i > 0) out.append(',');
                out.append(styles[i]);
            }
            out.append(']');
        }
        return out.append(" styling=").append(text.is_textStylingEnabled())
                .append(" fg=").append(text.get_colorForeground())
                .append(" bg=").append(text.get_colorBackground())
                .append(" bevel=").append(text.get_bevelEnabled()).append('/').append(text.get_bevelDepth())
                .toString();
    }

    // Runtime text of a stock temperature value and its background ("888") label, once per entry
    // and tube size, with the character codes: shows how the stock digits get their look.
    static void logStockText(ListItemModel item, TextAreaModel value) {
        String text = value.get_text();
        if (!meaningful(text)) return;
        String key = "STOCK_TEXT " + item.get_name() + " " + item.get_width() + "x" + item.get_height();
        synchronized (SportStyle.class) {
            if (LOGGED.put(key, Boolean.TRUE) != null) return;
        }
        StringBuffer line = new StringBuffer("GAUGES ").append(key).append(' ').append(describe(value));
        WidgetModel parent = value.getParent();
        if (parent instanceof ContainerModel) {
            WidgetModel[] siblings = ((ContainerModel) parent).getChildren();
            for (int i = 0; siblings != null && i < siblings.length; i++) {
                WidgetModel sibling = siblings[i];
                if (sibling != value && sibling instanceof TextAreaModel && sibling.get_name() != null
                        && sibling.get_name().endsWith("_Background"))
                    line.append(" | ").append(describe((TextAreaModel) sibling));
            }
        }
        GaugeDecoration.log(line.toString());
    }

    private static boolean meaningful(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '0' && c <= '9') || c > 0x7e) return true;
        }
        return false;
    }

    private static String describe(TextAreaModel text) {
        String value = text.get_text();
        return text.get_name() + " text='" + value + "' hex=" + hex(value) + " vis=" + text.is_visible()
                + " a=" + text.get_alpha() + " font=" + text.get_font() + " " + textStyle(text);
    }

    private static synchronized void once(String key, String message) {
        if (LOGGED.put(key, Boolean.TRUE) == null) GaugeDecoration.log(message);
    }
}
