import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
import java.util.ArrayDeque;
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
        if (signature.isEmpty()) return level;
        int colon = signature.indexOf(':');
        Integer declared = sdk.get(owner + (colon < 0 ? signature : signature.substring(0, colon)));
        if (declared != null) return Math.max(level, declared);
        if (level > KITKAT) return level;
        if (signature.startsWith("-><")) return 0;
        int inherited = 0;
        for (String base : parents.getOrDefault(owner, List.of())) {
            int candidate = required(base, signature);
            if (candidate != 0 && (inherited == 0 || candidate < inherited)) inherited = candidate;
        }
        return inherited;
    }

    // A local branch test, never a claim about whole-program reachability.
    // Keep both paths unless a straight-line block compares SDK_INT to a
    // known integer. Reset facts at merge points and include all handlers.
    private static Set<Integer> possibleOnKitKat(MethodImplementation body) {
        var instructions = new TreeMap<Integer, Instruction>();
        int offset = 0;
        for (Instruction ins : body.getInstructions()) {
            instructions.put(offset, ins);
            offset += ins.getCodeUnits();
        }
        var queue = new ArrayDeque<Integer>();
        queue.add(0);
        body.getTryBlocks().forEach(block -> block.getExceptionHandlers()
                .forEach(h -> queue.add(h.getHandlerCodeAddress())));
        Set<Integer> entries = new HashSet<>(queue);
        Map<Integer, List<Integer>> targets = new HashMap<>();
        instructions.forEach((pc, ins) -> {
            if (!(ins instanceof OffsetInstruction)) return;
            int to = pc + ((OffsetInstruction) ins).getCodeOffset();
            switch (ins.getOpcode()) {
                case FILL_ARRAY_DATA:
                    return;
                case PACKED_SWITCH: case SPARSE_SWITCH:
                    for (var element : ((SwitchPayload) instructions.get(to)).getSwitchElements()) {
                        targets.computeIfAbsent(pc, k -> new ArrayList<>()).add(pc + element.getOffset());
                    }
                    break;
                default:
                    targets.put(pc, List.of(to));
            }
            entries.addAll(targets.getOrDefault(pc, List.of()));
        });
        Set<Integer> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            int pc = queue.remove();
            Map<Integer, Integer> known = new HashMap<>();
            while (instructions.containsKey(pc) && visited.add(pc)) {
                if (entries.contains(pc)) known.clear();
                Instruction ins = instructions.get(pc);
                var op = ins.getOpcode();
                Boolean branch = null;
                if (op.name.startsWith("if-") && ins instanceof TwoRegisterInstruction) {
                    var pair = (TwoRegisterInstruction) ins;
                    Integer a = known.get(pair.getRegisterA()), b = known.get(pair.getRegisterB());
                    if (a != null && b != null) {
                        switch (op) {
                            case IF_GE: branch = a >= b; break;
                            case IF_GT: branch = a > b; break;
                            case IF_LT: branch = a < b; break;
                            case IF_LE: branch = a <= b; break;
                            case IF_EQ: branch = a.equals(b); break;
                            case IF_NE: branch = !a.equals(b); break;
                        }
                    }
                }
                if (!Boolean.FALSE.equals(branch)) queue.addAll(targets.getOrDefault(pc, List.of()));
                if (!op.canContinue() || Boolean.TRUE.equals(branch)) break;
                if (op.setsRegister() && ins instanceof OneRegisterInstruction) {
                    int register = ((OneRegisterInstruction) ins).getRegisterA();
                    known.remove(register);
                    if (op.setsWideRegister()) known.remove(register + 1);
                    if (op.name.startsWith("const") && !op.setsWideRegister() && ins instanceof NarrowLiteralInstruction) {
                        known.put(register, ((NarrowLiteralInstruction) ins).getNarrowLiteral());
                    } else if (op.name.equals("sget") && ins instanceof ReferenceInstruction
                            && ((ReferenceInstruction) ins).getReference().toString()
                                    .equals("Landroid/os/Build$VERSION;->SDK_INT:I")) {
                        known.put(register, KITKAT);
                    }
                }
                pc += ins.getCodeUnits();
            }
        }
        return visited;
    }

    private int inspect(String path, DexBackedDexFile dex) {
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
        int sites = 0, skipped = 0, quick = 0;
        for (ClassDef type : dex.getClasses()) {
            for (Method method : type.getMethods()) {
                var code = method.getImplementation();
                if (code == null) continue;
                int pc = 0;
                Set<Integer> possible = null;
                for (Instruction ins : code.getInstructions()) {
                    if (ins.getOpcode().name.contains("quick")) quick++;
                    if (ins instanceof ReferenceInstruction) {
                        var reference = ((ReferenceInstruction) ins).getReference();
                        if (!(reference instanceof StringReference)) {
                            String ref = reference.toString();
                            if (later.containsKey(ref)) {
                                if (possible == null) possible = possibleOnKitKat(code);
                                boolean skip = !possible.contains(pc);
                                if (skip) skipped++;
                                System.out.printf("%s\t%s\t%d\t%d\t%s\t%s%n", file, method, pc, later.get(ref), ref,
                                        skip ? "branch-skipped" : "review");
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
            if (!used.contains(ref)) System.out.printf("%s\t-\t-\t%d\t%s\ttable-only%n", file, level, ref);
        });
        System.err.printf("%s classes=%d refs=%d sites=%d skipped=%d quick=%d%n",
                file, dex.getClasses().size(), later.size(), sites, skipped, quick);
        return later.size();
    }

    public static void main(String[] args) throws Exception {
        boolean strict = args.length > 0 && args[0].equals("--require-19");
        int first = strict ? 2 : 1;
        if (args.length <= first) throw new IllegalArgumentException("[--require-19] api-versions.xml FILE.dex ...");
        Api19Audit audit = new Api19Audit(new File(args[first - 1]));
        var files = new ArrayList<DexBackedDexFile>();
        for (int i = first; i < args.length; i++) {
            var dex = DexFileFactory.loadDexFile(new File(args[i]), Opcodes.forApi(KITKAT));
            audit.index(dex);
            files.add(dex);
        }
        System.out.println("dex\tcaller\tcode_unit\tsince\treference\tlocal_path");
        int references = 0;
        for (int i = 0; i < files.size(); i++) references += audit.inspect(args[i + first], files.get(i));
        if (strict && references != 0) throw new IllegalStateException("Post-19 SDK references: " + references);
    }
}
