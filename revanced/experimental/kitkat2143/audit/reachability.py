"""Classify every direct post-19 call site in the 2.14.3.0 runtime.

The search over-approximates app entry points, resolves quickened calls, and
activates overrides as receiver classes become live. A path is a candidate,
not evidence of execution. A missing path cannot exclude reflection or JNI.
"""
import argparse
import ast
import csv
import hashlib
import re
from collections import Counter, defaultdict, deque
from functools import cache
from pathlib import Path
from zipfile import ZipFile


def ui_types(apk):
    # Match manifest component and XML view names, including UTF-16 pools.
    found = set()
    with ZipFile(apk) as z:
        for name in z.namelist():
            if not (name == "AndroidManifest.xml" or name.startswith("res/") and name.endswith(".xml")):
                continue
            data = z.read(name).replace(b"\0", b"")
            for token in re.findall(rb"(?:[a-zA-Z_]\w*\.){2,}[a-zA-Z_$][\w$]+", data):
                found.add("L" + token.decode().replace(".", "/") + ";")
    return found


def owner(method):
    return method.split("->", 1)[0]


def signature(method):
    return method.split("->", 1)[1]


def simple(method):
    return method.split("(", 1)[0]


# Only replacements of whole method bodies belong here. Before/after hooks
# (for example the certificate error classifier) still execute the original.
REPLACEMENTS = """
kr/co/millie/eink/core/common/network/NetworkInfo$Companion isNetworkConnected
kr/co/millie/eink/core/network/connection/DefaultNetworkWatcher watch
kr/co/millie/eink/search/view/SearchWebView setBffSessionCookie
androidx/core/app/NotificationCompat$Builder build setSound
androidx/core/app/NotificationManagerCompat getActiveNotifications getCurrentInterruptionFilter
androidx/core/app/ActivityOptionsCompat makeClipRevealAnimation makeSceneTransitionAnimation makeTaskLaunchBehind makeBasic
androidx/core/app/ActivityOptionsCompat$ActivityOptionsCompatImpl requestUsageTimeReport
androidx/core/content/FileProvider$Api21Impl getExternalMediaDirs
androidx/core/content/ContextCompat$Api21Impl getDrawable
androidx/core/os/LocaleListCompat$Api21Impl forLanguageTag
androidx/core/os/LocaleListCompatWrapper getLikelyScript
androidx/core/os/LocaleListCompat matchesLanguageAndScript
androidx/core/view/NestedScrollingChildHelper startNestedScroll stopNestedScroll
androidx/core/view/ViewCompat setOnApplyWindowInsetsListener replaceAccessibilityAction
androidx/core/view/WindowInsetsCompat$Builder <init>
androidx/core/view/ViewPropertyAnimatorCompat z zBy translationZ translationZBy
androidx/core/view/accessibility/AccessibilityWindowInfoCompat obtain
androidx/core/view/accessibility/AccessibilityNodeInfoCompat$CollectionInfoCompat getSelectionMode
androidx/core/view/accessibility/AccessibilityNodeInfoCompat$CollectionItemInfoCompat isSelected
androidx/core/view/accessibility/AccessibilityNodeInfoCompat getActionList getMaxTextLength setMaxTextLength isContextClickable setContextClickable getWindow getError setError getTraversalBefore setTraversalBefore getTraversalAfter setTraversalAfter removeChild
androidx/core/widget/NestedScrollView$Api21Impl getClipToPadding
androidx/appcompat/app/AppCompatDelegateImpl getConfigurationLocales
androidx/appcompat/app/AppCompatDelegateImpl$Api21Impl isPowerSaveMode
androidx/appcompat/widget/MenuPopupWindow setEnterTransition setExitTransition
androidx/appcompat/widget/DropDownListView$Api21Impl drawableHotspotChanged
androidx/appcompat/widget/AppCompatProgressBarHelper$Api23Impl transferLayerProperties
androidx/appcompat/widget/AppCompatTextViewAutoSizeHelper createLayout
androidx/appcompat/widget/TintTypedArray$Api21Impl getChangingConfigurations getType
androidx/appcompat/widget/AppCompatImageHelper hasOverlappingRendering
androidx/sqlite/db/SupportSQLiteCompat$Api21Impl getNoBackupFilesDir
androidx/appcompat/resources/Compatibility$Api21Impl createFromXmlInner inflate getChangingConfigurations
androidx/appcompat/widget/ActionBarContainer$Api21Impl invalidateOutline
androidx/appcompat/widget/AppCompatTextHelper$Api21Impl forLanguageTag
androidx/appcompat/widget/AppCompatTextHelper$Api28Impl create
androidx/appcompat/app/AppCompatDelegateImpl$Api21Impl toLanguageTag
androidx/core/widget/TextViewCompat$Api23Impl getBreakStrategy getHyphenationFrequency
androidx/core/text/PrecomputedTextCompat$Params equalsWithoutTextDirection hashCode toString
androidx/core/graphics/TypefaceCompatApi21Impl getFile
com/getkeepsafe/relinker/ApkLibraryInstaller sourceDirectories
com/getkeepsafe/relinker/SystemLibraryLoader supportedAbis
com/bumptech/glide/load/resource/drawable/DrawableDecoderCompat loadDrawableV7
com/bumptech/glide/load/data/ParcelFileDescriptorRewinder <init> rewindAndGet cleanup
com/bumptech/glide/load/resource/bitmap/HardwareConfigState isHardwareConfigAllowed
com/bumptech/glide/load/resource/bitmap/VideoDecoder handles
com/bumptech/glide/util/Util getBytesPerPixel
androidx/constraintlayout/widget/VirtualLayout setElevation
androidx/tracing/Trace isEnabled
androidx/core/graphics/drawable/WrappedDrawableApi21 isCompatTintEnabled
androidx/fragment/app/FragmentTransitionCompat21 canHandle
kr/co/millie/core/epubbase/EPubView initMagnifyingView showMagnifyingView hideMagnifiyingView
com/google/android/exoplayer2/mediacodec/MediaCodecInfo estimateLegacyVp9ProfileLevels
okhttp3/internal/platform/AndroidPlatform isCleartextTrafficPermitted
kr/co/millie/core/crypto/decryptor/DecryptAgent networkState
"""


