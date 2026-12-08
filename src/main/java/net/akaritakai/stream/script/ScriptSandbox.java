package net.akaritakai.stream.script;

import org.mozilla.javascript.ClassShutter;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What scripts may touch on the Java side. Scripts start from Rhino's "safe" standard objects, which leave
 * out {@code java}, {@code Packages} and the other ways of naming Java classes, so they can only use the Java
 * objects {@link ScriptManager} gives them. The {@link ClassShutter} then decides which of those objects'
 * classes, and the classes of whatever their methods return, scripts may use. Rhino checks an object's
 * concrete class, not its interfaces, so the list names the classes scripts actually receive.
 */
final class ScriptSandbox {
    /** Value types scripts receive from the objects they are given. */
    private static final Set<String> CLASSES = Set.of(
            "java.lang.Object", "java.lang.String", "java.lang.Boolean", "java.lang.Character",
            "java.lang.Byte", "java.lang.Short", "java.lang.Integer", "java.lang.Long",
            "java.lang.Float", "java.lang.Double", "java.lang.Enum",
            "java.math.BigDecimal", "java.math.BigInteger",
            "org.quartz.JobDataMap",
            ScriptConsole.class.getName(), ScriptStorage.class.getName());

    /** Packages of plain values: collections, dates and times, and the project's request/response models. */
    private static final List<String> PACKAGES = List.of("java.util.", "java.time.", "net.akaritakai.stream.models.");

    /** Parts of java.util that do more than hold values. */
    private static final List<String> EXCLUDED = List.of(
            "java.util.ServiceLoader", "java.util.concurrent.", "java.util.jar.", "java.util.zip.",
            "java.util.logging.", "java.util.prefs.", "java.util.spi.", "java.util.random.");

    /**
     * JDK proxies: the JMX handles (chat, state, ...) and the script's log. Their only methods are their
     * interfaces' (and equals/hashCode/toString); their invocation handlers are out of reach.
     */
    private static final Pattern PROXY = Pattern.compile("(jdk\\.proxy\\d+|com\\.sun\\.proxy)\\.\\$Proxy\\d+");

    static final ClassShutter SHUTTER = ScriptSandbox::visibleToScripts;

    /** Globals Rhino uses for Java access, left out of the safe standard objects. */
    private static final Pattern JAVA_GLOBAL = Pattern.compile(
            "\"(java|javax|org|com|edu|net|Packages|JavaImporter|JavaAdapter|getClass)\" is not defined");
    /** Rhino's message when the class shutter refuses a class. */
    private static final Pattern SHUT_OUT = Pattern.compile("^Access to Java class (\"[^\"]+\") is prohibited\\.");

    /**
     * Creates each script's context with the settings Rhino's javax.script engine used (ES6, integers
     * printed without ".0", debug information for line numbers), plus the class shutter.
     */
    static final ContextFactory CONTEXTS = new ContextFactory() {
        @Override
        protected boolean hasFeature(Context cx, int featureIndex) {
            if (featureIndex == Context.FEATURE_INTEGER_WITHOUT_DECIMAL_PLACE) {
                return true;
            }
            return super.hasFeature(cx, featureIndex);
        }

        @Override
        protected void onContextCreated(Context cx) {
            super.onContextCreated(cx);
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setGeneratingDebug(true);
            cx.setClassShutter(SHUTTER);
        }
    };

    private ScriptSandbox() {
    }

    static boolean visibleToScripts(String className) {
        if (CLASSES.contains(className) || PROXY.matcher(className).matches()) {
            return true;
        }
        for (String excluded : EXCLUDED) {
            if (className.startsWith(excluded)) {
                return false;
            }
        }
        for (String allowed : PACKAGES) {
            if (className.startsWith(allowed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A clearer message when a script names a Java package or class, e.g.
     * {@code Java classes are not available to scripts: "java" is not defined.}, or uses an object whose class
     * is shut out, e.g. {@code Java class "java.lang.Class" is not available to scripts.}; otherwise the message
     * as is.
     */
    static String explain(String message) {
        if (message == null) {
            return null;
        }
        Matcher shut = SHUT_OUT.matcher(message);
        if (shut.find()) {
            return shut.replaceFirst("Java class $1 is not available to scripts.");
        }
        Matcher m = JAVA_GLOBAL.matcher(message);
        return m.find() ? "Java classes are not available to scripts: " + message : message;
    }
}
