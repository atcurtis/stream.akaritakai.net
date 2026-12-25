package net.akaritakai.stream;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.ProxyOptions;
import io.vertx.core.net.ProxyType;
import io.vertx.ext.web.RoutingContext;
import io.vertx.micrometer.MicrometerMetricsFactory;
import io.vertx.micrometer.MicrometerMetricsOptions;
import io.vertx.micrometer.VertxJmxMetricsOptions;
import io.vertx.ext.web.handler.FileSystemAccess;
import io.vertx.ext.web.handler.StaticHandler;
import net.akaritakai.stream.chat.ChatManager;
import net.akaritakai.stream.chat.EmojiStore;
import net.akaritakai.stream.chat.FortuneStore;
import net.akaritakai.stream.config.Config;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.config.DurationArgumentType;
import net.akaritakai.stream.config.EmojiArguments;
import net.akaritakai.stream.config.InstantArgumentType;
import net.akaritakai.stream.config.Options;
import net.akaritakai.stream.config.ShutdownAction;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.handler.*;
import net.akaritakai.stream.handler.info.LogFetchHandler;
import net.akaritakai.stream.handler.info.LogSendHandler;
import net.akaritakai.stream.handler.info.ServerStatusHandler;
import net.akaritakai.stream.models.info.ServerStats;
import net.akaritakai.stream.handler.telemetry.TelemetryFetchHandler;
import net.akaritakai.stream.handler.telemetry.TelemetrySendHandler;
import net.akaritakai.stream.log.DashboardLogAppender;
import net.akaritakai.stream.log.LevelColourConverter;
import net.akaritakai.stream.net.DataUrlStreamHandlerFactory;
import net.akaritakai.stream.net.HttpsCertificate;
import net.akaritakai.stream.scheduling.EventTriggers;
import net.akaritakai.stream.scheduling.ScheduleManager;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.scheduling.StateStore;
import net.akaritakai.stream.discord.DiscordManager;
import net.akaritakai.stream.script.ScriptManager;
import net.akaritakai.stream.streamer.Streamer;
import net.akaritakai.stream.telemetry.TelemetryStore;
import net.sourceforge.argparse4j.ArgumentParsers;
import net.sourceforge.argparse4j.helper.HelpScreenException;
import net.sourceforge.argparse4j.impl.Arguments;
import net.sourceforge.argparse4j.inf.*;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import javax.management.MBeanServer;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;

import static net.akaritakai.stream.config.GlobalNames.*;

public class Main {

    private static final Logger LOG;
    static {
        DataUrlStreamHandlerFactory.register();

        File cfg = new File("logback.xml");
        if (cfg.exists() && System.getProperty("logback.configurationFile") == null) {
            System.setProperty("logback.configurationFile", cfg.getAbsolutePath());
        }
        if (!SLF4JBridgeHandler.isInstalled()) {
            SLF4JBridgeHandler.removeHandlersForRootLogger();
            SLF4JBridgeHandler.install();
        }
        LOG = LoggerFactory.getLogger(Main.class);
    }

    private final String version = getClass().getPackage().getImplementationVersion();
    private RouterHelper router;
    private int exitCode = 1;
    private Executor shutdownExecutor = Runnable::run;
    private final Options opt = new Options();

    public enum Command {
        RUN,
        STREAM_START, STREAM_PREFETCH, STREAM_STOP, STREAM_PAUSE, STREAM_RESUME,
        CHAT_CLEAR, CHAT_ENABLE, CHAT_DISABLE, CHAT_WRITE, CHAT_CMD, CHAT_SETEMOJI,
        HEALTH,
        TIME,
    }