class Graph:
    def __init__(self, path, apk):
        self.types = {}
        self.parents = {}
        self.methods = defaultdict(dict)
        self.edges = defaultdict(list)
        self.flags = {}
        self.unknown = Counter()
        with path.open() as f:
            for line in f:
                kind, *cols = line.rstrip("\n").split("\t")
                if kind == "C":
                    file, cls, parent, interfaces = cols
                    # The wrapper loads these KitKat definitions before the
                    # app resolves them. Do not mix bodies with matching names.
                    if cls in self.types:
                        if file != "adapters.dex":
                            raise ValueError("unexpected duplicate " + cls)
                        for method in self.methods.pop(cls, {}).values():
                            self.flags.pop(method)
                            self.edges.pop(method, None)
                    self.types[cls] = file
                    self.parents[cls] = [p for p in [parent, *interfaces.split(",")] if p and p != "null"]
                elif kind == "M":
                    flags, src = cols
                    self.flags[src] = int(flags)
                    self.methods[cls][signature(src)] = src
                elif kind in ("E", "S"):
                    pc, op, ref = cols
                    if ref == "?":
                        self.unknown[op] += 1
                    elif not op.startswith(("iget", "iput")):
                        self.edges[src].append((kind, int(pc), op, ref))
        self.xml = ui_types(apk)
        self.hooks = self.replacements()
        self.roots = set()
        self.callbacks = defaultdict(list)
        self.not19 = set()
        for m, flags in self.flags.items():
            cls, sig = m.split("->", 1)
            if self.types[cls] == "@boot" or flags & 0x400:
                continue
            if cls.startswith("Lkr/co/millie/") and "ExternalSyntheticApiModelOutline" not in cls:
                if sig.startswith(("onReceivedError(Landroid/webkit/WebView;Landroid/webkit/WebResourceRequest;",
                                   "shouldInterceptRequest(Landroid/webkit/WebView;Landroid/webkit/WebResourceRequest;",
                                   "onPermissionRequest(Landroid/webkit/PermissionRequest;")):
                    self.not19.add(m)
                elif "DefaultNetworkWatcher" not in cls or ("$watch$" not in cls and sig.startswith(("watch(", "<init>("))):
                    # The watcher creates its callback inside the replaced watch().
                    self.roots.add(m)
            if self.types[cls] in ("adapters.dex", "wrapper.dex") and not cls.startswith("Lorg/conscrypt/"):
                self.roots.add(m)
            if cls in self.xml and sig.startswith("<init>") and cls != "Landroidx/core/app/CoreComponentFactory;":
                self.roots.add(m)
            if not flags & (0x8 | 0x2) and not sig.startswith("<"):
                if any(self.types.get(b) == "@boot" and sig in self.methods[b] for b in self.bases(cls)):
                    self.callbacks[cls].append(m)

    @cache
    def bases(self, cls):
        result = [cls]
        for base in self.parents.get(cls, ()):
            result.extend(self.bases(base))
        return tuple(dict.fromkeys(result))

    @cache
    def resolve(self, cls, sig):
        for base in self.bases(cls):
            if sig in self.methods.get(base, {}):
                return self.methods[base][sig]
            if sig.startswith("<"):
                break

    def replacements(self):
        names = set()
        for line in REPLACEMENTS.strip().splitlines():
            cls, *methods = line.split()
            names.update("L" + cls + ";->" + method for method in methods)
        hooks = {m for m in self.flags if simple(m) in names}
        node = "Landroidx/core/view/accessibility/AccessibilityNodeInfoCompat"
        hooks.update({
            "Landroidx/constraintlayout/widget/ConstraintHelper;->applyLayoutFeatures("
            "Landroidx/constraintlayout/widget/ConstraintLayout;)V",
            "Lcom/bumptech/glide/load/model/DirectResourceLoader;->buildLoadData(Ljava/lang/Integer;II"
            "Lcom/bumptech/glide/load/Options;)Lcom/bumptech/glide/load/model/ModelLoader$LoadData;",
            node + "$CollectionInfoCompat;->obtain(IIZI)" + node + "$CollectionInfoCompat;",
            node + "$CollectionItemInfoCompat;->obtain(IIIIZZ)" + node + "$CollectionItemInfoCompat;",
            node + ";->addAction(" + node + "$AccessibilityActionCompat;)V",
            node + ";->removeAction(" + node + "$AccessibilityActionCompat;)Z",
            "Landroidx/core/view/ViewCompat;->addAccessibilityAction(Landroid/view/View;Ljava/lang/CharSequence;"
            "Landroidx/core/view/accessibility/AccessibilityViewCommand;)I",
        })
        # Enumerate only actual static overloads retained in the generated adapters.
        code = Path(__file__).parent.parent / "wrapper" / "ui_adapters.py"
        selected = ast.literal_eval(next(n.value for n in ast.parse(code.read_text()).body
                                         if isinstance(n, ast.Assign) and n.targets[0].id == "METHODS"))
        for cls, names in selected.items():
            prefix = "Landroidx/core/" + cls.replace(".", "/")
            for sig, method in self.methods[prefix + "KitKat;"].items():
                if sig.split("(")[0] in names and self.flags[method] & 8:
                    original = prefix + "Compat;->" + sig
                    if original not in self.flags:
                        raise ValueError("missing target " + original)
                    hooks.add(original)
        return hooks

    def search(self, *, all_versions=False, replaced=True):
        todo = deque()
        reached = {}
        live = set()
        receivers = defaultdict(set)
        called = defaultdict(dict)
        initialized = set()

        def add(m, cause, edge):
            if m and m not in reached and self.types.get(owner(m)) != "@boot":
                reached[m] = (cause, edge)
                todo.append(m)

        def initialize(cls, cause):
            for b in self.bases(cls):
                if b not in initialized:
                    initialized.add(b)
                    add(self.methods.get(b, {}).get("<clinit>()V"), cause, "init")

        def activate(cls, cause):
            if cls in live or self.types.get(cls, "@boot") == "@boot":
                return
            live.add(cls)
            initialize(cls, cause)
            for base in self.bases(cls):
                receivers[base].add(cls)
                for sig, source in called[base].items():
                    add(self.resolve(cls, sig), source, "override")
                for m in self.callbacks[base]:
                    add(m, cause, "callback")

        for m in sorted(self.roots | (self.not19 if all_versions else set())):
            add(m, None, "entry")
        while todo:
            m = todo.popleft()
            cls = owner(m)
            initialize(cls, m)
            if signature(m).startswith("<init>"):
                activate(cls, m)
            if replaced and m in self.hooks:
                continue
            for kind, pc, op, ref in self.edges.get(m, ()):
                if kind == "S" and not all_versions:
                    continue
                target = owner(ref)
                if op.startswith("reflect:"):
                    initialize(target, m)
                    names = op.partition(":")[2].split(",")
                    for sig, method in self.methods[target].items():
                        if sig.partition("(")[0] in names:
                            add(method, m, "reflect")
                elif op == "new-instance":
                    activate(target, m)
                elif op.startswith(("sget", "sput")):
                    initialize(target, m)
                elif op.startswith("invoke"):
                    sig = signature(ref)
                    add(self.resolve(target, sig), m, str(pc))
                    if op.startswith(("invoke-interface", "invoke-virtual")) and sig not in called[target]:
                        called[target][sig] = m
                        for sub in sorted(receivers[target]):
                            add(self.resolve(sub, sig), m, "override")
        return reached


