"""Select shared UI code for the local 2.14.3 viewer build."""
from hashlib import sha256
from pathlib import Path
import sys


def source(name, digest):
    data = (Path(__file__).parent / "membership" / name).read_bytes()
    if sha256(data).hexdigest() != digest:
        raise ValueError(f"Review the viewer subset before using the changed {name}")
    return data.decode("utf-8")


def prepare(dest):
    # Only UpperLocaleProvider's install() is needed. Keep the normal API 19
    # startup and provider methods without bringing the original probe along.
    base = source("LocaleProvider.java", "1c7c1302387fc124498945a87e5c1eca20907e39ad81df63b0076d9d09c0def4")
    base = base.replace("public class LocaleProvider", "public abstract class LocaleProvider")
    base = (base[:base.index("    protected boolean install(")]
            + "    protected abstract boolean install(Context context) throws ReflectiveOperationException;\n\n"
            + base[base.index("    @Override public String getType("):])

    # Existing UI experiments register login and session-cookie hooks in
    # super.registerHooks(). Omit both their registrations and implementations.
    ui = source("UiCompatProvider.java", "cf49b50585e64ffea6a934a18a5ac8c6700f2fd501d68bc89dc15ddc6a7f34ed")
    ui = (ui[:ui.index('        installed |= installIfPresent("login guide"')]
          + ui[ui.index('        installed |= installIfPresent("version hooks"'):
               ui.index("    private static void installLoginGuide(")]
          + ui[ui.index("    private static void installNotification("):])
    dest.mkdir()
    (dest / "LocaleProvider.java").write_text(base, encoding="utf-8")
    (dest / "UiCompatProvider.java").write_text(ui, encoding="utf-8")


if __name__ == "__main__":
    prepare(Path(sys.argv[1]))