    private Main() {
        LoggerContext logCtx = (LoggerContext) LoggerFactory.getILoggerFactory();

        PatternLayoutEncoder logEncoder = new PatternLayoutEncoder();
        logEncoder.setContext(logCtx);
        logEncoder.setPattern("%-12date{YYYY-MM-dd HH:mm:ss.SSS} %-5level - %msg%n");
        logEncoder.start();

        ConsoleAppender<ILoggingEvent> logConsoleAppender = new ConsoleAppender<>();
        logConsoleAppender.setContext(logCtx);
        logConsoleAppender.setName("console");
        logConsoleAppender.setEncoder(logEncoder);
        logConsoleAppender.start();

        // The dashboard's log viewer shows each event, stack trace included, in its level's colour.
        LayoutWrappingEncoder<ILoggingEvent> dashboardEncoder = new LayoutWrappingEncoder<>();
        dashboardEncoder.setContext(logCtx);
        dashboardEncoder.setLayout(LevelColourConverter.patternLayout(logCtx,
                "%levelColour(%-12date{YYYY-MM-dd HH:mm:ss.SSS} %-5level - %msg%n%ex)"));
        dashboardEncoder.start();

        DashboardLogAppender<ILoggingEvent> dashboardLogAppender = new DashboardLogAppender<>();
        dashboardLogAppender.setContext(logCtx);
        dashboardLogAppender.setName("dashboard");
        dashboardLogAppender.setEncoder(dashboardEncoder);
        dashboardLogAppender.setImmediateFlush(true);
        dashboardLogAppender.setOutputStream(DashboardLogAppender.getGlobalOutputStream());
        dashboardLogAppender.start();

        ch.qos.logback.classic.Logger log = logCtx.getLogger(ROOT_LOGGER_NAME);
        log.setAdditive(true);
        log.setLevel(Level.INFO);
        //log.addAppender(logConsoleAppender);
        log.addAppender(dashboardLogAppender);
    }

    private void handleArguments(String[] args) {
        ArgumentParser argumentParser = ArgumentParsers.newFor("StreamServer")
                .addHelp(true)
                .terminalWidthDetection(true)
                .singleMetavar(true)
                .build()
                .defaultHelp(true)
                .description("A basic video sharing and streaming service")
                .version(version);
        argumentParser.addArgument("--version")
                .help("Print build version")
                .action(Arguments.version());
        argumentParser.addArgument("-f", "--configFile")
                .dest("configFile")
                .help("Configuration file")
                .metavar("FILE")
                .type(Arguments.fileType().verifyIsFile().verifyCanRead())
                .action(new LoadConfig());
        argumentParser.addArgument("-p", "--port")
                .dest("port")
                .help("Service TCP port number")
                .type(Integer.class)
                .metavar("PORT");
        argumentParser.addArgument("--sslPort")
                .dest("sslPort")
                .help("HTTPS port number, or -1 for no HTTPS (default: the config file's sslPort, else " + DEFAULT_SSL_PORT + ")")
                .type(Integer.class)
                .metavar("PORT");
        argumentParser.addArgument("--apiKey")
                .dest("apiKey")
                .help("API Configuration Key")
                .metavar("KEY");
        argumentParser.addArgument("--sslApi")
                .dest("sslApi")
                .type(Boolean.class)
                .help("API Configuration requires SSL");
        argumentParser.addArgument("--delay").dest("delay").type(new DurationArgumentType()).help(FeatureControl.SUPPRESS);
        argumentParser.addArgument("--seekTime").dest("seekTime").type(new DurationArgumentType()).help(FeatureControl.SUPPRESS);
        argumentParser.addArgument("--startAt").dest("startAt").type(InstantArgumentType.SINGLETON).help(FeatureControl.SUPPRESS);
        argumentParser.addArgument("--host").dest("host").setDefault("localhost").help(FeatureControl.SUPPRESS);
        Subparsers subparsers = argumentParser.addSubparsers().metavar("COMMAND");
        Subparser run = subparsers.addParser("run").setDefault("command", Command.RUN)
                .description("Start the server");
        run.addArgument("--sslMedia")
                .dest("sslMedia")
                .type(Boolean.class)
                .setDefault(false)
                .help("Media available on SSL");
        run.addArgument("--emojisFile")
                .type(Arguments.fileType().verifyIsFile().verifyCanRead())
                .dest("emojisFile")
                .help("Custom emojis json file")
                .metavar("FILE");
        Subparsers stream = subparsers.addParser("stream").description("Stream Operations").addSubparsers().dest("subcommand");
        Subparser p = stream.addParser("start").setDefault("command", Command.STREAM_START)
                .description("Start the stream");
        p.addArgument("--delay").dest("delay").type(new DurationArgumentType());
        p.addArgument("--seekTime").dest("seekTime").type(new DurationArgumentType());
        p.addArgument("--startAt").dest("startAt").type(InstantArgumentType.SINGLETON);
        p.addArgument("video-name").dest("video");

        p = stream.addParser("prefetch").setDefault("command", Command.STREAM_PREFETCH)
                .description("Fetch a stream's opening segments to seed the proxy cache before it starts");
        p.addArgument("--seekTime").dest("seekTime").type(new DurationArgumentType());
        p.addArgument("video-name").dest("video");

        stream.addParser("stop").setDefault("command", Command.STREAM_STOP)
                .description("Stop the stream");
        stream.addParser("pause").setDefault("command", Command.STREAM_PAUSE)
                .description("Pause the stream");
        p = stream.addParser("resume").setDefault("command", Command.STREAM_RESUME)
                .description("Resume the stream");
        p.addArgument("--delay").dest("delay").type(new DurationArgumentType());
        p.addArgument("--seekTime").dest("seekTime").type(new DurationArgumentType());
        p.addArgument("--startAt").dest("startAt").type(InstantArgumentType.SINGLETON);

        Subparsers chat = subparsers.addParser("chat").description("Chat/Interactive Operations").addSubparsers();
        chat.addParser("clear").setDefault("command", Command.CHAT_CLEAR)
                .description("Clear the chat history");
        chat.addParser("enable").setDefault("command", Command.CHAT_ENABLE)
                .description("Enable chat");
        chat.addParser("disable").setDefault("command", Command.CHAT_DISABLE)
                .description("Disable chat");
        p = chat.addParser("write").setDefault("command", Command.CHAT_WRITE);
        p.addArgument("nickname").dest("nickname");
        p.addArgument("TEXT").nargs("+").dest("text");
        p = chat.addParser("cmd").setDefault("command", Command.CHAT_CMD);
        p.addArgument("nickname").dest("nickname");
        p.addArgument("TEXT").nargs("+").dest("text");
        p = chat.addParser("setemoji").setDefault("command", Command.CHAT_SETEMOJI)
                .description("Save a custom emoji");
        p.addArgument("emoji-name").dest("nickname").type(EmojiArguments::name)
                .help("such as wave or :wave:");
        p.addArgument("emoji-value").dest("emoji").type(EmojiArguments::url)
                .help("the web address of its picture");
        subparsers.addParser("health").setDefault("command", Command.HEALTH);
        subparsers.addParser("time").setDefault("command", Command.TIME);
        try {
            argumentParser.parseArgs(args, this.opt);
        } catch (ArgumentParserException e) {
            argumentParser.handleError(e);
            System.exit(e instanceof HelpScreenException ? 0 : 1);
        }
    }