def trace(reached, method):
    result = []
    while method in reached:
        parent, edge = reached[method]
        result.append(edge + " " + method)
        method = parent
    return " | ".join(reversed(result))


# These conditions involve object state or platform selection beyond the
# register analysis. Keep the exact caller, offset and reference in the TSV.
# Any change must surface again as a candidate, even inside a reviewed class.
CONDITIONS = {
    "spinner": "DropDownAdapter receives a null theme on 19 before instanceof ThemedSpinnerAdapter.",
    "visibility": "VirtualLayout attach runs with the visibility and elevation flags cleared. Visibility is reapplied afterwards.",
    "constraint-set": "No constraintSet or layoutDescription in the packaged layouts and no app calls to assign a ConstraintSet.",
    "compat-tint": "isCompatTintEnabled returns true. WrappedDrawableApi21 calls the Api14 tint implementation.",
    "bundle": "All supported Bundle inputs return before the Size checks. No Size or SizeF objects exist on 19.",
    "property": "AccessibilityViewProperty.frameworkAvailable compares SDK_INT with its 28 or 30 minimum.",
    "actions": "The patched node returns an empty action list. No iteration or construction of native actions.",
    "transition": "FragmentTransitionCompat21.canHandle returns false. No framework transition implementation is selected.",
    "hardware-bitmap": "HardwareConfigState.isHardwareConfigAllowed returns false before Bitmap.Config.HARDWARE.",
    "vector": "AnimatedVectorDrawableCompat has no framework delegate on 19. It uses the support animator.",
    "video-buffer": "VideoDecoder.handles rejects ByteBuffer sources before the MediaDataSource initializer.",
    "error-label": "KitKatWidgets.installErrors passes only the error message to this classifier for CertPathValidatorException.",
    "audio-offload": "DefaultAudioSink.isOffloadedPlayback skips the API 29 query and returns false on 19.",
    "codec-session": "MediaCodecRenderer.drmNeedsCodecReinitialization selects codec recreation for changed sessions below 23.",
    "tunneling": "Video tunneling needs an enabled track selector and a tunnel audio session. Neither is configured by the app.",
    "time-picker": "Only Material time-picker XML activates this chain. There is no time-picker launch in the app.",
    "shape": "Only library XML roots activate this drawable. No app reference to a non-round Material shape with compat shadow.",
    "status-bar": "LibsActivity requires the ABOUT_COLOR extra. The application does not set it.",
    "coroutines": "FastServiceLoaderKt detects Android. ExceptionsConstructorKt selects WeakMapCtorCache.",
    "serialization": "CachingKt.useClassValue is false when java.lang.ClassValue is absent.",
    "android10": "OkHttp selects AndroidPlatform on API 19. Android10Platform requires SDK 29.",
    "jdk9": "Dalvik selects AndroidPlatform instead of Jdk9Platform.",
    "retrofit": "Dalvik below API 24 selects base Reflection and BuiltInFactories, excluding Java 8 adapters.",
}


