import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Build-time mapping tool for the Minecraft 1.6.4 / Forge 9.11.1.1345 toolchain.
 *
 * <p>ForgeGradle 1.2 / 1.1 are userdev plugins and cannot build 1.6.4 (no userdev artifact
 * exists). This project therefore compiles against deobfuscated Minecraft/Forge jars and
 * reobfuscates its own classes with SpecialSource. This tool turns the authoritative
 * MCP 1.6.4 mapping data shipped inside Forge 1.6.4 into the two SRG files SpecialSource
 * needs: {@code notch-mcp.srg} (deobfuscation of the compile classpath) and its exact
 * reverse {@code mcp-notch.srg} (reobfuscation of UniLogin classes).</p>
 *
 * <p><b>Inheritance:</b> the raw MCP {@code joined.srg} only maps members on their
 * declaring class. javac emits {@code invokevirtual Subclass.inheritedMethod()} with the
 * compile-time receiver type as owner, so a naive reobfuscation leaves inherited MC calls
 * with MCP names (observed as {@code NoSuchMethodError: EntityPlayerMP.getCommandSenderName}
 * at runtime). Given the raw Minecraft server jar as a hierarchy source, this tool expands
 * every inherited mapped method/field onto each subclass (most-derived mapping wins), for
 * both directions.</p>
 *
 * <p>usage: SrgTool &lt;joined.srg&gt; &lt;methods.csv&gt; &lt;fields.csv&gt; &lt;outDir&gt;
 * [&lt;mc-server.jar&gt;]</p>
 */
public final class SrgTool {

