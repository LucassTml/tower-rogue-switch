import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Rewrites the two Java 21 features the C++ converter does not know, record methods and pattern switches,
 * into plain bytecode. Usage: Desugar &lt;classes in&gt; &lt;classes out&gt;
 */
public final class Desugar implements Opcodes {
    public static void main(String[] a) throws IOException {
        Path in = Path.of(a[0]), out = Path.of(a[1]);
        int n = 0;
        try (var files = Files.walk(in)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) {
                ClassNode c = new ClassNode();
                new ClassReader(Files.readAllBytes(p)).accept(c, 0);
                n += rewrite(c);
                // Attributes newer than the converter; nothing at run time looks at them.
                c.permittedSubclasses = null;
                c.recordComponents = null;
                c.nestHostClass = null;
                c.nestMembers = null;
                c.access &= ~ACC_RECORD;
                ClassWriter w = new ClassWriter(0);
                c.accept(w);
                Path to = out.resolve(in.relativize(p).toString());
                Files.createDirectories(to.getParent());
                Files.write(to, w.toByteArray());
            }
        }
        System.out.println("Rewrote " + n + " record methods and pattern switches");
    }

    private static int rewrite(ClassNode c) {
        List<MethodNode> added = new ArrayList<>();
        for (MethodNode m : c.methods) {
            for (AbstractInsnNode i : m.instructions.toArray()) {
                if (!(i instanceof InvokeDynamicInsnNode d)) continue;
                String owner = d.bsm.getOwner();
                MethodNode helper;
                if (owner.equals("java/lang/runtime/ObjectMethods")) helper = record(c, d, added.size());
                else if (owner.equals("java/lang/runtime/SwitchBootstraps") && d.bsm.getName().equals("typeSwitch")) helper = typeSwitch(d, added.size());
                else if (owner.startsWith("java/lang/runtime/")) throw new IllegalStateException("Unknown bootstrap " + d.bsm + " in " + c.name);
                else continue;
                added.add(helper);
                m.instructions.set(i, new MethodInsnNode(INVOKESTATIC, c.name, helper.name, helper.desc, (c.access & ACC_INTERFACE) != 0));
            }
        }
        c.methods.addAll(added);
        return added.size();
    }

    private static MethodNode typeSwitch(InvokeDynamicInsnNode d, int id) {
        MethodNode m = new MethodNode(ACC_PUBLIC | ACC_STATIC | ACC_SYNTHETIC, "typeSwitch$" + id, d.desc, null, null);
        Label some = new Label();
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitJumpInsn(IFNONNULL, some);
        m.visitInsn(ICONST_M1);
        m.visitInsn(IRETURN);
        m.visitLabel(some);
        m.visitFrame(F_SAME, 0, null, 0, null);
        for (int k = 0; k < d.bsmArgs.length; k++) {
            Label next = new Label();
            m.visitVarInsn(ILOAD, 1);
            m.visitLdcInsn(k);
            m.visitJumpInsn(IF_ICMPGT, next);
            if (d.bsmArgs[k] instanceof Type t) {
                m.visitVarInsn(ALOAD, 0);
                m.visitTypeInsn(INSTANCEOF, t.getInternalName());
            } else if (d.bsmArgs[k] instanceof String s) {
                m.visitLdcInsn(s);
                m.visitVarInsn(ALOAD, 0);
                m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
            } else throw new IllegalStateException("Unknown switch label " + d.bsmArgs[k]);
            m.visitJumpInsn(IFEQ, next);
            m.visitLdcInsn(k);
            m.visitInsn(IRETURN);
            m.visitLabel(next);
            m.visitFrame(F_SAME, 0, null, 0, null);
        }
        m.visitLdcInsn(d.bsmArgs.length);
        m.visitInsn(IRETURN);
        m.visitMaxs(2, 2);
        m.visitEnd();
        return m;
    }

    private static MethodNode record(ClassNode c, InvokeDynamicInsnNode d, int id) {
        MethodNode m = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, "record$" + d.name + "$" + id, d.desc, null, null);
        String[] names = ((String) d.bsmArgs[1]).isEmpty() ? new String[0] : ((String) d.bsmArgs[1]).split(";");
        m.visitCode();
        switch (d.name) {
            case "toString" -> {
                String simple = c.name.substring(Math.max(c.name.lastIndexOf('/'), c.name.lastIndexOf('$')) + 1);
                m.visitTypeInsn(NEW, "java/lang/StringBuilder");
                m.visitInsn(DUP);
                m.visitMethodInsn(INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
                append(m, simple + "[");
                for (int k = 0; k < names.length; k++) {
                    append(m, (k == 0 ? "" : ", ") + names[k] + "=");
                    field(m, 0, (Handle) d.bsmArgs[2 + k]);
                    m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/Object;)Ljava/lang/StringBuilder;", false);
                }
                append(m, "]");
                m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
                m.visitInsn(ARETURN);
            }
            case "hashCode" -> {
                m.visitInsn(ICONST_0);
                for (int k = 0; k < names.length; k++) {
                    m.visitIntInsn(BIPUSH, 31);
                    m.visitInsn(IMUL);
                    field(m, 0, (Handle) d.bsmArgs[2 + k]);
                    m.visitMethodInsn(INVOKESTATIC, "java/util/Objects", "hashCode", "(Ljava/lang/Object;)I", false);
                    m.visitInsn(IADD);
                }
                m.visitInsn(IRETURN);
            }
            case "equals" -> {
                Label no = new Label();
                m.visitVarInsn(ALOAD, 1);
                m.visitTypeInsn(INSTANCEOF, c.name);
                m.visitJumpInsn(IFEQ, no);
                m.visitVarInsn(ALOAD, 1);
                m.visitTypeInsn(CHECKCAST, c.name);
                m.visitVarInsn(ASTORE, 1);
                for (int k = 0; k < names.length; k++) {
                    field(m, 0, (Handle) d.bsmArgs[2 + k]);
                    field(m, 1, (Handle) d.bsmArgs[2 + k]);
                    m.visitMethodInsn(INVOKESTATIC, "java/util/Objects", "equals", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                    m.visitJumpInsn(IFEQ, no);
                }
                m.visitInsn(ICONST_1);
                m.visitInsn(IRETURN);
                m.visitLabel(no);
                m.visitFrame(F_SAME, 0, null, 0, null);
                m.visitInsn(ICONST_0);
                m.visitInsn(IRETURN);
            }
            default -> throw new IllegalStateException(d.name);
        }
        m.visitMaxs(6, 2);
        m.visitEnd();
        return m;
    }

    private static void append(MethodNode m, String s) {
        m.visitLdcInsn(s);
        m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
    }

    /** Pushes a component, boxed: the wrappers' equals and hashCode are exactly what records promise. */
    private static void field(MethodNode m, int local, Handle h) {
        m.visitVarInsn(ALOAD, local);
        m.visitFieldInsn(GETFIELD, h.getOwner(), h.getName(), h.getDesc());
        String box = switch (h.getDesc().charAt(0)) {
            case 'I' -> "Integer";
            case 'J' -> "Long";
            case 'D' -> "Double";
            case 'F' -> "Float";
            case 'Z' -> "Boolean";
            case 'C' -> "Character";
            case 'B' -> "Byte";
            case 'S' -> "Short";
            default -> null;
        };
        if (box != null) m.visitMethodInsn(INVOKESTATIC, "java/lang/" + box, "valueOf", "(" + h.getDesc() + ")Ljava/lang/" + box + ";", false);
    }
}
