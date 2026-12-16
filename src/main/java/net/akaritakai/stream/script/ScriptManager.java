package net.akaritakai.stream.script;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.chat.FortuneStoreMBean;
import net.akaritakai.stream.config.ScriptFetchConfig;
import net.akaritakai.stream.discord.DiscordManagerMBean;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.json.ExceptionConverter;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.streamer.StreamerMBean;
import net.akaritakai.stream.telemetry.TelemetryStoreMBean;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeJavaClass;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.Undefined;
import org.quartz.utils.DBConnectionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.management.ObjectName;
import javax.script.ScriptException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static net.akaritakai.stream.config.GlobalNames.*;

public class ScriptManager implements ScriptManagerMBean {

    private static final Logger LOG = LoggerFactory.getLogger(ScriptManager.class);
    /** The name scripts' own code is evaluated under, seen in their errors. */
    private static final String SCRIPT_SOURCE_NAME = "eval";
    private static final String RESULT_TO_JSON = "(function (value) {\n"
            + "  function text(v) { try { return String(v); } catch (e) { return Object.prototype.toString.call(v); } }\n"
            + "  try { var json = JSON.stringify(value); return json === undefined ? text(value) : json; }\n"
            + "  catch (e) { return text(value); }\n"
            + "})";
    private static final Pattern CRLF_TRIM = Pattern.compile("^[\r\n]*(.*?)[\r\n]*$");
    /**
     * Run before each script to give it the standard console and localStorage, fetch, CSV, string helpers
     * (stripArticles, parseTitleNumber, interpolate) and task helpers (sleep, waitUntilTimeOfDay); see the files.
     */
    private static final List<Prelude> PRELUDES = Stream.of("console.js", "storage.js", "fetch.js", "csv.js",
            "stringutils.js", "taskutils.js").map(name -> new Prelude(name, readResource(name))).toList();

    private record Prelude(String name, String code) {
    }

    /** Backs scripts' localStorage; null means the state store MBean. */
    private final Map<String, Object> _state;
    /** Sites scripts may fetch() from, and fetch's limits. */
    private final ScriptFetchConfig _fetchConfig;
    private final List<ScriptFetch.Site> _fetchSites;
    private final HttpClient _httpClient;

    public ScriptManager(TouchTimer timer, ScriptFetchConfig fetchConfig) {
        this((Map<String, Object>) null, fetchConfig != null ? fetchConfig : ScriptFetchConfig.NONE);
        timer.touch("ScriptManager: sandboxed Rhino {}", Context.class.getPackage().getImplementationVersion());
    }

    public ScriptManager() {
        this(null);
    }

    /** For tests: state stands in for the state store behind scripts' localStorage. */
    ScriptManager(Map<String, Object> state) {
        this(state, ScriptFetchConfig.NONE);
    }

    ScriptManager(Map<String, Object> state, ScriptFetchConfig fetchConfig) {
        _state = state;
        _fetchConfig = Objects.requireNonNull(fetchConfig);
        _fetchSites = ScriptFetch.parseAllowlist(fetchConfig.getAllowlist(), LOG);
        _httpClient = ScriptFetch.newClient(fetchConfig);
    }

