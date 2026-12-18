package androidx.savedstate;

/** Compile-only signature for the interface supplied by the app at runtime. */
public final class SavedStateRegistry {
    public interface SavedStateProvider {
        android.os.Bundle saveState();
    }
}
