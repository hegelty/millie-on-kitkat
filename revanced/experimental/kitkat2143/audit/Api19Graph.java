import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.analysis.ClassPath;
import com.android.tools.smali.dexlib2.analysis.DexClassProvider;
import com.android.tools.smali.dexlib2.analysis.InlineMethodResolver;
import com.android.tools.smali.dexlib2.analysis.MethodAnalyzer;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.BufferedWriter;
import java.io.File;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Export declarations and control-flow edges, without string literals or runtime data. */
public final class Api19Graph {
    private static final Opcodes API = Opcodes.forApi(19);
    private static final InlineMethodResolver INLINE = InlineMethodResolver.createInlineMethodResolver(36);
    private final PrintWriter out = new PrintWriter(new BufferedWriter(new OutputStreamWriter(System.out)));
    private final ClassPath path;
    private final Map<String, Set<String>> methodNames = new HashMap<>();

    private Api19Graph(List<DexClassProvider> providers) {
        path = new ClassPath(providers, false, ClassPath.NOT_ART);
    }

    private final Map<String, Integer> sdkFields = new HashMap<>(Api19Audit.SDK);

    // Only use fields written exactly once in a class initializer. Derive
    // the value from that build's bytecode rather than guessing by name.
    private void constants(DexFile dex) {
        for (var cls : dex.getClasses()) {
            for (var method : cls.getMethods()) {
                var body = method.getImplementation();
                if (!method.getName().equals("<clinit>") || body == null) continue;
                for (var field : cls.getStaticFields()) {
                    if (!Set.of("SDK_INT", "SDK_LEVEL_SUPPORTS_AUTOSIZE").contains(field.getName())) continue;
                    var incoming = Api19Audit.propagate(body, Api19Audit.SDK);
                    Integer value = null;
                    int writes = 0, pc = 0;
                    for (var ins : body.getInstructions()) {
                        if (ins.getOpcode().name.startsWith("sput") && ((ReferenceInstruction) ins)
                                .getReference().toString().equals(field.toString())) {
                            value = incoming.getOrDefault(pc, Map.of()).get(((OneRegisterInstruction) ins).getRegisterA());
                            writes++;
                        }
                        pc += ins.getCodeUnits();
                    }
                    if (writes == 1 && value != null) sdkFields.put(field.toString(), value);
                }
            }
        }
    }

