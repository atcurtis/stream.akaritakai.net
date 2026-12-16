package net.akaritakai.stream.script;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;

/**
 * The only maker of contexts that run scripts, so that every one of them is sandboxed: see {@link ScriptSandbox}.
 * Otherwise they are set up as those of Rhino's javax.script engine, which scripts used to run on.
 */
class ScriptContextFactory extends ContextFactory {
    private static final ScriptContextFactory INSTANCE = new ScriptContextFactory();

    /** The context this thread is already in, or else a new one. */
    static Context enterSandbox() {
        Context context = INSTANCE.enterContext();
        if (!(context.getFactory() instanceof ScriptContextFactory)) {
            context.close();
            throw new IllegalStateException("This thread is in a context that isn't sandboxed");
        }
        return context;
    }

    @Override
    protected void onContextCreated(Context context) {
        super.onContextCreated(context);
        context.setLanguageVersion(Context.VERSION_ES6);
        context.setClassShutter(ScriptSandbox.SHUTTER);
    }

    @Override
    protected boolean hasFeature(Context context, int feature) {
        return feature == Context.FEATURE_INTEGER_WITHOUT_DECIMAL_PLACE || super.hasFeature(context, feature);
    }
}