    private SrgTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.err.println("usage: SrgTool <joined.srg> <methods.csv> <fields.csv> <outDir> [<mc-server.jar>]");
            System.exit(2);
        }
        File joined = new File(args[0]);
        File methodsCsv = new File(args[1]);
        File fieldsCsv = new File(args[2]);
        File outDir = new File(args[3]);
        File hierarchyJar = args.length >= 5 ? new File(args[4]) : null;
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("cannot create " + outDir);
        }

        Map<String, String> methodNames = readCsv(methodsCsv);
        Map<String, String> fieldNames = readCsv(fieldsCsv);

        Map<String, String> classMap = new LinkedHashMap<String, String>(); // notch -> mcp
        List<String[]> fields = new ArrayList<String[]>();                  // src, dst
        List<String[]> methods = new ArrayList<String[]>();                 // src, sdesc, dst, ddesc

        BufferedReader in = new BufferedReader(new InputStreamReader(
                new FileInputStream(joined), StandardCharsets.UTF_8));
        try {
            String line;
            Pattern md = Pattern.compile("^MD:\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s*$");
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("CL: ")) {
                    String[] p = line.split("\\s+");
                    if (p.length >= 3) {
                        classMap.put(p[1], p[2]);
                    }
                } else if (line.startsWith("FD: ")) {
                    String[] p = line.split("\\s+");
                    if (p.length >= 3) {
                        fields.add(new String[]{p[1], p[2]});
                    }
                } else if (line.startsWith("MD: ")) {
                    Matcher m = md.matcher(line);
                    if (!m.matches()) {
                        throw new IllegalStateException("malformed MD line: " + line);
                    }
                    methods.add(new String[]{m.group(1), m.group(2), m.group(3), m.group(4)});
                }
            }
        } finally {
            in.close();
        }

        // ---- resolve readable MCP member names; fall back to srg names on collisions ----
        Map<String, List<String>> fieldOwners = new HashMap<String, List<String>>();
        for (String[] f : fields) {
            String dst = f[1];
            int slash = dst.lastIndexOf('/');
            String owner = dst.substring(0, slash);
            String srgName = dst.substring(slash + 1);
            String name = fieldNames.containsKey(srgName) ? fieldNames.get(srgName) : srgName;
            String key = owner + "/" + name;
            List<String> l = fieldOwners.get(key);
            if (l == null) {
                l = new ArrayList<String>();
                fieldOwners.put(key, l);
            }
            l.add(f[0]);
        }
        Map<String, String> fieldTarget = new LinkedHashMap<String, String>(); // src -> mcp owner/name
        for (String[] f : fields) {
            String dst = f[1];
            int slash = dst.lastIndexOf('/');
            String owner = dst.substring(0, slash);
            String srgName = dst.substring(slash + 1);
            String name = fieldNames.containsKey(srgName) ? fieldNames.get(srgName) : srgName;
            if (fieldOwners.get(owner + "/" + name).size() > 1) {
                name = srgName;
            }
            fieldTarget.put(f[0], owner + "/" + name);
        }

        Map<String, Integer> methodKeyCounts = new HashMap<String, Integer>();
        List<String> methodTargets = new ArrayList<String>(methods.size()); // src -> mcp owner/name
        for (String[] m : methods) {
            String dst = m[2];
            int slash = dst.lastIndexOf('/');
            String owner = dst.substring(0, slash);
            String srgName = dst.substring(slash + 1);
            String name = methodNames.containsKey(srgName) ? methodNames.get(srgName) : srgName;
            String key = owner + "/" + name + m[1];
            Integer c = methodKeyCounts.get(key);
            methodKeyCounts.put(key, c == null ? 1 : c + 1);
            methodTargets.add(owner + "/" + name);
        }
        for (int i = 0; i < methods.size(); i++) {
            String[] m = methods.get(i);
            String dst = m[2];
            int slash = dst.lastIndexOf('/');
            String owner = dst.substring(0, slash);
            String srgName = dst.substring(slash + 1);
            String name = methodNames.containsKey(srgName) ? methodNames.get(srgName) : srgName;
            String key = owner + "/" + name + m[1];
            if (methodKeyCounts.get(key) > 1) {
                methodTargets.set(i, owner + "/" + srgName);
            }
        }

        Pattern descClass = Pattern.compile("L([^;]+);");
        // target descriptors in joined.srg already use mapped class names; map defensively.
        List<String> mcpMethodDescs = new ArrayList<String>(methods.size());
        for (String[] m : methods) {
            mcpMethodDescs.add(mapDesc(m[3], classMap, descClass));
        }

        // ---- per declaring-owner member tables (notch owner) for inheritance expansion ----
        Map<String, List<String[]>> methodsByOwner = new HashMap<String, List<String[]>>();
        for (int i = 0; i < methods.size(); i++) {
            String[] m = methods.get(i);
            int slash = m[0].lastIndexOf('/');
            String nOwner = m[0].substring(0, slash);
            String nName = m[0].substring(slash + 1);
            String mcpName = methodTargets.get(i);
            mcpName = mcpName.substring(mcpName.lastIndexOf('/') + 1);
            List<String[]> l = methodsByOwner.get(nOwner);
            if (l == null) {
                l = new ArrayList<String[]>();
                methodsByOwner.put(nOwner, l);
            }
            l.add(new String[]{nName, m[1], mcpName, mcpMethodDescs.get(i)});
        }
        Map<String, List<String[]>> fieldsByOwner = new HashMap<String, List<String[]>>();
        for (String[] f : fields) {
            int slash = f[0].lastIndexOf('/');
            String nOwner = f[0].substring(0, slash);
            String nName = f[0].substring(slash + 1);
            String target = fieldTarget.get(f[0]);
            String mcpName = target.substring(target.lastIndexOf('/') + 1);
            List<String[]> l = fieldsByOwner.get(nOwner);
            if (l == null) {
                l = new ArrayList<String[]>();
                fieldsByOwner.put(nOwner, l);
            }
            l.add(new String[]{nName, mcpName});
        }

        // ---- class hierarchy from the raw MC server jar (notch names) ----
        Map<String, String> superOf = new HashMap<String, String>();
        Map<String, List<String>> ifacesOf = new HashMap<String, List<String>>();
        Set<String> present = new HashSet<String>();
        if (hierarchyJar != null && hierarchyJar.isFile()) {
            ZipFile zf = new ZipFile(hierarchyJar);
            try {
                java.util.Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (!ze.getName().endsWith(".class") || ze.getName().startsWith("META-INF/")) {
                        continue;
                    }
                    byte[] bytes = readAll(zf.getInputStream(ze));
                    ClassInfo ci = parseClass(bytes);
                    present.add(ci.name);
                    if (ci.superName != null) {
                        superOf.put(ci.name, ci.superName);
                    }
                    if (!ci.interfaces.isEmpty()) {
                        ifacesOf.put(ci.name, ci.interfaces);
                    }
                }
            } finally {
                zf.close();
            }
        }

        // ---------- build lines in memory ----------
        StringBuilder fwd = new StringBuilder(1 << 20);
        StringBuilder rev = new StringBuilder(1 << 20);
        for (Map.Entry<String, String> e : classMap.entrySet()) {
            fwd.append("CL: ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
            rev.append("CL: ").append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        }
        for (String[] f : fields) {
            fwd.append("FD: ").append(f[0]).append(' ').append(fieldTarget.get(f[0])).append('\n');
            rev.append("FD: ").append(fieldTarget.get(f[0])).append(' ').append(f[0]).append('\n');
        }
        for (int i = 0; i < methods.size(); i++) {
            String[] m = methods.get(i);
            fwd.append("MD: ").append(m[0]).append(' ').append(m[1]).append(' ')
                    .append(methodTargets.get(i)).append(' ').append(mcpMethodDescs.get(i)).append('\n');
            rev.append("MD: ").append(methodTargets.get(i)).append(' ').append(mcpMethodDescs.get(i))
                    .append(' ').append(m[0]).append(' ').append(m[1]).append('\n');
        }

        int inheritedMethods = 0;
        int inheritedFields = 0;
        if (hierarchyJar != null) {
            System.out.println("SrgTool hierarchy: classes=" + present.size() + " supers=" + superOf.size()
                    + " interfaceOwners=" + ifacesOf.size()
                    + " (inheritance expanded for reobf of subclass-typed calls)");
        }
        if (hierarchyJar != null && !present.isEmpty()) {
            for (Map.Entry<String, String> ce : classMap.entrySet()) {
                String nClass = ce.getKey();
                String mcpClass = ce.getValue();
                if (!present.contains(nClass)) {
                    continue;
                }
                List<String> ancestors = ancestorsOf(nClass, superOf, ifacesOf, present, classMap);
                // methods
                Set<String> seenM = new HashSet<String>();
                for (int ai = 0; ai < ancestors.size(); ai++) {
                    String anc = ancestors.get(ai);
                    List<String[]> list = methodsByOwner.get(anc);
                    if (list == null) {
                        continue;
                    }
                    for (String[] m : list) {
                        String key = m[2] + "\u0000" + m[3]; // mcp name + mcp desc
                        if (!seenM.add(key)) {
                            continue;
                        }
                        if (anc.equals(nClass)) {
                            continue; // direct mapping already emitted
                        }
                        // Reverse (reobf) only: inherited members must be reachable from
                        // subclass-typed call sites. The forward deobf mapping must NOT get
                        // inherited entries: SRG FD keys carry no descriptor and notch field
                        // names are reused across a hierarchy (SpecialSource rejects duplicates).
                        rev.append("MD: ").append(mcpClass).append('/').append(m[2]).append(' ').append(m[3])
                                .append(' ').append(nClass).append('/').append(m[0]).append(' ').append(m[1])
                                .append('\n');
                        inheritedMethods++;
                    }
                }
                // fields (SRG FD has no descriptor; inheritance keyed by MCP field name)
                Set<String> seenF = new HashSet<String>();
                for (int ai = 0; ai < ancestors.size(); ai++) {
                    String anc = ancestors.get(ai);
                    List<String[]> list = fieldsByOwner.get(anc);
                    if (list == null) {
                        continue;
                    }
                    for (String[] f : list) {
                        if (!seenF.add(f[1])) {
                            continue;
                        }
                        if (anc.equals(nClass)) {
                            continue;
                        }
                        // Reverse (reobf) only, for the same reason as inherited methods.
                        rev.append("FD: ").append(mcpClass).append('/').append(f[1]).append(' ')
                                .append(nClass).append('/').append(f[0]).append('\n');
                        inheritedFields++;
                    }
                }
            }
        }

        write(new File(outDir, "notch-mcp.srg"), fwd.toString());
        write(new File(outDir, "mcp-notch.srg"), rev.toString());
        System.out.println("SrgTool: classes=" + classMap.size() + " fields=" + fields.size()
                + " methods=" + methods.size() + " inheritedFields=" + inheritedFields
                + " inheritedMethods=" + inheritedMethods + " -> " + outDir.getAbsolutePath());
    }

    private static void write(File f, String text) throws IOException {
        BufferedWriter out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8));
        try {
            out.write(text);
        } finally {
            out.close();
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Most-derived-first ancestor list: [self, super, super-super, ..., interfaces...]. */
    private static List<String> ancestorsOf(String nClass, Map<String, String> superOf,
                                            Map<String, List<String>> ifacesOf, Set<String> present,
                                            Map<String, String> classMap) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        ArrayDeque<String> queue = new ArrayDeque<String>();
        queue.add(nClass);
        while (!queue.isEmpty()) {
            String c = queue.poll();
            if (c == null || !out.add(c)) {
                continue;
            }
            String sup = superOf.get(c);
            if (sup != null && present.contains(sup) && classMap.containsKey(sup)) {
                queue.add(sup);
            }
            List<String> ifs = ifacesOf.get(c);
            if (ifs != null) {
                for (String i : ifs) {
                    if (i != null && present.contains(i) && classMap.containsKey(i)) {
                        queue.add(i);
                    }
                }
            }
        }
        out.remove(nClass);
        List<String> result = new ArrayList<String>();
        result.add(nClass);
        result.addAll(out);
        return result;
    }

    /** Minimal class-file reader: names, superclass, interfaces, declared fields/methods. */
    private static final class ClassInfo {
        String name;
        String superName;
        List<String> interfaces = new ArrayList<String>();
        List<String> fieldNames = new ArrayList<String>();
        List<String[]> methods = new ArrayList<String[]>();
    }

    private static ClassInfo parseClass(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(b));
        if (in.readInt() != 0xCAFEBABE) {
            throw new IOException("not a class file");
        }
        in.readUnsignedShort(); // minor
        in.readUnsignedShort(); // major
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        int[] classUtf8Idx = new int[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1: {
                    int len = in.readUnsignedShort();
                    byte[] s = new byte[len];
                    in.readFully(s);
                    utf8[i] = new String(s, StandardCharsets.UTF_8);
                    break;
                }
                case 3:
                case 4:
                    in.skipBytes(4);
                    break;
                case 5:
                case 6:
                    in.skipBytes(8);
                    i++;
                    break;
                case 7:
                    classUtf8Idx[i] = in.readUnsignedShort();
                    break;
                case 8:
                case 16:
                case 19:
                case 20:
                    in.skipBytes(2);
                    break;
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    in.skipBytes(4);
                    break;
                case 15:
                    in.skipBytes(3);
                    break;
                default:
                    throw new IOException("bad constant pool tag " + tag);
            }
        }
        in.readUnsignedShort(); // access
        int thisIdx = in.readUnsignedShort();
        int superIdx = in.readUnsignedShort();
        ClassInfo ci = new ClassInfo();
        ci.name = classUtf8Idx[thisIdx] == 0 ? null : utf8[classUtf8Idx[thisIdx]];
        ci.superName = superIdx == 0 ? null : (classUtf8Idx[superIdx] == 0 ? null : utf8[classUtf8Idx[superIdx]]);
        int ifCount = in.readUnsignedShort();
        for (int i = 0; i < ifCount; i++) {
            int idx = in.readUnsignedShort();
            if (classUtf8Idx[idx] != 0) {
                ci.interfaces.add(utf8[classUtf8Idx[idx]]);
            }
        }
        int fieldCount = in.readUnsignedShort();
        for (int i = 0; i < fieldCount; i++) {
            in.readUnsignedShort(); // access
            int nameIdx = in.readUnsignedShort();
            in.readUnsignedShort(); // desc
            ci.fieldNames.add(utf8[nameIdx]);
            skipAttributes(in);
        }
        int methodCount = in.readUnsignedShort();
        for (int i = 0; i < methodCount; i++) {
            in.readUnsignedShort(); // access
            int nameIdx = in.readUnsignedShort();
            int descIdx = in.readUnsignedShort();
            ci.methods.add(new String[]{utf8[nameIdx], utf8[descIdx]});
            skipAttributes(in);
        }
        return ci;
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        for (int i = 0; i < n; i++) {
            in.readUnsignedShort(); // name
            long len = in.readInt() & 0xFFFFFFFFL;
            skipFully(in, len);
        }
    }

    private static void skipFully(DataInputStream in, long len) throws IOException {
        long remaining = len;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    throw new EOFException();
                }
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private static String mapDesc(String desc, Map<String, String> classMap, Pattern p) {
        Matcher m = p.matcher(desc);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String c = m.group(1);
            String mapped = classMap.containsKey(c) ? classMap.get(c) : c;
            m.appendReplacement(sb, Matcher.quoteReplacement("L" + mapped + ";"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Reads the first two columns (searge,name) of an MCP CSV; descriptions may contain commas. */
    private static Map<String, String> readCsv(File f) throws IOException {
        Map<String, String> map = new HashMap<String, String>();
        BufferedReader in = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            in.readLine(); // header
            String line;
            while ((line = in.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                int c1 = line.indexOf(',');
                if (c1 <= 0) {
                    continue;
                }
                int c2 = line.indexOf(',', c1 + 1);
                if (c2 <= c1) {
                    continue;
                }
                String searge = line.substring(0, c1).trim();
                String name = line.substring(c1 + 1, c2).trim();
                if (!searge.isEmpty() && !name.isEmpty()) {
                    map.put(searge, name);
                }
            }
        } finally {
            in.close();
        }
        return map;
    }
}
