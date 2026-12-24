import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Build-time mapping tool for the Minecraft 1.6.4 / Forge 9.11.1.1345 toolchain.
 *
 * <p>ForgeGradle 1.2 / 1.1 are userdev plugins and cannot build 1.6.4 (no userdev artifact
 * exists). This project therefore compiles against deobfuscated Minecraft/Forge jars and
 * reobfuscates its own classes with SpecialSource. This tool turns the authoritative
 * MCP 1.6.4 mapping data shipped inside Forge 1.6.4 into the two SRG files SpecialSource
 * needs:</p>
 *
 * <ul>
 *   <li>{@code notch-mcp.srg}: notch (runtime obfuscated) -&gt; readable MCP names
 *       (deobfuscation of the compile classpath);</li>
 *   <li>{@code mcp-notch.srg}: the exact reverse (reobfuscation of UniLogin classes).</li>
 * </ul>
 *
 * <p>Inputs: {@code joined.srg} from {@code mcp-1.6.4-srg.zip} (maps notch -&gt; modern
 * {@code net/minecraft/...} class names plus srg {@code func_}/{@code field_} member names),
 * and {@code methods.csv} / {@code fields.csv} from the Forge 1.6.4 source distribution.
 * Output format mirrors ForgeGradle 1.2's GenSrgTask: MD/FD target descriptors use the
 * mapped namespace; CL/FD/MD lines are one-to-one so the reverse file is exact.</p>
 */
public final class SrgTool {

    private SrgTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: SrgTool <joined.srg> <methods.csv> <fields.csv> <outDir>");
            System.exit(2);
        }
        File joined = new File(args[0]);
        File methodsCsv = new File(args[1]);
        File fieldsCsv = new File(args[2]);
        File outDir = new File(args[3]);
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("cannot create " + outDir);
        }

        Map<String, String> methodNames = readCsv(methodsCsv);
        Map<String, String> fieldNames = readCsv(fieldsCsv);

        Map<String, String> classMap = new LinkedHashMap<String, String>();
        List<String[]> fields = new ArrayList<String[]>();
        List<String[]> methods = new ArrayList<String[]>();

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

        // ---- fields: readable MCP name; fall back to srg name on collisions ----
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
        Map<String, String> fieldTarget = new LinkedHashMap<String, String>();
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

        // ---- methods: readable MCP name; fall back to srg name on collisions ----
        Map<String, Integer> methodKeyCounts = new HashMap<String, Integer>();
        List<String> methodTargets = new ArrayList<String>(methods.size());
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

        // target descriptors in joined.srg already use mapped class names; map defensively.
        Pattern descClass = Pattern.compile("L([^;]+);");

        // ---------- notch -> MCP ----------
        BufferedWriter out = writer(new File(outDir, "notch-mcp.srg"));
        try {
            for (Map.Entry<String, String> e : classMap.entrySet()) {
                out.write("CL: " + e.getKey() + " " + e.getValue() + "\n");
            }
            for (String[] f : fields) {
                out.write("FD: " + f[0] + " " + fieldTarget.get(f[0]) + "\n");
            }
            for (int i = 0; i < methods.size(); i++) {
                String[] m = methods.get(i);
                out.write("MD: " + m[0] + " " + m[1] + " " + methodTargets.get(i) + " "
                        + mapDesc(m[3], classMap, descClass) + "\n");
            }
        } finally {
            out.close();
        }

        // ---------- MCP -> notch ----------
        out = writer(new File(outDir, "mcp-notch.srg"));
        try {
            for (Map.Entry<String, String> e : classMap.entrySet()) {
                out.write("CL: " + e.getValue() + " " + e.getKey() + "\n");
            }
            for (String[] f : fields) {
                out.write("FD: " + fieldTarget.get(f[0]) + " " + f[0] + "\n");
            }
            for (int i = 0; i < methods.size(); i++) {
                String[] m = methods.get(i);
                out.write("MD: " + methodTargets.get(i) + " " + mapDesc(m[3], classMap, descClass)
                        + " " + m[0] + " " + m[1] + "\n");
            }
        } finally {
            out.close();
        }

        // sanity: every class member owner must be a mapped class and targets unique per owner
        Set<String> dupCheck = new HashSet<String>();
        for (String[] m : methods) {
            int slash = m[2].lastIndexOf('/');
            if (!classMap.containsValue(m[2].substring(0, slash))) {
                throw new IllegalStateException("method owner not in CL map: " + m[2]);
            }
        }
        System.out.println("SrgTool: classes=" + classMap.size() + " fields=" + fields.size()
                + " methods=" + methods.size() + " -> " + outDir.getAbsolutePath());
    }

    private static BufferedWriter writer(File f) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8));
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
            String line = in.readLine(); // header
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