    private static class LoadConfig implements ArgumentAction {
        @Override
        public void run(ArgumentParser parser, Argument arg, Map<String, Object> attrs, String flag, Object value) throws ArgumentParserException {
            try {
                if (!(value instanceof File file)) {
                    throw new ArgumentParserException("Expected file", parser);
                }
                if (!file.isFile() || !file.canRead()) {
                    LOG.error("File not found or not readable: {}", file);
                    throw new ArgumentParserException("File not found", parser);
                }
                attrs.put(arg.getDest(), Config.getConfig(file.toURI().toURL()));
            } catch (MalformedURLException e) {
                throw new ArgumentParserException(e, parser);
            }
        }

        @Override
        public void onAttach(Argument arg) {
        }

        @Override
        public boolean consumeArgument() {
            return true;
        }
    }

    private static final int DEFAULT_SSL_PORT = 8443;

    /** Fills options not given on the command line from the config file. */
    static void applyConfigDefaults(Options opt) {
        if (opt.config == null) {
            opt.config = ConfigData.builder().build();
        }
        if (opt.apiKey == null) {
            opt.apiKey = opt.config.getApiKey();
        }
        if (opt.port == null) {
            opt.port = opt.config.getPort();
        }
        if (opt.sslPort == null) {
            opt.sslPort = opt.config.getSslPort() != 0 ? opt.config.getSslPort() : DEFAULT_SSL_PORT;
        }
        if (opt.emojisFile == null && opt.config.getEmojisFile() != null) {
            opt.emojisFile = new File(opt.config.getEmojisFile());
        }
    }

