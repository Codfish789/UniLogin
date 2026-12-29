package io.github.codfish789.unilogin.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Minimal ASM transformer for Forge 1.12.2: prepends
 * {@code if (LoginDuplicateGuard.shouldAbort(this)) return;} to
 * {@code NetHandlerLoginServer.tryAcceptPlayer} ({@code func_147326_c} / obf {@code b ()V}).
 *
 * <p>Uses {@code COMPUTE_MAXS} ONLY with an explicit {@code F_SAME} frame when the target
 * class uses Java 7+ stack map frames (zero {@code COMPUTE_FRAMES}, zero {@code Class.forName},
 * zero exception-based control flow).</p>
 */
public final class LoginGuardTransformer implements IClassTransformer {

    private static final String TARGET_CLASS = "net.minecraft.server.network.NetHandlerLoginServer";
    private static final String OBF_CLASS = "pc";
    private static final String HOOK_OWNER = "io/github/codfish789/unilogin/coremod/LoginDuplicateGuard";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }
        if (!TARGET_CLASS.equals(name) && !TARGET_CLASS.equals(transformedName)) {
            return basicClass;
        }
        try {
            ClassReader reader = new ClassReader(basicClass);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            int major = node.version & 0xFFFF;
            boolean patched = false;
            boolean obfClass = OBF_CLASS.equals(name);
            for (MethodNode method : node.methods) {
                boolean nameMatch = "func_147326_c".equals(method.name) || "tryAcceptPlayer".equals(method.name)
                        || (obfClass && "b".equals(method.name));
                if (nameMatch && "()V".equals(method.desc)
                        && (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0) {
                    boolean emitFrame = major >= Opcodes.V1_7 || hasFrames(method);
                    LabelNode proceed = new LabelNode();
                    InsnList insn = new InsnList();
                    insn.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    insn.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER, "shouldAbort",
                            "(Ljava/lang/Object;)Z", false));
                    insn.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
                    insn.add(new InsnNode(Opcodes.RETURN));
                    insn.add(proceed);
                    if (emitFrame) {
                        insn.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                    }
                    method.instructions.insert(insn);
                    patched = true;
                }
            }
            if (!patched) {
                org.apache.logging.log4j.LogManager.getLogger("UniLogin").warn(
                        "UniLogin coremod: tryAcceptPlayer not found in {} (no patch applied)", name);
                return basicClass;
            }
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (Throwable t) {
            org.apache.logging.log4j.LogManager.getLogger("UniLogin").warn(
                    "UniLogin coremod: login guard transform failed ({})", t.toString());
            return basicClass;
        }
    }

    private static boolean hasFrames(MethodNode m) {
        for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n instanceof FrameNode) {
                return true;
            }
        }
        return false;
    }
}
