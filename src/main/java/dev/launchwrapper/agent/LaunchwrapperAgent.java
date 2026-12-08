package dev.launchwrapper.agent;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

public final class LaunchwrapperAgent {
    private static volatile boolean launchPatched;
    private static volatile boolean loaderPatched;

    public static void premain(String args, Instrumentation instrumentation) {
        instrumentation.addTransformer(new Transformer(), false);
        System.err.println("[LaunchwrapperAgent] Installed; waiting for LaunchWrapper classes.");
    }

    private static final class Transformer implements ClassFileTransformer {
        @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                ProtectionDomain domain, byte[] bytes) {
            if ("net/minecraft/launchwrapper/Launch".equals(name)) return patchLaunch(bytes);
            if ("net/minecraft/launchwrapper/LaunchClassLoader".equals(name)) return patchLoader(bytes);
            if ("net/minecraftforge/registries/ObjectHolderRef$FinalFieldHelper".equals(name))
                return patchForgeReflectionLookup(bytes);
            if ("net/minecraftforge/common/util/EnumHelper".equals(name))
                return patchForgeReflectionLookup(bytes);
            return null;
        }

        private byte[] patchForgeReflectionLookup(byte[] bytes) {
            ClassNode node = read(bytes);
            boolean changed = false;
            boolean overrideAccessorEnabled = false;
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (!(insn instanceof LdcInsnNode)) continue;
                    LdcInsnNode constant = (LdcInsnNode) insn;
                    if (!(constant.cst instanceof String)) continue;
                    if ("sun.reflect.ReflectionFactory".equals(constant.cst)) {
                        constant.cst = "jdk.internal.reflect.ReflectionFactory";
                        changed = true;
                    } else if ("sun.reflect.FieldAccessor".equals(constant.cst)) {
                        constant.cst = "jdk.internal.reflect.FieldAccessor";
                        changed = true;
                    } else if ("sun.reflect.ConstructorAccessor".equals(constant.cst)) {
                        constant.cst = "jdk.internal.reflect.ConstructorAccessor";
                        changed = true;
                    }
                }

                boolean fieldSetter = "setField".equals(method.name)
                        || "setFailsafeFieldValue".equals(method.name);
                if (!fieldSetter) continue;
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (!(insn instanceof MethodInsnNode)) continue;
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (call.getOpcode() != Opcodes.INVOKESTATIC || !"java/lang/Boolean".equals(call.owner)
                            || !"valueOf".equals(call.name) || !"(Z)Ljava/lang/Boolean;".equals(call.desc)) continue;
                    AbstractInsnNode boolValue = previousReal(insn.getPrevious());
                    if (boolValue != null && boolValue.getOpcode() == Opcodes.ICONST_0) {
                        method.instructions.set(boolValue, new InsnNode(Opcodes.ICONST_1));
                        overrideAccessorEnabled = true;
                    }
                }
            }
            if (!changed) throw new IllegalStateException("Forge reflection lookup strings not found");
            if (!overrideAccessorEnabled)
                throw new IllegalStateException("Forge final-field accessor override argument not found");
            System.err.println("[LaunchwrapperAgent] Redirected Forge reflection lookups and enabled final-field accessors.");
            return write(node);
        }

        private byte[] patchLaunch(byte[] bytes) {
            ClassNode node = read(bytes);
            for (MethodNode method : node.methods) {
                if ("<init>".equals(method.name) && "()V".equals(method.desc)) {
                    method.instructions.clear();
                    method.tryCatchBlocks.clear();
                    method.localVariables = null;
                    method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    method.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,
                            "java/lang/Object", "<init>", "()V", false));
                    method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                            "dev/launchwrapper/agent/AgentSupport", "initializeLaunch",
                            "(Ljava/lang/Object;)V", false));
                    method.instructions.add(new InsnNode(Opcodes.RETURN));
                    method.maxStack = 1;
                    method.maxLocals = 1;
                    launchPatched = true;
                    System.err.println("[LaunchwrapperAgent] Patched Launch constructor.");
                    return write(node);
                }
            }
            throw new IllegalStateException("LaunchWrapper Launch() constructor not found");
        }

        private byte[] patchLoader(byte[] bytes) {
            ClassNode node = read(bytes);
            boolean changed = false;
            for (MethodNode method : node.methods) {
                if (!"<init>".equals(method.name) || !"([Ljava/net/URL;)V".equals(method.desc)) continue;
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; ) {
                    AbstractInsnNode next = insn.getNext();
                    if (insn instanceof MethodInsnNode) {
                        MethodInsnNode call = (MethodInsnNode) insn;
                        if (call.getOpcode() == Opcodes.INVOKESPECIAL && "java/net/URLClassLoader".equals(call.owner)
                                && "<init>".equals(call.name) && "([Ljava/net/URL;Ljava/lang/ClassLoader;)V".equals(call.desc)) {
                            AbstractInsnNode parent = previousReal(insn.getPrevious());
                            if (parent == null || parent.getOpcode() != Opcodes.ACONST_NULL)
                                throw new IllegalStateException("Expected null URLClassLoader parent in LaunchClassLoader");
                            method.instructions.set(parent, new MethodInsnNode(Opcodes.INVOKESTATIC,
                                    "dev/launchwrapper/agent/AgentSupport", "platformParent",
                                    "()Ljava/lang/ClassLoader;", false));
                            changed = true;
                            break;
                        }
                    }
                    insn = next;
                }
            }
            if (!changed) throw new IllegalStateException("LaunchClassLoader(URL[]) parent constructor not found");
            loaderPatched = true;
            System.err.println("[LaunchwrapperAgent] Patched LaunchClassLoader platform parent.");
            return write(node);
        }

        private AbstractInsnNode previousReal(AbstractInsnNode n) {
            while (n != null && (n.getType() == AbstractInsnNode.LABEL || n.getType() == AbstractInsnNode.LINE
                    || n.getType() == AbstractInsnNode.FRAME)) n = n.getPrevious();
            return n;
        }
        private ClassNode read(byte[] bytes) { ClassNode n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
        private byte[] write(ClassNode node) {
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        }
    }
}
