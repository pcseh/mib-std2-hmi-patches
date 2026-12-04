import java.nio.file.Files;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

public final class PatchGaugeLayout implements Opcodes {
    private static final String SLOT = "hmi/battery/BatteryUI$Slot";
    private static final String UI = "hmi/battery/BatteryUI";
    private static final String ICON = "hmi/battery/GaugeIcon";
    private static final String GAUGE = "hmi/battery/Gauge";
    private static final String PRESENTATION = "hmi/battery/GaugePresentation";
    private static final String DECOR = "hmi/battery/GaugeDecoration";
    private static final String DATA = "Lde/vw/mib/view/internal/CloneData;";
    private static final String LIST = "Lde/vw/mib/widgets/ListItem;";
    private static final String FLOW = "de/vw/mib/widgets/FlowList";

    public static void main(String[] args) throws Exception {
        Path out = Paths.get(args[1], SLOT + ".class");
        try (JarFile input = new JarFile(args[0])) {
            ClassReader reader = new ClassReader(input.getInputStream(input.getJarEntry(SLOT + ".class")));
            ClassNode node = new ClassNode(ASM5);
            reader.accept(node, ClassReader.SKIP_DEBUG);
            require(node.version == V1_3, "Unexpected class version");
            int count = 0;
            for (MethodNode method : node.methods) {
                if (method.name.equals("make")) {
                    patchMake(method);
                    count++;
                } else if (method.name.equals("paint") && method.desc.equals("(" + DATA + "J)V")) {
                    patchPaint(method);
                    count++;
                } else if (method.name.equals("refresh") && method.desc.equals("(J)V")) {
                    patchRefresh(method);
                    count++;
                }
            }
            require(count == 3, "Missing methods");
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            Files.createDirectories(out.getParent());
            Files.write(out, writer.toByteArray());
        }
        patchOffroadSelection(Paths.get(args[2]), Paths.get(args[1]));
    }

