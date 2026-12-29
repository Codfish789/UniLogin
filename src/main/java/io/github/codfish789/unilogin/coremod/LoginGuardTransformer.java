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
 * ASM transformer for the 1.8.9 pre-login duplicate-session guard.
 *
 * <p>Targets {@code net.minecraft.server.management.ServerConfigurationManager} and the
 * unique descriptor {@code (Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;}
 * ({@code allowUserToConnect}; matched by descriptor so SRG method-name remapping is
 * irrelevant). Uses {@code COMPUTE_MAXS} ONLY with an explicit {@code F_SAME1} frame when
 * the target class uses Java 7+ stack map frames (avoiding {@code COMPUTE_FRAMES} and
 * {@code Class.forName} during early classloading).</p>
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
        boolean target = TARGET.equals(name) || TARGET.equals(transformedName);
        if (!target) {
            return basicClass;
        }
        try {
            ClassReader cr = new ClassReader(basicClass);
            ClassNode node = new ClassNode();
            cr.accept(node, 0);
            int major = node.version & 0xFFFF;
            boolean injected = false;
            for (MethodNode m : node.methods) {
                if (ALLOW_DESC.equals(m.desc) && !"<init>".equals(m.name)
                        && (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0) {
                    boolean emitFrame = major >= Opcodes.V1_7 || hasFrames(m);
                    InsnList patch = new InsnList();
                    LabelNode proceed = new LabelNode();
                    // local 2 = GameProfile (instance method: 0=this, 1=SocketAddress, 2=GameProfile)
                    patch.add(new VarInsnNode(Opcodes.ALOAD, 2));
                    patch.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER, "deny",
                            "(Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;", false));
                    patch.add(new InsnNode(Opcodes.DUP));
                    patch.add(new JumpInsnNode(Opcodes.IFNULL, proceed));
                    patch.add(new InsnNode(Opcodes.ARETURN));
                    patch.add(proceed);
                    if (emitFrame) {
                        patch.add(new FrameNode(Opcodes.F_SAME1, 0, null, 1, new Object[]{"java/lang/String"}));
                    }
                    patch.add(new InsnNode(Opcodes.POP));
                    m.instructions.insert(patch);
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

    private static boolean hasFrames(MethodNode m) {
        for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n instanceof FrameNode) {
                return true;
            }
        }
        return false;
    }
}
