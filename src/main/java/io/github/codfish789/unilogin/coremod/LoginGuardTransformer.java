package io.github.codfish789.unilogin.coremod;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Minimal ASM transformer for Forge 1.12.2: prepends a straight-line call
 * {@code LoginDuplicateGuard.check(this)} to {@code NetHandlerLoginServer.tryAcceptPlayer}.
 *
 * <p>Forge 1.12.2 runs coremod transformers on the <b>obfuscated</b> Minecraft class name
 * ({@code pc} = NetHandlerLoginServer), with the deobfuscated name passed as
 * {@code transformedName}; method names are still the obfuscated mapping name at this stage
 * ({@code b ()V} = {@code tryAcceptPlayer} / {@code func_147326_c} in MCP/SRG, per the
 * 1.12.2 joined mapping). Dev environments see MCP names ({@code tryAcceptPlayer}). All forms
 * are matched. The injected code adds no branch/label, so only {@code COMPUTE_MAXS} is needed
 * and the original stack-map frames stay valid.</p>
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
            boolean patched = false;
            boolean obfClass = OBF_CLASS.equals(name);
            for (MethodNode method : node.methods) {
                boolean nameMatch = "func_147326_c".equals(method.name) || "tryAcceptPlayer".equals(method.name)
                        || (obfClass && "b".equals(method.name));
                if (nameMatch && "()V".equals(method.desc)) {
                    InsnList insn = new InsnList();
                    insn.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    insn.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER, "check",
                            "(Ljava/lang/Object;)V", false));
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
}