    /** The address the http server listens on. */
    static String bindAddress(ConfigData config) {
        return Optional.ofNullable(config.getBind())
                .filter(value -> !value.isBlank())
                .orElse("0.0.0.0");
    }

    /** The address the https server listens on: the http server's, unless bindSsl is set. */
    static String sslBindAddress(ConfigData config) {
        return Optional.ofNullable(config.getBindSsl())
                .filter(value -> !value.isBlank())
                .orElseGet(() -> bindAddress(config));
    }

    /** The class path folder with the web pages. */
    static String webRoot(ConfigData config) {
        return Optional.ofNullable(config.getWebRootDir())
                .filter(value -> !value.isBlank())
                .orElse("/webroot");
    }

    /** Whether the server needs mediaRootDir but doesn't have it. It doesn't need it if films are listed in S3. */
    static boolean isMediaRootDirMissing(ConfigData config) {
        return config.getMediaRootDir() == null && (config.isDevelopment() || !config.isAwsDirectory());
    }

    public static void main(String[] args) throws Exception {
        TouchTimer startTimer = new TouchTimer();
        Main main = new Main();
        main.handleArguments(args);
        CompletableFuture<Void> shutdown = new CompletableFuture<>();
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            shutdown.complete(null);
            try {
                shutdownLatch.await();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }));
        Stack<ShutdownAction> shutdownActions = new Stack<>();
        shutdown.whenComplete((unused, throwable) -> {
            LOG.info("Shutdown initiated");
            main.shutdownExecutor.execute(() -> {
                if (throwable != null) {
                    LOG.error("Unhandled fsilure, {}", startTimer, throwable);
                } else {
                    LOG.info("Shutdown, {}", startTimer);
                    // Not registered if startup failed before the scheduler was made
                    ScheduleManagerMBean scheduleManager =
                            ManagementFactory.getPlatformMBeanServer().isRegistered(scheduleManagerName)
                                    ? Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class) : null;
                    if (scheduleManager != null) {
                        try {
                            scheduleManager.fireAutoEvent(EventTriggers.SERVER_SHUTDOWN, Map.of());
                            Thread.sleep(500); // if there is a trigger, give it a moment to start
                        } catch (RuntimeException ex) {
                            // The shutdown actions below must still run
                            LOG.warn("Could not fire the {} event", EventTriggers.SERVER_SHUTDOWN, ex);
                        } catch (InterruptedException ex) {
                            // Not re-interrupted: the shutdown actions below would stop waiting at once
                            LOG.warn("Stopped waiting for the {} event's job to start", EventTriggers.SERVER_SHUTDOWN);
                        }
                    }
                }
                while (!shutdownActions.isEmpty()) {
                    ShutdownAction action = shutdownActions.pop();
                    try {
                        LOG.info("Shutdown action {}", action);
                        action.call();
                    } catch (Exception ex) {
                        LOG.error("Exception from shutdown handler {}", action, ex);
                    }
                }
                shutdownLatch.countDown();
                System.exit(main.exitCode);
            });
        });
        try {
            applyConfigDefaults(main.opt);
            main.select(startTimer, shutdown, shutdownActions);
        } catch (Exception ex) {
            shutdown.completeExceptionally(ex);
        }
    }

    private void select(TouchTimer startTimer,
                        CompletableFuture<Void> shutdown, Stack<ShutdownAction> shutdownActions) throws Exception {
        if (Objects.requireNonNull((Command) opt.command) == Command.RUN) {
            main0(startTimer, shutdown, shutdownActions);
        } else {
            String name = opt.command.toString();
            int i = name.indexOf("_");
            if (i < 0) {
                i = name.length();
            }
            String clsName = name.charAt(0) + name.substring(1, i).toLowerCase(Locale.US);
            String methodName = "run";
            if (i < name.length()) {
                methodName = name.substring(i + 1).toLowerCase();
            }

            Class<?> cls = Class.forName(getClass().getPackageName() + ".admin." + clsName);
            Method method = cls.getMethod(methodName);

            Object rc = method.invoke(cls.getConstructor(TouchTimer.class, Options.class, CompletableFuture.class, Stack.class)
                    .newInstance(startTimer, opt, shutdown, shutdownActions));

            exitCode = rc == null ? 0 : rc instanceof Number num ? num.intValue() : -1;
            shutdown.complete(null);
        }
    }

    private void main0(TouchTimer startTimer,
                      CompletableFuture<Void> shutdown, Stack<ShutdownAction> shutdownActions) throws Exception {
        final ConfigData config = opt.config;

        if (isMediaRootDirMissing(config)) {
            LOG.error("mediaRootDir is missing from the configuration: set it to the folder that holds your films");
            shutdown.complete(null);
            return;
        }

        startTimer.touch("BackupDatabase");
        DatabaseBackup databaseBackup = DatabaseBackup.create(java.nio.file.Path.of(DB_FILE), java.time.Clock.systemDefaultZone());

        MBeanServer mBeanServer = ManagementFactory.getPlatformMBeanServer();

        net.akaritakai.stream.handler.Util.setTrustedProxies(config.getTrustedProxies());

        ScriptManager scriptManager = new ScriptManager(startTimer, config.getScriptFetch());
        mBeanServer.registerMBean(scriptManager, scriptManagerName);

        ScheduleManager scheduleManager = new ScheduleManager(startTimer, config);
        mBeanServer.registerMBean(scheduleManager, scheduleManagerName);

        CheckAuth auth = new CheckAuthImpl(opt.apiKey);

        Vertx vertx = Vertx.builder()
                .with(new VertxOptions().setMetricsOptions(new MicrometerMetricsOptions()
                        .setEnabled(true)
                        .setJvmMetricsEnabled(true)
                        .setJmxMetricsOptions(new VertxJmxMetricsOptions()
                                .setEnabled(true)
                                .setDomain("net.akaritakai.stream.vertx"))))
                .withMetrics(new MicrometerMetricsFactory())
                .build()
                .exceptionHandler(ex -> {
                    LOG.error("Exception", ex);
                });
        shutdownExecutor = task -> vertx.executeBlocking(Executors.callable(task));
        shutdownActions.add(() -> {
            LOG.info("Shutting down vertx");
            vertx.close().toCompletionStage().toCompletableFuture()
                    .completeOnTimeout(null, 30, TimeUnit.SECONDS).join();
        });

        TelemetryStore telemetryStore = new TelemetryStore();
        mBeanServer.registerMBean(telemetryStore, telemetryStoreName);

        StateStore stateStore = new StateStore();
        mBeanServer.registerMBean(stateStore, stateStoreName);

        Streamer streamer = new Streamer(vertx, config);
        mBeanServer.registerMBean(streamer, streamerName);
        startTimer.touch("streamer created");

        EmojiStore emojiStore = new EmojiStore();
        FortuneStore fortuneStore = new FortuneStore();
        mBeanServer.registerMBean(fortuneStore, fortuneStoreName);

        for (String f : Optional.ofNullable(config.getFortuneFiles()).map(Arrays::asList)
                .orElse(Collections.emptyList())) {
            fortuneStore.addFile(new File(f));
        }

        ChatManager chatManager = new ChatManager(startTimer, emojiStore, config);
        mBeanServer.registerMBean(chatManager, chatManagerName);
        startTimer.touch("Chat manager created");

        DiscordManager discordManager = new DiscordManager(config.getDiscordWebhookUrl());
        mBeanServer.registerMBean(discordManager, discordManagerName);
        startTimer.touch("Discord manager created ({})", discordManager.isConfigured() ? "webhook set" : "no webhook");

        chatManager.addCustomEmojis(opt.emojisFile);
        startTimer.touch("after loading custom emojis");

        /* Now to setup the vertx router */
        router = new RouterHelper(vertx, opt.isSslApi());

        Optional.of((Handler<RoutingContext>) new RouterFailureHandler()).ifPresent(handler -> {
            Handler<RoutingContext> ctx = event -> {
                event.data().put("TouchTimer", new TouchTimer().touch("uri={}", event.request().uri()));
                event.next();
            };
            router.failureHandler(ctx, handler);
        });

        if (config.isLogRequestInfo()) {
            Optional.of((Handler<RoutingContext>) event -> {
                HttpServerRequest request = event.request();
                LOG.info("Got request: method={}, uri={}, headers={}",
                        request.method(),
                        request.absoluteURI(),
                        request.headers());
                event.next();
            }).ifPresent(router::handler);
        }

        registerPostApiHandler("/telemetry/fetch", new TelemetryFetchHandler(telemetryStore, auth));
        registerGetHandler("/telemetry", new TelemetrySendHandler(telemetryStore));

        registerPostApiHandler("/log/fetch", new LogFetchHandler(vertx, auth));
        registerGetHandler("/log", new LogSendHandler());
        registerPostApiHandler("/server/status", new ServerStatusHandler(vertx, auth, () -> ServerStats.sample(version), 5000));

        registerGetHandler("/health", new HealthCheckHandler());
        registerGetHandler("/time", new TimeHandler());

        Streamer.register(vertx, router, auth, streamerName);
        ChatManager.register(vertx, router, auth, chatManagerName, chatManager.nicks());
        ScheduleManager.register(vertx, router, auth);

        final int[] httpPort = new int[2];

        if (config.isDevelopment()) {
            Optional.of((Handler<RoutingContext>) event -> {
                event.response().putHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
                event.next();
            }).ifPresent(router::handler);
        }

        Optional.of(new StaticResourceHandler(vertx.getOrCreateContext())
                        .setWebRoot(webRoot(config))
                        .setPageText(config.getPageText())
                        .setCachingEnabled(true)
                        .setCacheEntryTimeout(TimeUnit.HOURS.toMillis(2))
                        .setMaxAgeSeconds(TimeUnit.HOURS.toSeconds(2))
                        .setMaxCacheSize(32 * 1024 * 1024)
                        .setSendVaryHeader(true)
                        .setDirectoryListing(false)
                        .setIncludeHidden(false)
                        .skipCompressionForSuffixes(new HashSet<>(Arrays.asList("jpg", "png", "woff2")))
                        .setAlwaysAsyncFS(true)
                        .setFilesReadOnly(true)
                        .setEnableFSTuning(true)
                        .setEnableRangeSupport(true))
                .ifPresent(router::handler);

        if (config.getMediaRootDir() != null && !config.getMediaRootDir().isEmpty()) {
            File dir = new File(config.getMediaRootDir());
            if (dir.isDirectory() && dir.canRead()) {
                Optional.of(StaticHandler.create(FileSystemAccess.ROOT, config.getMediaRootDir())
                        .setCachingEnabled(true)
                        .setCacheEntryTimeout(TimeUnit.SECONDS.toMillis(10))
                        .setFilesReadOnly(false) // or cached entries never time out
                        .setMaxAgeSeconds(2) // let us use 2 second segments
                        .setMaxCacheSize(32 * 1024 * 1024)
                        .setDirectoryListing(false)
                        .setIncludeHidden(false)
                        .skipCompressionForSuffixes(new HashSet<>(Arrays.asList("ts", "mp4", "m3u8")))
                        .setAlwaysAsyncFS(true)
                        .setEnableFSTuning(true)
                        .setEnableRangeSupport(true)).ifPresent(handler -> {
                    router.router.route("/media/*").handler(handler);
                    LOG.info("sslMedia = {}", opt.isSslMedia());
                    router.sslRouter.route("/media/*").handler(opt.isSslMedia() ? handler : new RedirectHandler(() -> httpPort[0]));
                });
            } else {
                LOG.warn("Media directory not found or not readable: {}", config.getMediaRootDir());
            }
        }

        if (config.getMediaProxy() != null && !config.getMediaProxy().isEmpty()) {
            startTimer.touch("Setup media proxy");
            ProxyOptions proxyOptions;
            if (config.getProxyHost() != null && !config.getProxyHost().isBlank()) {
                proxyOptions = new ProxyOptions()
                        .setType(ProxyType.HTTP)
                        .setHost(config.getProxyHost())
                        .setPort(config.getProxyPort() > 0 ? config.getProxyPort() : 3128);
            } else {
                proxyOptions = null;
            }

            Map<String, ReadAheadProxyHandler> httpClientMap = new HashMap<>();
            config.getMediaProxy().forEach((uri, target) -> {
                try {
                    ReadAheadProxyHandler readAheadProxyHandler =
                            new ReadAheadProxyHandler(vertx,
                                    new URI(target),
                                    proxyOptions,
                                    config.getProxyReadAhead());
                    router.registerGetHandler(uri, readAheadProxyHandler);
                    httpClientMap.put(uri, readAheadProxyHandler);
                } catch (Exception ex) {
                    LOG.warn("Failed to install Proxy for {}", uri, ex);
                }
            });
            streamer.setPrefetchHttpClientMap(httpClientMap);
        }

        startTimer.touch("SetupScheduler");
        scheduleManager.setup();

        Promise<Void> startHttp = Promise.promise();
        Promise<Void> startHttps = Promise.promise();

        HttpServerOptions httpServerOptions = new HttpServerOptions();
        HttpServerOptions httpsServerOptions = new HttpServerOptions();

        String bind = bindAddress(config);
        String sslBind = sslBindAddress(config);

        if (opt.isSslEnabled()) {
            httpsServerOptions.setSsl(true);
            httpsServerOptions.setKeyCertOptions(HttpsCertificate.of(config, sslBind));
        }

        startTimer.touch("createHttpServer");
        HttpServer httpServer = vertx.createHttpServer(httpServerOptions)
                .requestHandler(router.router);
        httpServer.listen(opt.port, bind).onComplete(event -> {
                    if (event.succeeded()) {
                        startTimer.touch("http:listen done, port {}", event.result().actualPort());
                        LOG.info("Started the http server on port {}", event.result().actualPort());
                        httpPort[0] = event.result().actualPort();
                        startHttp.complete();
                    } else {
                        startTimer.touch("http:listen failed, {}", event.cause().getMessage());
                        LOG.error("http:listen failed", event.cause());
                        startHttp.fail(event.cause());
                    }
                });
        shutdownActions.add(() -> {
            LOG.info("Shutting down httpServer");
            httpServer.close().toCompletionStage().toCompletableFuture().join();
        });

        if (!opt.isSslEnabled()) {
            LOG.info("sslPort is {}: not starting the https server", opt.sslPort);
            startHttps.complete();
        } else {
            startTimer.touch("createHttpsServer");
            HttpServer httpsServer = vertx.createHttpServer(httpsServerOptions)
                    .requestHandler(router.sslRouter);
            httpsServer.listen(opt.sslPort, sslBind).onComplete(event -> {
                        if (event.succeeded()) {
                            startTimer.touch("https:listen done, port {}", event.result().actualPort());
                            LOG.info("Started the https server on port {}", event.result().actualPort());
                            httpPort[1] = event.result().actualPort();
                            startHttps.complete();
                        } else {
                            startTimer.touch("https:listen failed, {}", event.cause().getMessage());
                            LOG.error("https:listen failed", event.cause());
                            startHttps.fail(event.cause());
                        }
                    });
            shutdownActions.add(() -> {
                LOG.info("Shutting down httpsServer");
                httpsServer.close().toCompletionStage().toCompletableFuture().join();
            });
        }

        Future.all(startHttp.future(), startHttps.future())
                .onSuccess(event -> {
                    startTimer.touch("Ports bound");
                    try {
                        scheduleManager.start(config, shutdownActions);
                    } catch (SchedulerException e) {
                        shutdown.completeExceptionally(e);
                        return;
                    }
                    startTimer.touch("Startup completed");
                    scheduleManager.fireAutoEvent(EventTriggers.SERVER_START, Map.of());
                    LOG.info("Trace {}", startTimer);
                    vertx.executeBlocking(databaseBackup::startupSucceeded)
                            .onFailure(ex -> LOG.warn("Could not check the database backup", ex));
                    exitCode = 0;
                })
                .onFailure(shutdown::completeExceptionally);

        try {
            LOG.info("Wait for shutdown");
            shutdown.join();
        } finally {
            LOG.info("Shutdown triggered");
        }
    }

    private void registerGetHandler(String uri, Handler<RoutingContext> handler) {
        router.registerGetHandler(uri, handler);
    }

    private void registerPostApiHandler(String uri, Handler<RoutingContext> handler) {
        router.registerPostApiHandler(uri, handler);
    }
}
