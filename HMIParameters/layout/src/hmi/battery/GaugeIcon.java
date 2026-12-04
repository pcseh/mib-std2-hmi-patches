package hmi.battery;

import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.Rectangle;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.ImageFormat;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.models.ContainerModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.ViewModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.ui.AbstractWidgetUI;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Hashtable;

final class GaugeIcon extends AbstractWidget {
    private static final int SIZE = 54;
    private static final Hashtable IMAGES = new Hashtable();
    private static final Hashtable FAILURES = new Hashtable();
    private static final Hashtable DRAWS = new Hashtable();
    private static final Hashtable ATTACHES = new Hashtable();
    private String icon;
    private final String placement;
    private BufferImage image;

    private GaugeIcon(ListItem list, String name, CloneData data) throws IOException {
        int size = Math.min(SIZE, Math.min(list.get_width(), list.get_height()));
        if (size <= 0) size = SIZE;
        int x = Math.max(0, (list.get_width() - size) / 2);
        StaticImageModel anchor = stockIcon(data, list);
        int y;
        if (anchor == null) {
            y = Math.max(0, GaugeDecoration.belowValue(list, data, size) - 13);
            placement = "screenshot-offset";
        } else {
            int centerY = yInList(anchor, list) + anchor.get_height() / 2;
            y = Math.max(0, centerY - size / 2);
            if (list.get_height() > 0) y = Math.min(y, Math.max(0, list.get_height() - size));
            placement = anchor.get_name();
        }
        init(false, 255, true, null, true, size, false, "GaugeIcon", 0, new Insets(), true, size, x, y);
        image = load(name);
        icon = name;
        setUI(new Glyph());
    }

    private static StaticImageModel stockIcon(CloneData data, ListItem list) {
        StaticImageModel best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 1; i < data.widgets.length; i++) {
            if (!(data.widgets[i] instanceof StaticImageModel)) continue;
            StaticImageModel image = (StaticImageModel) data.widgets[i];
            int width = image.get_width();
            int height = image.get_height();
            if (width < 12 || height < 12 || width > 108 || height > 108 || image.get_image() == null) continue;
            String name = image.get_name();
            String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ENGLISH);
            if (lower.indexOf("background") >= 0 || lower.indexOf("shadow") >= 0
                    || lower.indexOf("needle") >= 0 || lower.indexOf("scale") >= 0) continue;
            int score = -Math.abs(width - SIZE) - Math.abs(height - SIZE);
            if (lower.indexOf("icon") >= 0 || lower.indexOf("symbol") >= 0
                    || lower.indexOf("unit") >= 0 || lower.indexOf("picto") >= 0) score += 200;
            if (score < -50 || yInList(image, list) + height > list.get_height()) continue;
            if (score > bestScore) {
                best = image;
                bestScore = score;
            }
        }
        return best;
    }

    private static int yInList(WidgetModel widget, ListItem list) {
        int y = 0;
        while (widget != null && widget != list) {
            y += widget.get_y();
            widget = widget.getParent();
        }
        return y;
    }

    static void attach(ListItem list, String name, boolean master, CloneData data) {
        try {
            GaugeIcon icon = new GaugeIcon(list, name, data);
            GaugeDecoration.addChild(list, icon, master);
            attached(icon, list);
        } catch (IOException e) {
            report("ATTACH_FAILED", name, e);
        } catch (RuntimeException e) {
            report("ATTACH_FAILED", name, e);
        } catch (LinkageError e) {
            report("ATTACH_FAILED", name, e);
        }
    }

    static void update(ListItem list, String name) {
        GaugeIcon widget = find(list);
        if (widget == null || name.equals(widget.icon)) return;
        try {
            BufferImage loaded = load(name);
            widget.image = loaded;
            widget.icon = name;
            widget.repaint();
        } catch (IOException e) {
            report("UPDATE_FAILED", name, e);
        } catch (RuntimeException e) {
            report("UPDATE_FAILED", name, e);
        } catch (LinkageError e) {
            report("UPDATE_FAILED", name, e);
        }
    }

    // On Sport the icon lives in the gauge container next to the value (SportStyle), elsewhere
    // directly on the list item.
    static GaugeIcon find(ContainerModel container) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            if (children[i] instanceof GaugeIcon) return (GaugeIcon) children[i];
            if (children[i] instanceof ContainerModel) {
                GaugeIcon nested = find((ContainerModel) children[i]);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static synchronized BufferImage load(String name) throws IOException {
        BufferImage cached = (BufferImage) IMAGES.get(name);
        if (cached != null) return cached;

        ByteBuffer buffer = IconPixels.buffer(name);
        long id = 0x484D495000000000L | (name.hashCode() & 0xffffffffL);
        BufferImage image = new BufferImage(id, buffer, ImageFormat.FORMAT_RGBA8, SIZE, SIZE, false);
        IMAGES.put(name, image);
        GaugeDecoration.log("ICON_READY " + name);
        return image;
    }

    private static synchronized void report(String stage, String name, Throwable error) {
        String key = stage + " " + name;
        if (FAILURES.put(key, Boolean.TRUE) == null) {
            GaugeDecoration.log("ICON_" + key + " " + error);
        }
    }

    private static synchronized void attached(GaugeIcon icon, ListItem list) {
        String key = icon.icon + " " + list.get_width() + "x" + list.get_height();
        if (ATTACHES.put(key, Boolean.TRUE) == null) {
            GaugeDecoration.log("ICON_ATTACHED " + key + " at=" + icon.get_x() + "," + icon.get_y()
                    + " anchor=" + icon.placement);
        }
    }

    private static synchronized void drawn(String name) {
        if (DRAWS.put(name, Boolean.TRUE) == null) {
            GaugeDecoration.log("ICON_DRAWN " + name);
        }
    }

    private static final class Glyph extends AbstractWidgetUI {
        private ImageDrawable drawable;
        private BufferImage current;
        private BufferImage failed;

        public void paint(Graphics3D graphics, ViewModel view, WidgetModel widget,
                          Rectangle clip, Rectangle bounds, float alpha) {
            GaugeIcon icon = (GaugeIcon) widget;
            BufferImage image = icon.image;
            if (alpha <= 0 || image == failed) return;

            try {
                if (drawable == null) drawable = graphics.getDrawableManager().createImageDrawable();
                if (current != image) {
                    drawable.setImage(image);
                    drawable.setSourceWidth(image.getWidth());
                    drawable.setSourceHeight(image.getHeight());
                    current = image;
                }
                drawable.setDestinationWidth(widget.get_width());
                drawable.setDestinationHeight(widget.get_height());
                drawable.setColor(Color.WHITE.getCurrentColor());
                drawable.setAlpha(alpha);
                drawable.draw();
                drawn(icon.icon);
            } catch (RuntimeException e) {
                failed = image;
                report("DRAW_FAILED", icon.icon, e);
            } catch (LinkageError e) {
                failed = image;
                report("DRAW_FAILED", icon.icon, e);
            }
        }

        public void deInit() {
            if (drawable != null) {
                drawable.dispose();
                drawable = null;
            }
            current = null;
            failed = null;
            super.deInit();
        }
    }
}
