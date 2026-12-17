import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Offline inventory of post-KitKat public SDK references. No APK or class loading. */
public final class Api19Audit {
    private static final int KITKAT = 19;
    private final Map<String, Integer> sdk = new HashMap<>();
    private final Map<String, List<String>> parents = new HashMap<>();
    private final Set<String> local = new HashSet<>();

    private static int since(Element tag, int fallback) {
        return tag.hasAttribute("since") ? Integer.parseInt(tag.getAttribute("since")) : fallback;
    }

    private Api19Audit(File versions) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var types = factory.newDocumentBuilder().parse(versions).getElementsByTagName("class");
        for (int i = 0; i < types.getLength(); i++) {
            Element type = (Element) types.item(i);
            String owner = "L" + type.getAttribute("name") + ";";
            int level = since(type, 1);
            sdk.put(owner, level);
            for (Node n = type.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (!(n instanceof Element)) continue;
                Element member = (Element) n;
                String name = member.getAttribute("name");
                switch (member.getTagName()) {
                    case "method": case "field":
                        sdk.put(owner + "->" + name, since(member, level));
                        break;
                    case "extends": case "implements":
                        // Newer parent classes must not shadow a KitKat interface.
                        if (since(member, level) <= KITKAT && (!member.hasAttribute("removed")
                                || Integer.parseInt(member.getAttribute("removed")) > KITKAT)) {
                            parents.computeIfAbsent(owner, k -> new ArrayList<>()).add("L" + name + ";");
                        }
                        break;
                }
            }
        }
    }

    private void index(DexBackedDexFile dex) {
        for (ClassDef type : dex.getClasses()) {
            var bases = new ArrayList<>(type.getInterfaces());
            if (type.getSuperclass() != null) bases.add(type.getSuperclass());
            parents.put(type.getType(), bases);
            local.add(type.getType());
            type.getMethods().forEach(m -> local.add(m.toString()));
            type.getFields().forEach(f -> local.add(f.toString()));
        }
    }

    private int required(String owner, String signature) {
        if (local.contains(owner + signature)) return 1;
        int level = sdk.getOrDefault(owner, 1);
        if (signature.isEmpty() || level > KITKAT) return level;
        int colon = signature.indexOf(':');
        Integer declared = sdk.get(owner + (colon < 0 ? signature : signature.substring(0, colon)));
        if (declared != null) return declared;
        if (signature.startsWith("-><")) return 0;
        int inherited = 0;
        for (String base : parents.getOrDefault(owner, List.of())) {
            int candidate = required(base, signature);
            if (candidate != 0 && (inherited == 0 || candidate < inherited)) inherited = candidate;
        }
        return inherited;
    }

    private void inspect(String path, DexBackedDexFile dex) {
        Map<String, Integer> later = new TreeMap<>();
        for (var section : List.of(dex.getTypeSection(), dex.getMethodSection(), dex.getFieldSection())) {
            for (Object entry : section) {
                String ref = entry.toString();
                int sep = ref.indexOf("->");
                int level = sep < 0 ? required(ref.replaceFirst("^\\[+", ""), "")
                        : required(ref.substring(0, sep), ref.substring(sep));
                if (level > KITKAT) later.put(ref, level);
            }
        }
        String file = new File(path).getName();
        Set<String> used = new HashSet<>();
        int sites = 0, quick = 0;
        for (ClassDef type : dex.getClasses()) {
            for (Method method : type.getMethods()) {
                var code = method.getImplementation();
                if (code == null) continue;
                int pc = 0;
                for (Instruction ins : code.getInstructions()) {
                    if (ins.getOpcode().name.contains("quick")) quick++;
                    if (ins instanceof ReferenceInstruction) {
                        var reference = ((ReferenceInstruction) ins).getReference();
                        if (!(reference instanceof StringReference)) {
                            String ref = reference.toString();
                            if (later.containsKey(ref)) {
                                System.out.printf("%s\t%s\t%d\t%d\t%s%n", file, method, pc, later.get(ref), ref);
                                sites++;
                                used.add(ref);
                            }
                        }
                    }
                    pc += ins.getCodeUnits();
                }
            }
        }
        // Keep descriptor-only and optimized references separate from call sites.
        later.forEach((ref, level) -> {
            if (!used.contains(ref)) System.out.printf("%s\t-\t-\t%d\t%s%n", file, level, ref);
        });
        System.err.printf("%s classes=%d refs=%d sites=%d quick=%d%n",
                file, dex.getClasses().size(), later.size(), sites, quick);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("api-versions.xml FILE.dex ...");
        Api19Audit audit = new Api19Audit(new File(args[0]));
        var files = new ArrayList<DexBackedDexFile>();
        for (int i = 1; i < args.length; i++) {
            var dex = DexFileFactory.loadDexFile(new File(args[i]), Opcodes.forApi(KITKAT));
            audit.index(dex);
            files.add(dex);
        }
        System.out.println("dex\tcaller\tcode_unit\tsince\treference");
        for (int i = 0; i < files.size(); i++) audit.inspect(args[i + 1], files.get(i));
    }
}