# Sorted identities of the 3,296 direct sites in the original 0.3.8 scan.
# A new reference with the same count also requires a fresh review.
BASELINE = "81ae366509e7bd9e441dfb65941baece13c7156b5544c37044bf9a13783bd4cf"


def site(row):
    return tuple(row[key] for key in ("dex", "caller", "code_unit", "reference"))


def classify(graph, audit, output, check=False):
    with Path(__file__).with_name("conditions.tsv").open() as f:
        conditions = {}
        for row in csv.DictReader(f, delimiter="\t"):
            if site(row) in conditions or row["condition"] not in CONDITIONS:
                raise ValueError("Invalid manual review " + str(site(row)))
            conditions[site(row)] = row["condition"]
    patched = graph.search()
    original = graph.search(replaced=False)
    modern = graph.search(replaced=False, all_versions=True)
    stats = Counter()
    seen = set()
    with audit.open() as f, output.open("w") as dest:
        reader = csv.DictReader(f, delimiter="\t")
        writer = csv.DictWriter(dest, reader.fieldnames + ["result", "path", "condition", "evidence"], delimiter="\t", lineterminator="\n")
        writer.writeheader()
        for row in reader:
            m = row["caller"]
            if m == "-":
                continue
            if site(row) in seen:
                raise ValueError("duplicate call site " + str(site(row)))
            seen.add(site(row))
            condition = ""
            proof = patched
            ref = row["reference"]
            boot = graph.resolve(owner(ref), signature(ref)) if "(" in ref else None
            skipped = any(kind == "S" and pc == int(row["code_unit"]) for kind, pc, _, _ in graph.edges.get(m, ()))
            if graph.types.get(owner(m)) != row["dex"]:
                result = "class-replaced"
            elif boot and graph.types[owner(boot)] == "@boot" and (
                    graph.flags[boot] & 1 or graph.flags[boot] & 4 and owner(boot) in graph.bases(owner(m))):
                result = "present-boot"
            elif row["local_path"] == "branch-skipped" or skipped:
                result = "local-branch"
            elif m in graph.not19:
                result, proof = "newer-callback", modern
            elif m in graph.hooks:
                result, proof = "replacement", original
            elif m in patched:
                condition = conditions.pop(site(row), "")
                result = "conditional" if condition else "candidate"
            elif m in original:
                result, proof = "caller-replaced", original
            elif m in modern:
                result, proof = "caller-branch", modern
            else:
                result = "no-static-path"
            stats[result] += 1
            writer.writerow(dict(row, result=result, path=trace(proof, m), condition=condition,
                                 evidence=CONDITIONS.get(condition, "")))
    print("methods", len(graph.flags), "roots", len(graph.roots), "live", len(patched),
          "unresolved", graph.unknown, "sites", sum(stats.values()), stats)
    digest = hashlib.sha256("".join("\t".join(row) + "\n" for row in sorted(seen)).encode()).hexdigest()
    if check and (conditions or graph.unknown or stats["candidate"] or digest != BASELINE):
        raise SystemExit(f"Review required: {stats['candidate']} new, {len(conditions)} stale, "
                         f"{sum(graph.unknown.values())} unresolved, {len(seen)} total, digest {digest}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for field in ("index", "apk", "audit", "output"):
        parser.add_argument(field, type=Path)
    parser.add_argument("--check", action="store_true", help="check the pinned 2.14.3.0 review")
    args = parser.parse_args()
    classify(Graph(args.index, args.apk), args.audit, args.output, args.check)
