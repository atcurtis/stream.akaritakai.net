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
import org.quartz.utils.DBConnectionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.management.ObjectName;
import javax.script.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static net.akaritakai.stream.config.GlobalNames.*;

public class ScriptManager implements ScriptManagerMBean {

    private static final Logger LOG = LoggerFactory.getLogger(ScriptManager.class);
    private static final String RESULT_BINDING = "__scriptResult__";
    private static final String RESULT_TO_JSON = "(function (value) {\n"
            + "  function text(v) { try { return String(v); } catch (e) { return Object.prototype.toString.call(v); } }\n"
            + "  try { var json = JSON.stringify(value); return json === undefined ? text(value) : json; }\n"
            + "  catch (e) { return text(value); }\n"
            + "})(" + RESULT_BINDING + ")";
    private static final Pattern CRLF_TRIM = Pattern.compile("^[\r\n]*(.*?)[\r\n]*$");
    /**
     * Run before each script to give it the standard console and localStorage, fetch, CSV, string helpers
     * (stripArticles, parseTitleNumber, interpolate) and task helpers (waitUntilTimeOfDay); see the files.
     */
    private static final List<String> PRELUDES = List.of(readResource("console.js"), readResource("storage.js"),
            readResource("fetch.js"), readResource("csv.js"),
            readResource("stringutils.js"), readResource("taskutils.js"));

    /**
     * Only a template: each run gets a fresh engine from its factory, because a Rhino engine shares its
     * standard objects (Array, JSON, Math...) and its print output between everything it evaluates.
     */
    private final ScriptEngine _scriptEngine;
    /** Backs scripts' localStorage; null means the state store MBean. */
    private final Map<String, Object> _state;
    /** Sites scripts may fetch() from, and fetch's limits. */
    private final ScriptFetchConfig _fetchConfig;
    private final List<ScriptFetch.Site> _fetchSites;
    private final HttpClient _httpClient;

    public ScriptManager(TouchTimer timer, ScriptFetchConfig fetchConfig) {
        this(new ScriptEngineManager().getEngineByMimeType("application/javascript"), null,
                fetchConfig != null ? fetchConfig : ScriptFetchConfig.NONE);
        LOG.info("ScriptEngine: {}", _scriptEngine);

        Bindings bindings = _scriptEngine.getBindings(ScriptContext.ENGINE_SCOPE);
        bindings.put("polyglot.js.allowHostAccess", true);
        bindings.put("polyglot.js.allowHostClassLookup", (Predicate<String>) s -> {
            LOG.warn("ScriptEngine class lookup: {}", s);
            return true;
        });
        timer.touch("ScriptEngine: {}", _scriptEngine);
    }

    public ScriptManager(ScriptEngine scriptEngine) {
        this(scriptEngine, null);
    }

    /** For tests: state stands in for the state store behind scripts' localStorage. */
    ScriptManager(ScriptEngine scriptEngine, Map<String, Object> state) {
        this(scriptEngine, state, ScriptFetchConfig.NONE);
    }

    ScriptManager(ScriptEngine scriptEngine, Map<String, Object> state, ScriptFetchConfig fetchConfig) {
        _scriptEngine = scriptEngine;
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

        ScriptContext context = new SimpleScriptContext();
        ScriptEngine engine = _scriptEngine.getFactory().getScriptEngine();
        context.setBindings(engine.createBindings(), ScriptContext.ENGINE_SCOPE);
        context.setReader(Reader.nullReader());
        context.setErrorWriter(new StringWriter() {
            @Override
            public void flush() {
                super.flush();
                synchronized (getBuffer()) {
                    log.warn("[{}] {}", String.format("%04d", logSequence.incrementAndGet()),
                            trimCrLf(getBuffer().toString()));
                    getBuffer().setLength(0);
                }
            }
        });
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
        context.setWriter(stdout);

        Bindings scope = context.getBindings(ScriptContext.ENGINE_SCOPE);

        scope.put("polyglot.js.allowHostAccess", true);
        scope.put("polyglot.js.allowHostClassLookup", new Predicate<String>() {
            @Override
            public boolean test(String className) {
                LOG.info("Class Lookup: {}", className);
                return true;
            }
        });

        scope.put("log", log);
        scope.put("job", jobData);
        scope.put("console", new ScriptConsole(log, logSequence));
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

        try {
            resultBuilder.success(false);
            for (String prelude : PRELUDES) {
                engine.eval(prelude, context);
            }
            Object result = engine.eval(new StringReader(task.getCode()), context);

            if (result != null) {
                // A promise result is its settled value, and a rejection fails the run. awaitSync comes from
                // taskutils.js, which is evaluated in this task's context, not the engine's default context
                // that Invocable.invokeFunction would use. One call is enough: a promise never settles with
                // another promise as its value.
                scope.put(RESULT_BINDING, result);
                try {
                    result = engine.eval("awaitSync(" + RESULT_BINDING + ")", context);
                } finally {
                    scope.remove(RESULT_BINDING);
                }

                resultBuilder.success(true);

                resultBuilder.outputClassName(result.getClass().getName());
                if (result instanceof CharSequence || result instanceof Number) {
                    resultBuilder.output(result.toString());
                } else if (isScriptValue(result)) {
                    resultBuilder.output(toJson(engine, context, scope, result));
                } else {
                    try {
                        resultBuilder.output(new ObjectMapper().writeValueAsString(result));
                    } catch (JsonMappingException e) {
                        log.warn("serialization", e);
                        resultBuilder.output(result.toString());
                    }
                }
            } else {
                resultBuilder.success(true);
            }
        } catch (Throwable e) {
            log.debug("Exception", e);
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
    private static String toJson(ScriptEngine engine, ScriptContext context, Bindings scope, Object value)
            throws ScriptException {
        scope.put(RESULT_BINDING, value);
        try {
            return String.valueOf(engine.eval(RESULT_TO_JSON, context));
        } finally {
            scope.remove(RESULT_BINDING);
        }
    }

    private void expose(Bindings scope, String name, ObjectName objectName, Class<?> beanClass) {
        assert beanClass.isInterface() && beanClass.getSimpleName().endsWith("MBean");

        scope.put(name, Utils.beanProxy(objectName, beanClass));

        HashSet<Class<?>> seen = new HashSet<>();

        for (Method m : beanClass.getMethods()) {
            exposeForMethod(scope, m, seen);
        }
    }

    private void exposeType(Bindings scope, Class<?> type, HashSet<Class<?>> seen) {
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

    private void exposeForMethod(Bindings scope, Method m, HashSet<Class<?>> seen) {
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
