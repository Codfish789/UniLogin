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

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GTNH / Java 8-25 safe ASM transformer for the 1.7.10 pre-login duplicate-session guard.
 *
 * <p>Targets {@code net.minecraft.server.management.ServerConfigurationManager} and the unique
 * descriptor {@code (Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;}
 * ({@code allowUserToConnect}). Prepends:</p>
 *
 * <pre>
 *   String refusal = LoginDuplicateGuard.deny(gameProfile);
 *   if (refusal != null) return refusal;
 * </pre>
 *
 * <p>Never uses {@code COMPUTE_FRAMES} and never calls {@code Class.forName}: uses
 * {@code COMPUTE_MAXS} and emits an explicit {@code F_SAME1} frame when the target class carries
 * stack-map frames (Java 7+ / major &ge; 51 or existing frames), keeping all subsequent relative
 * frames valid without touching any other class during transformation.</p>
 */
public final class LoginGuardTransformer implements IClassTransformer {

    private static final String TARGET = "net.minecraft.server.management.ServerConfigurationManager";
    private static final String HOOK_OWNER = "io/github/codfish789/unilogin/server/LoginDuplicateGuard";
    private static final String ALLOW_DESC =
            "(Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;";
    private static final AtomicBoolean LOGGED = new AtomicBoolean(false);

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }
        if (!TARGET.equals(name) && !TARGET.equals(transformedName)) {
            return basicClass;
        }
        try {
            ClassReader cr = new ClassReader(basicClass);
            ClassNode node = new ClassNode();
            cr.accept(node, 0);
            boolean injected = false;
            int major = node.version & 0xFFFF;
            for (MethodNode method : node.methods) {
                if (ALLOW_DESC.equals(method.desc) && !"<init>".equals(method.name)) {
                    boolean needsFrame = major >= Opcodes.V1_7 || hasFrames(method);
                    InsnList insn = new InsnList();
                    // local 2 = GameProfile (0=this, 1=SocketAddress, 2=GameProfile)
                    insn.add(new VarInsnNode(Opcodes.ALOAD, 2));
                    insn.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER, "deny",
                            "(Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;", false));
                    LabelNode proceed = new LabelNode();
                    insn.add(new InsnNode(Opcodes.DUP));
                    insn.add(new JumpInsnNode(Opcodes.IFNULL, proceed));
                    insn.add(new InsnNode(Opcodes.ARETURN));
                    insn.add(proceed);
                    if (needsFrame) {
                        insn.add(new FrameNode(Opcodes.F_SAME1, 0, null, 1, new Object[]{"java/lang/String"}));
                    }
                    insn.add(new InsnNode(Opcodes.POP));
                    method.instructions.insert(insn);
                    injected = true;
                }
            }
            if (!injected) {
                System.out.println("[UniLogin] coremod: allowUserToConnect descriptor not found in "
                        + transformedName + "; duplicate-login pre-guard NOT installed");
                return basicClass;
            }
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(cw);
            byte[] out = cw.toByteArray();
            if (LOGGED.compareAndSet(false, true)) {
                System.out.println("[UniLogin] coremod: pre-login duplicate-session guard installed on "
                        + transformedName);
            }
            return out;
        } catch (Throwable t) {
            System.out.println("[UniLogin] coremod: duplicate-login transformer failed ("
                    + t.getClass().getSimpleName() + "); vanilla duplicate behaviour remains");
            return basicClass;
        }
    }

    private static boolean hasFrames(MethodNode method) {
        if (method.instructions == null) {
            return false;
        }
        for (AbstractInsnNode n = method.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n instanceof FrameNode) {
                return true;
            }
        }
        return false;
    }
}
