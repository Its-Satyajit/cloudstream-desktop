package android.content;

/**
 * Minimal Android Context compat for DEX-converted CloudStream plugins.
 *
 * Provides only a concrete type for plugins compiled against Android's
 * Plugin.load(Context) signature. No Android runtime/services/resources are
 * implemented. Any Android-specific method call will fail clearly
 * (NoSuchMethodError / UnsupportedOperationException where explicitly added).
 */
public class Context {
    public Context() {}
}
