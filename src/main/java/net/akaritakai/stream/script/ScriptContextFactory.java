package net.akaritakai.stream.script;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.Scriptable;

import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import javax.script.ScriptException;

/** Rhino contexts set up as the script engine's own, which it doesn't give access to. */
class ScriptContextFactory extends ContextFactory {
    private static final ScriptContextFactory INSTANCE = new ScriptContextFactory();

    @Override
    protected void onContextCreated(Context context) {
        context.setLanguageVersion(Context.VERSION_ES6);
    }

    @Override
    protected boolean hasFeature(Context context, int feature) {
        return feature == Context.FEATURE_INTEGER_WITHOUT_DECIMAL_PLACE || super.hasFeature(context, feature);
    }

    /**
     * Evaluates a script as engine.eval does, except that it keeps its own top-level variables in an ordinary
     * JavaScript object, in front of the bindings. The engine would keep them in the bindings, where const doesn't
     * work: it fails with a NullPointerException.
     */
    static Object eval(ScriptEngine engine, ScriptContext bindings, String code) throws ScriptException {
        // This is the context already entered on this thread, if there is one, such as one with a timeout.
        try (Context context = INSTANCE.enterContext()) {
            Scriptable scope = new NativeObject();
            scope.setPrototype((Scriptable) engine.eval("this", bindings));
            scope.setParentScope(null);
            return Context.jsToJava(context.evaluateString(scope, code, "eval", 1, null), Object.class);
        } catch (RhinoException e) {
            throw new ScriptException(e.getMessage(), e.sourceName(), e.lineNumber(), e.columnNumber());
        }
    }
}