    private void index(String name, DexFile dex, boolean platform) {
        int quick = 0, unresolved = 0, exceptions = 0;
        for (var cls : dex.getClasses()) {
            out.println("C\t" + name + "\t" + cls.getType() + "\t" + cls.getSuperclass()
                    + "\t" + String.join(",", cls.getInterfaces()));
            for (var method : cls.getMethods()) {
                out.println("M\t" + method.getAccessFlags() + "\t" + method);
                if (platform) continue;
                var body = method.getImplementation();
                if (body == null) continue;
                List<Instruction> code = new ArrayList<>();
                boolean needsAnalysis = false, hasSdkCheck = false, reflective = false;
                boolean constructs = false;
                Set<String> selectors = new HashSet<>();
                for (Instruction ins : body.getInstructions()) {
                    code.add(ins);
                    if (ins instanceof ReferenceInstruction && ins.getOpcode().name.startsWith("invoke")) {
                        String nameRef = ((ReferenceInstruction) ins).getReference().toString();
                        if (nameRef.startsWith("Ljava/lang/reflect/Constructor;->newInstance(")
                                || nameRef.startsWith("Ljava/lang/Class;->newInstance(")) constructs = true;
                        if (nameRef.startsWith("Ljava/lang/Class;->forName(")
                                || nameRef.contains("->loadClass(") || nameRef.startsWith("Ljava/lang/Class;->get")
                                && (nameRef.contains("Method(") || nameRef.contains("Constructor("))) reflective = true;
                    }
                    if (ins instanceof ReferenceInstruction && ((ReferenceInstruction) ins).getReference() instanceof StringReference)
                        selectors.add(((StringReference) ((ReferenceInstruction) ins).getReference()).getString());
                    if (ins.getOpcode().name.contains("quick")) {
                        needsAnalysis = true;
                        quick++;
                    }
                    if (ins.getOpcode().name.startsWith("sget") && sdkFields.containsKey(
                            ((ReferenceInstruction) ins).getReference().toString())) hasSdkCheck = true;
                }
                Set<Integer> possible = hasSdkCheck ? Api19Audit.propagate(body, sdkFields).keySet() : null;
                List<Instruction> resolved = code;
                if (needsAnalysis) {
                    try {
                        MethodAnalyzer analyzer = new MethodAnalyzer(path, method, INLINE, false);
                        resolved = analyzer.getInstructions();
                        if (analyzer.getAnalysisException() != null) exceptions++;
                    } catch (RuntimeException failure) {
                        exceptions++;
                    }
                }
                int pc = 0;
                for (int i = 0; i < code.size(); i++) {
                    Instruction original = code.get(i);
                    String op = original.getOpcode().name;
                    boolean optimized = op.contains("quick");
                    Instruction ins = optimized ? resolved.get(i) : original;
                    String ref = null;
                    if (ins instanceof ReferenceInstruction) {
                        var value = ((ReferenceInstruction) ins).getReference();
                        if (value instanceof StringReference) {
                            if (reflective) {
                                String candidate = "L" + ((StringReference) value).getString().replace('.', '/') + ";";
                                if (methodNames.containsKey(candidate)) {
                                    ref = candidate;
                                    op = "reflect";
                                }
                            }
                        } else {
                            ref = value.toString();
                            if (reflective && op.equals("const-class") && methodNames.containsKey(ref)) op = "reflect";
                        }
                    } else if (optimized) {
                        unresolved++;
                        ref = "?";
                    }
                    if (op.equals("reflect")) {
                        // Loading a class for hook installation is not a call to
                        // every overload. Export only matching member names.
                        String type = ref;
                        Set<String> members = new java.util.TreeSet<>();
                        for (String member : methodNames.get(type)) {
                            if (selectors.contains(member) || (constructs && member.equals("<init>"))) members.add(member);
                        }
                        op += ":" + String.join(",", members);
                    }
                    if (ref != null && (optimized || op.startsWith("reflect:") || op.startsWith("invoke") || op.startsWith("sget")
                            || op.startsWith("sput") || op.equals("new-instance") || op.equals("const-class"))) {
                        out.println((possible == null || possible.contains(pc) ? "E" : "S")
                                + "\t" + pc + "\t" + op + "\t" + ref);
                    }
                    pc += original.getCodeUnits();
                }
            }
        }
        if (unresolved > 0 || exceptions > 0) throw new IllegalStateException("Incomplete quickening analysis in "
                + name + ": " + unresolved + " unresolved, " + exceptions + " partial methods");
        if (!platform) System.err.printf("%s quick=%d unresolved=%d partialMethods=%d%n",
                name, quick, unresolved, exceptions);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("BOOT_ODEX_DIR APP.dex ...");
        File[] boot = new File(args[0]).listFiles((dir, name) -> name.endsWith(".odex"));
        if (boot == null || boot.length == 0) throw new IllegalArgumentException("Missing API 19 boot ODEX");
        Arrays.sort(boot);
        List<DexClassProvider> providers = new ArrayList<>();
        List<DexFile> files = new ArrayList<>();
        for (File file : boot) {
            ByteBuffer odex = ByteBuffer.wrap(Files.readAllBytes(file.toPath())).order(ByteOrder.LITTLE_ENDIAN);
            if (odex.getInt(0) != 0x0a796564) throw new IllegalArgumentException("Not Dalvik ODEX: " + file);
            int offset = odex.getInt(8);
            odex.limit(offset + odex.getInt(12)).position(offset);
            // The CLI's dexlib2 accepts a byte array. Keep the slice bounded
            // to the DEX so the ODEX header and dependency table stay outside.
            byte[] dex = new byte[odex.remaining()];
            odex.get(dex);
            files.add(new DexBackedDexFile(API, dex));
        }
        for (int i = 1; i < args.length; i++) files.add(DexFileFactory.loadDexFile(new File(args[i]), API));
        files.forEach(dex -> providers.add(new DexClassProvider(dex)));
        var graph = new Api19Graph(providers);
        for (int i = boot.length; i < files.size(); i++) {
            graph.constants(files.get(i));
            for (var cls : files.get(i).getClasses()) {
                Set<String> names = new HashSet<>();
                for (var method : cls.getMethods()) names.add(method.getName());
                graph.methodNames.put(cls.getType(), names);
            }
        }
        System.err.println("SDK constants " + graph.sdkFields);
        for (int i = 0; i < files.size(); i++) {
            String name = i < boot.length ? "@boot" : new File(args[i - boot.length + 1]).getName();
            graph.index(name, files.get(i), i < boot.length);
        }
        graph.out.flush();
    }
}
