package net.akaritakai.stream.script;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.chat.FortuneStoreMBean;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.json.ExceptionConverter;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.streamer.StreamerMBean;
import net.akaritakai.stream.telemetry.TelemetryStoreMBean;
import org.mozilla.javascript.*;
import org.quartz.utils.DBConnectionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.management.ObjectName;
import javax.script.ScriptException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.UncheckedIOException;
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
    private static final Pattern CRLF_TRIM = Pattern.compile("^[\r\n]*(.*?)[\r\n]*$");
    /** Run before each script to give it the standard console and localStorage; see the files. */
    private static final List<Prelude> PRELUDES = List.of(new Prelude("console.js"), new Prelude("storage.js"));
    /** The name scripts' own code is evaluated under, as with Rhino's javax.script engine. */
    private static final String SCRIPT_SOURCE_NAME = "eval";

    private record Prelude(String name, String code) {
        Prelude(String name) {
            this(name, readResource(name));
        }
    }

    /** Backs scripts' localStorage; null means the state store MBean. */
    private final Map<String, Object> _state;

    public ScriptManager(TouchTimer timer) {
        this((Map<String, Object>) null);
        timer.touch("ScriptManager: sandboxed Rhino {}", Context.class.getPackage().getImplementationVersion());
    }

    public ScriptManager() {
        this((Map<String, Object>) null);
    }

    /** For tests: state stands in for the state store behind scripts' localStorage. */
    ScriptManager(Map<String, Object> state) {
        _state = state;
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
        scope.put("localStorage", new ScriptStorage(
                _state != null ? _state : Utils.beanProxy(stateStoreName, StateStoreMBean.class), log));

        expose(scope, "chat", chatManagerName, ChatManagerMBean.class);
        expose(scope, "streamer", streamerName, StreamerMBean.class);
        expose(scope, "scriptManager", scriptManagerName, ScriptManagerMBean.class);
        expose(scope, "scheduleManager", scheduleManagerName, ScheduleManagerMBean.class);
        expose(scope, "telemetry", telemetryStoreName, TelemetryStoreMBean.class);
        expose(scope, "state", stateStoreName, StateStoreMBean.class);
        expose(scope, "fortune", fortuneStoreName, FortuneStoreMBean.class);

        try (Context cx = ScriptSandbox.CONTEXTS.enterContext()) {
            resultBuilder.success(false);
            Object result = run(cx, scope, stdout, task.getCode());
            resultBuilder.success(true);

            if (result != null) {
                resultBuilder.outputClassName(result.getClass().getName());
                if (result instanceof CharSequence || result instanceof Number) {
                    resultBuilder.output(result.toString());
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
            if (e instanceof RhinoException re) {
                // Reported as Rhino's javax.script engine did, so the message, file and line stay the same.
                e = new ScriptException(ScriptSandbox.explain(re.getMessage()), re.sourceName(), re.lineNumber(),
                        re.columnNumber());
            }
            resultBuilder.exception(ExceptionConverter.INSTANCE.convert(e));
        } finally {
            resultBuilder.stdout(stdout.toString());
        }
        return resultBuilder.build();
    }

    /**
     * Evaluates the preludes and then the script in a fresh scope, so nothing is shared between runs.
     * The scope holds Rhino's safe standard objects (no java or Packages), the given objects and a print
     * that writes to this run's output; scripts' result is converted as Rhino's javax.script engine did.
     */
    private static Object run(Context cx, Map<String, Object> globals, StringWriter stdout, String code) {
        ScriptableObject scope = cx.initSafeStandardObjects();
        globals.forEach((name, value) -> ScriptableObject.putProperty(scope, name, value instanceof Class<?> type
                ? new NativeJavaClass(scope, type) : Context.javaToJS(value, scope, cx)));
        scope.defineProperty("print", new BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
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
            cx.evaluateString(scope, prelude.code(), prelude.name(), 1, null);
        }
        return Context.jsToJava(cx.evaluateString(scope, code, SCRIPT_SOURCE_NAME, 1, null), Object.class);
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
