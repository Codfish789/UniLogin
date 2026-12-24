package io.github.codfish789.unilogin.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ASM transformer for the 1.8.9 pre-login duplicate-session guard.
 *
 * <p>Targets {@code net.minecraft.server.management.ServerConfigurationManager} and the
 * unique descriptor {@code (Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;}
 * ({@code allowUserToConnect}; matched by descriptor so SRG method-name remapping is
 * irrelevant). It prepends:</p>
 *
 * <pre>
 *   String refusal = LoginDuplicateGuard.deny(gameProfile);
 *   if (refusal != null) return refusal;
 * </pre>
 *
 * <p>The injected branch is tiny; frames are recomputed with COMPUTE_FRAMES so the class
 * verifies on Java 8 even though the original 1.8.9 code targets major 50.</p>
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
            ClassWriter cw = new SafeClassWriter(cr, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            final boolean[] injected = {false};
            ClassVisitor cv = new ClassVisitor(Opcodes.ASM5, cw) {
                @Override
                public MethodVisitor visitMethod(int access, String mName, String desc, String signature,
                                                 String[] exceptions) {
                    MethodVisitor mv = super.visitMethod(access, mName, desc, signature, exceptions);
                    if (ALLOW_DESC.equals(desc) && !"<init>".equals(mName)) {
                        injected[0] = true;
                        final MethodVisitor out = mv;
                        return new MethodVisitor(Opcodes.ASM5, out) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                // local 2 = GameProfile (instance method: 0=this, 1=SocketAddress, 2=GameProfile)
                                out.visitVarInsn(Opcodes.ALOAD, 2);
                                out.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK_OWNER, "deny",
                                        "(Lcom/mojang/authlib/GameProfile;)Ljava/lang/String;", false);
                                Label proceed = new Label();
                                out.visitInsn(Opcodes.DUP);
                                out.visitJumpInsn(Opcodes.IFNULL, proceed);
                                out.visitInsn(Opcodes.ARETURN);
                                out.visitLabel(proceed);
                                out.visitInsn(Opcodes.POP);
                            }
                        };
                    }
                    return mv;
                }
            };
            cr.accept(cv, ClassReader.EXPAND_FRAMES);
            if (!injected[0]) {
                System.out.println("[UniLogin] coremod: allowUserToConnect descriptor not found in "
                        + transformedName + "; duplicate-login pre-guard NOT installed");
                return basicClass;
            }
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

    /** Frame computation helper: resolves hierarchies through the coremod class loader, fallback Object. */
    private static final class SafeClassWriter extends ClassWriter {
        SafeClassWriter(ClassReader cr, int flags) {
            super(cr, flags);
        }

        @Override
        protected String getCommonSuperClass(String type1, String type2) {
            try {
                ClassLoader cl = LoginGuardTransformer.class.getClassLoader();
                Class<?> c = Class.forName(type1.replace('/', '.'), false, cl);
                Class<?> d = Class.forName(type2.replace('/', '.'), false, cl);
                if (c.isAssignableFrom(d)) {
                    return type1;
                }
                if (d.isAssignableFrom(c)) {
                    return type2;
                }
                if (c.isInterface() || d.isInterface()) {
                    return "java/lang/Object";
                }
                do {
                    c = c.getSuperclass();
                } while (c != null && !c.isAssignableFrom(d));
                return c == null ? "java/lang/Object" : c.getName().replace('.', '/');
            } catch (Throwable t) {
                return "java/lang/Object";
            }
        }
    }
}
