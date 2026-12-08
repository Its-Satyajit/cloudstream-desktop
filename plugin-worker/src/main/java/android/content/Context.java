package android.content;

/**
 * Minimal Android Context compat for DEX-converted CloudStream plugins.
 *
 * This exists only to satisfy class-resolution for plugins compiled against
 * Android's BasePlugin.load(Context) signature. It provides NO Android runtime
 * behavior. Any method call not present on java.lang.Object will fail with
 * NoSuchMethodError at runtime (fail-clear).
 */
public abstract class Context {
    protected Context() {}
}