    private static void patchOffroadSelection(Path firmware, Path classes) throws Exception {
        String entry = FLOW + ".class";
        ClassNode node = new ClassNode(ASM5);
        try (JarFile input = new JarFile(firmware.toFile());
                InputStream stream = input.getInputStream(input.getJarEntry(entry))) {
            new ClassReader(stream).accept(node, ClassReader.SKIP_FRAMES);
        }
        require(node.version == V1_5 && node.signature == null && node.name.equals(FLOW),
                "Unexpected stock FlowList class format");
        int count = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("set_absSelectedIndex") || !method.desc.equals("(I)V"))
                continue;
            InsnList patch = new InsnList();
            patch.add(new VarInsnNode(ALOAD, 0));
            patch.add(new VarInsnNode(ILOAD, 1));
            patch.add(new MethodInsnNode(INVOKESTATIC, UI, "offroadSelection", "(L" + FLOW + ";I)I", false));
            patch.add(new VarInsnNode(ISTORE, 1));
            method.instructions.insert(patch);
            count++;
        }
        require(count == 1, "Missing FlowList absolute selection setter");
        node.version = V1_3;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        Path output = classes.resolve(entry);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
    }

    private static void patchMake(MethodNode method) {
        int changed = 0;
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (!(n instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) n;
            if (call.owner.equals(ICON) && call.name.equals("attach")) {
                require(call.desc.equals("(" + LIST + "Ljava/lang/String;Z)V"), "Unexpected icon signature");
                method.instructions.insertBefore(call, new VarInsnNode(ALOAD, 3));
                call.desc = "(" + LIST + "Ljava/lang/String;Z" + DATA + ")V";
                changed++;
            }
            if (call.owner.equals("java/lang/System") && call.name.equals("currentTimeMillis")) {
                AbstractInsnNode data = prev(call);
                AbstractInsnNode owner = prev(data);
                require(isLocal(data, ALOAD, 3) && isLocal(owner, ALOAD, 0), "Unexpected make epilogue");
                LabelNode sport = new LabelNode();
                LabelNode done = new LabelNode();
                InsnList patch = skipSport(sport);
                patch.add(new VarInsnNode(ALOAD, 3));
                patch.add(new VarInsnNode(ALOAD, 1));
                patch.add(new VarInsnNode(ILOAD, 2));
                patch.add(new MethodInsnNode(INVOKESTATIC, DECOR, "attachUnit",
                        "(" + DATA + "L" + GAUGE + ";Z)V", false));
                patch.add(new JumpInsnNode(GOTO, done));
                patch.add(sport);
                // Sport: copy the stock temperature entry's value box, font and icon position.
                patch.add(new VarInsnNode(ALOAD, 0));
                patch.add(new FieldInsnNode(GETFIELD, SLOT, "originalChildren",
                        "[Lde/vw/mib/widgets/models/WidgetModel;"));
                patch.add(new VarInsnNode(ALOAD, 3));
                patch.add(new VarInsnNode(ALOAD, 1));
                patch.add(new MethodInsnNode(INVOKESTATIC, "hmi/battery/SportStyle", "apply",
                        "([Lde/vw/mib/widgets/models/WidgetModel;" + DATA + "L" + GAUGE + ";)V", false));
                patch.add(done);
                method.instructions.insertBefore(owner, patch);
                changed++;
            }
        }
        require(changed == 2, "Missing decoration hooks");
    }

    private static void patchPaint(MethodNode method) {
        int changed = 0;
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (!(n instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) n;
            if (call.owner.equals("de/vw/mib/widgets/models/InstrumentsModel") && call.name.equals("set_value")) {
                require(call.desc.equals("(I)V"), "Unexpected needle method");
                InsnList args = new InsnList();
                args.add(new VarInsnNode(ALOAD, 4));
                args.add(new VarInsnNode(ILOAD, 5));
                args.add(new VarInsnNode(LLOAD, 2));
                method.instructions.insertBefore(call, args);
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, PRESENTATION, "paintNeedle",
                        "(Lde/vw/mib/widgets/models/InstrumentsModel;IL" + GAUGE + ";IJ)V", false));
                changed++;
                continue;
            }
            if (!call.owner.equals(GAUGE)) continue;
            if (call.name.equals("label")) {
                AbstractInsnNode store = next(call);
                require(isLocal(store, ASTORE, 7), "Unexpected unit local");
                LabelNode sport = new LabelNode();
                InsnList patch = skipSport(sport);
                patch.add(new VarInsnNode(ALOAD, 1));
                patch.add(new VarInsnNode(ALOAD, 4));
                patch.add(new VarInsnNode(ALOAD, 7));
                patch.add(new MethodInsnNode(INVOKESTATIC, DECOR, "updateUnit",
                        "(" + DATA + "L" + GAUGE + ";Ljava/lang/String;)V", false));
                patch.add(sport);
                method.instructions.insert(store, patch);
                changed++;
            } else if (call.name.equals("text")) {
                AbstractInsnNode store = next(call);
                require(isLocal(store, ASTORE, 11), "Unexpected value local");
                AbstractInsnNode test = next(next(next(next(store))));
                require(test.getOpcode() == IFNE, "Missing inline unit branch");
                LabelNode writeLabel = ((JumpInsnNode) test).label;
                require(isLocal(next(writeLabel), ALOAD, 11), "Missing text write");
                AbstractInsnNode branch = prev(prev(prev(prev(call))));
                require(branch.getOpcode() == IFEQ, "Missing unit label branch");
                LabelNode unitLabel = ((JumpInsnNode) branch).label;
                AbstractInsnNode oldInlineCode = store.getNext();
                method.instructions.insert(store, new JumpInsnNode(GOTO, writeLabel));
                while (oldInlineCode != unitLabel) {
                    AbstractInsnNode following = oldInlineCode.getNext();
                    method.instructions.remove(oldInlineCode);
                    oldInlineCode = following;
                }
                InsnList textArgs = new InsnList();
                textArgs.add(new VarInsnNode(ALOAD, 10));
                addSessionField(textArgs, "sport", "Z");
                textArgs.add(new VarInsnNode(LLOAD, 2));
                method.instructions.insertBefore(call, textArgs);
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, PRESENTATION, "text",
                        "(L" + GAUGE + ";IZLde/vw/mib/widgets/models/TextAreaModel;ZJ)Ljava/lang/String;", false));
                changed++;
            }
        }
        require(changed == 3, "Missing presentation hooks");
    }

    private static void patchRefresh(MethodNode method) {
        InsnList patch = new InsnList();
        patch.add(new VarInsnNode(ALOAD, 0));
        patch.add(new FieldInsnNode(GETFIELD, SLOT, "originalChildren",
                "[Lde/vw/mib/widgets/models/WidgetModel;"));
        addSessionField(patch, "owner", "Lde/vw/mib/view/internal/AbstractViewHandler;");
        patch.add(new MethodInsnNode(INVOKESTATIC, "hmi/battery/StockTemperatures", "refresh",
                "([Lde/vw/mib/widgets/models/WidgetModel;Lde/vw/mib/view/internal/AbstractViewHandler;)V", false));
        method.instructions.insert(patch);
    }

    private static void addSessionField(InsnList code, String field, String descriptor) {
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, SLOT, "this$0", "L" + UI + ";"));
        code.add(new FieldInsnNode(GETFIELD, UI, field, descriptor));
    }

    private static InsnList skipSport(LabelNode label) {
        InsnList code = new InsnList();
        addSessionField(code, "sport", "Z");
        code.add(new JumpInsnNode(IFNE, label));
        return code;
    }

    private static boolean isLocal(AbstractInsnNode node, int opcode, int variable) {
        return node instanceof VarInsnNode && node.getOpcode() == opcode && ((VarInsnNode) node).var == variable;
    }

    private static AbstractInsnNode next(AbstractInsnNode n) {
        do { n = n.getNext(); } while (n != null && n.getOpcode() < 0);
        return n;
    }

    private static AbstractInsnNode prev(AbstractInsnNode n) {
        do { n = n.getPrevious(); } while (n != null && n.getOpcode() < 0);
        return n;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