    private static String readResource(String name) {
        try (InputStream in = ScriptManager.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Logger getLogger(TaskEntry task) {
        return LoggerFactory.getLogger(getClass().getPackageName()
                + "." + (task.getGroup() != null ? task.getGroup() : "none")
                + "." + (task.getName() != null ? task.getName() : "NoName"));
    }

    private static CharSequence trimCrLf(CharSequence source) {
        Matcher m = CRLF_TRIM.matcher(source);
        return m.matches() ? source.subSequence(m.start(1), m.end(1)) : source;
    }


    @Override
    public TaskResult executeTask(TaskEntry task, Map<String, Object> jobData) {
        Objects.requireNonNull(task);
        TaskResult.TaskResultBuilder resultBuilder = TaskResult.builder()
                .name(task.getName());
        if (task.getGroup() != null) {
            resultBuilder.group(task.getGroup());
        }
        Logger log = getLogger(task);
        AtomicInteger logSequence = new AtomicInteger();

        StringWriter stdout = new StringWriter() {
            private int position;
            @Override
            public void flush() {
                super.flush();
                synchronized (getBuffer()) {
                    log.info("[{}] {}", String.format("%04d", logSequence.incrementAndGet()),
                            trimCrLf(getBuffer().subSequence(position, getBuffer().length())));
                    position = getBuffer().length();
                }
            }
        };

        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("log", scriptLog(log));
        scope.put("job", jobData);
        scope.put("console", new ScriptConsole(log, logSequence));
        scope.put("__tasks", new ScriptTasks());
        scope.put("CSV", new ScriptCsv());
        scope.put("fetch", new ScriptFetch(_fetchConfig, _fetchSites, _httpClient, log));
        Map<String, Object> variables = _state != null ? _state : Utils.beanProxy(stateStoreName, StateStoreMBean.class);
        scope.put("localStorage", new ScriptStorage(variables, log));
        scope.put("__interpolator", new ScriptInterpolator(variables, jobData));

        expose(scope, "chat", chatManagerName, ChatManagerMBean.class);
        expose(scope, "streamer", streamerName, StreamerMBean.class);
        expose(scope, "scriptManager", scriptManagerName, ScriptManagerMBean.class);
        expose(scope, "scheduleManager", scheduleManagerName, ScheduleManagerMBean.class);
        expose(scope, "telemetry", telemetryStoreName, TelemetryStoreMBean.class);
        expose(scope, "state", stateStoreName, StateStoreMBean.class);
        expose(scope, "fortune", fortuneStoreName, FortuneStoreMBean.class);
        expose(scope, "discord", discordManagerName, DiscordManagerMBean.class);

        resultBuilder.success(false);
        // This is the context already entered on this thread, if there is one, such as one that can be stopped.
        try (Context cx = ScriptContextFactory.enterSandbox()) {
            Scriptable globals = globals(cx, scope, stdout);
            Object result = run(cx, globals, task.getCode());
            resultBuilder.success(true);

            if (result != null) {
                resultBuilder.outputClassName(result.getClass().getName());
                if (result instanceof CharSequence || result instanceof Number) {
                    resultBuilder.output(result.toString());
                } else if (isScriptValue(result)) {
                    resultBuilder.output(toJson(cx, globals, result));
                } else {
                    try {
                        resultBuilder.output(new ObjectMapper().writeValueAsString(result));
                    } catch (JsonMappingException e) {
                        log.warn("serialization", e);
                        resultBuilder.output(result.toString());
                    }
                }
            }
        } catch (Throwable e) {
            log.debug("Exception", e);
            resultBuilder.success(false);
            if (e instanceof RhinoException re) {
                e = new ScriptException(ScriptSandbox.explain(re.getMessage()), re.sourceName(), re.lineNumber(),
                        re.columnNumber());
            }
            resultBuilder.exception(ExceptionConverter.INSTANCE.convert(e));
        } finally {
            resultBuilder.stdout(stdout.toString());
        }
        return resultBuilder.build();
    }

    /** A JavaScript object (a Date, array, plain object, function...) rather than a Java one. */
    private static boolean isScriptValue(Object value) {
        return value.getClass().getName().startsWith("org.mozilla.javascript.");
    }

    /**
     * A JavaScript value as JSON.stringify gives it, so Dates become ISO-8601 strings wherever they are;
     * its text when it has no JSON (a function, a cycle). Jackson can't do this: it would walk Rhino's
     * internals outside the engine.
     */
    private static String toJson(Context cx, Scriptable globals, Object value) {
        Function json = (Function) cx.evaluateString(globals, RESULT_TO_JSON, "result", 1, null);
        return Context.toString(json.call(cx, globals, globals, new Object[]{value}));
    }

    /**
     * A fresh global scope, so nothing is shared between runs: Rhino's safe standard objects (no java or
     * Packages), the given objects, a print that writes to this run's output, and the preludes' helpers.
     */
    private static Scriptable globals(Context cx, Map<String, Object> given, StringWriter stdout) {
        ScriptableObject globals = cx.initSafeStandardObjects();
        given.forEach((name, value) -> ScriptableObject.putProperty(globals, name, value instanceof Class<?> type
                ? new NativeJavaClass(globals, type) : Context.javaToJS(value, globals, cx)));
        globals.defineProperty("print", new BaseFunction(globals, ScriptableObject.getFunctionPrototype(globals)) {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                // Like Rhino's javax.script print: the arguments with no separator, then a newline.
                StringBuilder line = new StringBuilder();
                for (Object arg : args) {
                    line.append(Context.toString(arg));
                }
                stdout.write(line.append('\n').toString());
                stdout.flush();
                return Undefined.instance;
            }

            @Override
            public String getFunctionName() {
                return "print";
            }
        }, ScriptableObject.DONTENUM);
        for (Prelude prelude : PRELUDES) {
            cx.evaluateString(globals, prelude.code(), prelude.name(), 1, null);
        }
        return globals;
    }

    /**
     * Runs a script's code and gives its last value as a Java object. The script's own top-level variables go
     * in an object in front of the globals, so they can't change the helpers it was given.
     */
    private static Object run(Context cx, Scriptable globals, String code) {
        Scriptable scope = new NativeObject();
        scope.setPrototype(globals);
        scope.setParentScope(null);
        Function awaitSync = (Function) ScriptableObject.getProperty(globals, "awaitSync");
        Object result = cx.evaluateString(scope, code, SCRIPT_SOURCE_NAME, 1, null);
        // A promise result is its settled value, and a rejection fails the run. One call is enough: a promise
        // never settles with another promise as its value.
        return Context.jsToJava(awaitSync.call(cx, globals, globals, new Object[]{result}), Object.class);
    }

    /**
     * The script's logger as a plain SLF4J {@link Logger}: a proxy, so scripts can log but can't reach the
     * logging implementation behind it.
     */
    private static Logger scriptLog(Logger log) {
        return (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[]{Logger.class},
                (proxy, method, args) -> {
                    try {
                        return method.invoke(log, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private void expose(Map<String, Object> scope, String name, ObjectName objectName, Class<?> beanClass) {
        assert beanClass.isInterface() && beanClass.getSimpleName().endsWith("MBean");

        scope.put(name, Utils.beanProxy(objectName, beanClass));

        HashSet<Class<?>> seen = new HashSet<>();

        for (Method m : beanClass.getMethods()) {
            exposeForMethod(scope, m, seen);
        }
    }

    private void exposeType(Map<String, Object> scope, Class<?> type, HashSet<Class<?>> seen) {
        if (type == null || !seen.add(type)) {
            return;
        }

        if (type.getPackageName().startsWith("net.akaritakai.stream.models.")
                && Stream.of(type.getMethods()).anyMatch(m -> Modifier.isStatic(m.getModifiers()))) {
            LOG.debug("Exposing {}", type.getName());
            scope.put(type.getSimpleName(), type);
        }

        for (Class<?> cls : type.getClasses()) {
            exposeType(scope, cls.componentType(), seen);
            if (!type.isPrimitive() && !scope.containsKey(cls.getSimpleName())) {
                for (Method m : cls.getMethods()) {
                    exposeForMethod(scope, m, seen);
                }
            }
        }
    }

    private void exposeForMethod(Map<String, Object> scope, Method m, HashSet<Class<?>> seen) {
        exposeType(scope, m.getReturnType(), seen);
        for (Class<?> type : m.getParameterTypes()) {
            exposeType(scope, type, seen);
        }
    }

    private Connection getConnection() throws SQLException {
        return DBConnectionManager.getInstance().getConnection("myDS");
    }

    @Override
    public TaskEntry loadTask(String name, String group) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT SCRIPT_NAME,SCRIPT_GROUP,SCRIPT_TEXT" +
                     " FROM SCRIPT_STORE WHERE SCRIPT_NAME=? AND SCRIPT_GROUP=?")) {
            stmt.setString(1, name);
            stmt.setString(2, group);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return TaskEntry.builder()
                            .name(rs.getString(1))
                            .group(rs.getString(2))
                            .code(rs.getString(3))
                            .build();
                }
            }
        }
        throw new NoSuchElementException();
    }

    @Override
    public boolean saveTask(TaskEntry task) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("REPLACE INTO SCRIPT_STORE" +
                     " (SCRIPT_NAME, SCRIPT_GROUP, SCRIPT_TEXT) VALUES (?,?,?)")) {
            stmt.setString(1, task.getName());
            stmt.setString(2, task.getGroup());
            stmt.setString(3, task.getCode());
            return stmt.executeUpdate() == 1;
        }
    }

    @Override
    public boolean deleteTask(String name, String group) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("DELETE FROM SCRIPT_STORE"
                     + " WHERE SCRIPT_NAME=? AND SCRIPT_GROUP=?")) {
            stmt.setString(1, name);
            stmt.setString(2, group);
            return stmt.executeUpdate() > 0;
        }
    }

    @Override
    public Set<String> getAllTaskGroups() throws SQLException {
        HashSet<String> groupNames = new HashSet<>();
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT DISTINCT SCRIPT_GROUP FROM SCRIPT_STORE");
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                groupNames.add(rs.getString(1));
            }
        }
        return groupNames;
    }

    @Override
    public Set<String> getAllTaskNames(String group) throws SQLException {
        HashSet<String> groupNames = new HashSet<>();
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT SCRIPT_NAME FROM SCRIPT_STORE WHERE SCRIPT_GROUP=?")) {
            stmt.setString(1, group);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    groupNames.add(rs.getString(1));
                }
            }
        }
        return groupNames;
    }

}
