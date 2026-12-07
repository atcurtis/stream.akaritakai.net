package net.akaritakai.stream;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import io.opentelemetry.api.OpenTelemetry;
import io.vertx.core.*;
import io.vertx.core.Future;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.Json;
import io.vertx.core.net.SelfSignedCertificate;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.FileSystemAccess;
import io.vertx.ext.web.handler.StaticHandler;
import io.vertx.micrometer.MicrometerMetricsOptions;
import io.vertx.micrometer.VertxJmxMetricsOptions;
import io.vertx.tracing.opentelemetry.OpenTelemetryTracingFactory;
import net.akaritakai.stream.chat.Chat;
import net.akaritakai.stream.config.Config;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.handler.*;
import net.akaritakai.stream.handler.info.LogFetchHandler;
import net.akaritakai.stream.handler.info.LogSendHandler;
import net.akaritakai.stream.handler.quartz.*;
import net.akaritakai.stream.handler.stream.DirCommandHandler;
import net.akaritakai.stream.handler.stream.PauseCommandHandler;
import net.akaritakai.stream.handler.stream.ResumeCommandHandler;
import net.akaritakai.stream.handler.stream.StartCommandHandler;
import net.akaritakai.stream.handler.stream.StopCommandHandler;
import net.akaritakai.stream.handler.stream.StreamStatusHandler;
import net.akaritakai.stream.handler.telemetry.TelemetryFetchHandler;
import net.akaritakai.stream.handler.telemetry.TelemetrySendHandler;
import net.akaritakai.stream.log.DashboardLogAppender;
import net.akaritakai.stream.scheduling.SetupScheduler;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.streamer.Streamer;
import net.akaritakai.stream.streamer.StreamerMBean;
import net.akaritakai.stream.telemetry.TelemetryStore;
import net.sourceforge.argparse4j.ArgumentParsers;
import net.sourceforge.argparse4j.helper.HelpScreenException;
import net.sourceforge.argparse4j.impl.Arguments;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import net.sourceforge.argparse4j.inf.Namespace;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import java.io.File;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.MalformedURLException;
import java.nio.channels.ClosedChannelException;
import java.util.*;
import java.util.concurrent.*;
import java.util.jar.Attributes;
import java.util.jar.Manifest;


public class Main {

    private static final Logger LOG;
    static {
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
    private boolean sslApi;
    private boolean sslMedia;
    private int exitCode = 1;
    private Executor shutdownExecutor = Runnable::run;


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

        logEncoder = new PatternLayoutEncoder();
        logEncoder.setContext(logCtx);
        logEncoder.setPattern("%-12date{YYYY-MM-dd HH:mm:ss.SSS} %-5level - %msg%n");
        logEncoder.start();

        DashboardLogAppender<ILoggingEvent> dashboardLogAppender = new DashboardLogAppender<>();
        dashboardLogAppender.setContext(logCtx);
        dashboardLogAppender.setName("dashboard");
        dashboardLogAppender.setEncoder(logEncoder);
        dashboardLogAppender.setImmediateFlush(true);
        dashboardLogAppender.setOutputStream(DashboardLogAppender.getGlobalOutputStream());
        dashboardLogAppender.start();

        ch.qos.logback.classic.Logger log = logCtx.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME);
        log.setAdditive(true);
        log.setLevel(Level.INFO);
        //log.addAppender(logConsoleAppender);
        log.addAppender(dashboardLogAppender);
    }

    private Namespace handleArguments(String[] args) {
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
                .metavar("FILE");
        argumentParser.addArgument("-p", "--port")
                .dest("port")
                .help("Service TCP port number")
                .type(Integer.class)
                .metavar("PORT");
        argumentParser.addArgument("--sslPort")
                .dest("sslPort")
                .help("Service TCP port number")
                .type(Integer.class)
                .setDefault(8443)
                .metavar("PORT");
        argumentParser.addArgument("--apiKey")
                .dest("apiKey")
                .help("API Configuration Key")
                .metavar("KEY");
        argumentParser.addArgument("--sslApi")
                .dest("sslApi")
                .type(Boolean.class)
                .help("API Configuration requires SSL");
        argumentParser.addArgument("--sslMedia")
                .dest("sslMedia")
                .type(Boolean.class)
                .setDefault(false)
                .help("Media available on SSL");
        argumentParser.addArgument("--emojisFile")
                .dest("emojisFile")
                .help("Custom emojis json file")
                .metavar("FILE");
        try {
            return argumentParser.parseArgs(args);
        } catch (ArgumentParserException e) {
            argumentParser.handleError(e);
            System.exit(e instanceof HelpScreenException ? 0 : 1);
            return null;
        }
    }

    private ConfigData loadConfig(Namespace ns) {
        return Config.getConfig(Optional
                .ofNullable(ns.getString("configFile"))
                .map(File::new)
                .filter(file -> {
                    if (file.isFile() && file.canRead()) {
                        return true;
                    } else {
                        LOG.error("File not found or not readable: {}", file);
                        return false;
                    }
                }).map(file -> {
                    try {
                        return file.toURI().toURL();
                    } catch (MalformedURLException e) {
                        LOG.error("Unexpected exception", e);
                        throw new RuntimeException(e);
                    }
                }).orElse(null));
    }

    public static void main(String[] args) throws Exception {
        TouchTimer startTimer = new TouchTimer();
        Main main = new Main();
        Namespace ns = main.handleArguments(args);
        CompletableFuture<Void> shutdown = new CompletableFuture<>();
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("Shutdown hook invoked");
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
                    LOG.error("Unhandled failure, {}", startTimer, throwable);
                } else {
                    LOG.info("Shutdown, {}", startTimer);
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
            main.main0(startTimer, ns, shutdown, shutdownActions);
        } catch (Exception ex) {
            shutdown.completeExceptionally(ex);
        }
    }

    private void main0(TouchTimer startTimer, Namespace ns,
                      CompletableFuture<Void> shutdown, Stack<ShutdownAction> shutdownActions) throws Exception {
        LOG.atInfo().setMessage("Starting {} {}").addArgument(version).addArgument(() -> {
            try (InputStream is = getClass().getResourceAsStream("/META-INF/MANIFEST.MF")) {
                if (is == null) {
                    return "";
                }
                Manifest mf = new Manifest(is);
                Attributes attr = mf.getMainAttributes();

                return attr.getValue("Build-Time");
            } catch (Exception e) {
                return "";
            }
        }).log();

        sslApi = Optional.ofNullable(ns.getBoolean("sslApi")).orElse(false);
        sslMedia = Optional.ofNullable(ns.getBoolean("sslMedia")).orElse(false);

        ConfigData config = loadConfig(ns);
        LOG.info("Loaded config {}", config);
        startTimer.touch("Loaded config");

        MBeanServer mBeanServer = ManagementFactory.getPlatformMBeanServer();

        Optional<SelfSignedCertificate> ssc = Optional.of(SelfSignedCertificate.create());
        ssc.ifPresent(s -> {
            LOG.info("deleting self-signed certificates");
            shutdownActions.add(s::delete);
        });

        ScriptEngine scriptEngine = new ScriptEngineManager().getEngineByMimeType("application/javascript");
        LOG.info("ScriptEngine: {}", scriptEngine);
        startTimer.touch("ScriptEngine: {}", scriptEngine);

        Scheduler scheduler = SetupScheduler.createFactory().getScheduler();
        Utils.set(scheduler, Config.KEY, config);
        startTimer.touch("scheduler created");
        shutdownActions.add(() -> {
            LOG.info("Shutting down scheduler");
            scheduler.shutdown();
        });

        CheckAuth auth = new CheckAuthImpl(
                Optional.ofNullable(ns.getString("apiKey")).orElse(config.getApiKey()));

        ObjectName streamerName = new ObjectName("net.akaritakai.stream:type=Streamer");
        ObjectName chatManagerName = new ObjectName("net.akaritakai.stream:type=ChatManager");

        Promethe

        Vertx vertx = Vertx.builder()
                .withTracer(new OpenTelemetryTracingFactory(OpenTelemetry.noop()))
                .withMetrics(new MicrometerMetricsOptions()
                        .setJvmMetricsEnabled(true)
                        .setJmxMetricsOptions(new VertxJmxMetricsOptions()
                                .setEnabled(true)))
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

        router = new RouterHelper(vertx, sslApi);

        Optional.of((Handler<RoutingContext>) event -> {
            TouchTimer.of(event).ifPresent(touchTimer -> touchTimer.touch("failureHandler"));
            if (event.failure() instanceof ClosedChannelException) {
                LOG.debug("Closed Channel, {}", TouchTimer.of(event).orElse(null));
            } else if (!event.response().headWritten()) {
                event.response().putHeader(HttpHeaders.CONTENT_TYPE, "application/json; charset=utf-8")
                        .setStatusCode(500)
                        .end(Json.encode(event.failure()));
            } else {
                LOG.error("Unhandled exception in router, {}", TouchTimer.of(event).orElse(null), event.failure());
            }
        }).ifPresent(handler -> {
            Handler<RoutingContext> ctx = event -> {
                event.data().put("TouchTimer", new TouchTimer().touch("uri={}", event.request().uri()));
                event.next();
            };
            router.failureHandler(ctx, handler);
        });

        Streamer streamer = new Streamer(vertx, config, scheduler);
        mBeanServer.registerMBean(streamer, streamerName);
        Utils.set(scheduler, StreamerMBean.KEY, streamerName);
        startTimer.touch("streamer created");

        TelemetryStore telemetryStore = new TelemetryStore();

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

        registerGetHandler("/stream/status", new StreamStatusHandler(vertx, streamerName));
        registerPostApiHandler("/stream/start", new StartCommandHandler(streamerName, auth, vertx));
        registerPostApiHandler("/stream/stop", new StopCommandHandler(streamerName, auth));
        registerPostApiHandler("/stream/pause", new PauseCommandHandler(streamerName, auth, vertx));
        registerPostApiHandler("/stream/resume", new ResumeCommandHandler(streamerName, auth, vertx));
        registerPostApiHandler("/stream/dir", new DirCommandHandler(streamerName, auth, vertx));

        new Chat(vertx, router, scheduler, auth, mBeanServer, chatManagerName)
                .addCustomEmojis(Optional.ofNullable(ns.getString("emojisFile")).map(File::new)
                        .orElse(Optional.ofNullable(config.getEmojisFile()).map(File::new).orElse(null)))
                .install();

        registerPostApiHandler("/telemetry/fetch", new TelemetryFetchHandler(telemetryStore, auth));
        registerGetHandler("/telemetry", new TelemetrySendHandler(telemetryStore));

        registerPostApiHandler("/log/fetch", new LogFetchHandler(vertx, auth));
        registerGetHandler("/log", new LogSendHandler());

        registerPostApiHandler("/quartz/status", new StatusHandler(scheduler, auth));
        registerPostApiHandler("/quartz/standby", new StandbyHandler(scheduler, auth));
        registerPostApiHandler("/quartz/pauseAll", new PauseAllHandler(scheduler, auth));
        registerPostApiHandler("/quartz/resumeAll", new ResumeAllHandler(scheduler, auth));

        registerPostApiHandler("/quartz/jobs", new JobsHandler(scheduler, auth));
        registerPostApiHandler("/quartz/triggers", new TriggersHandler(scheduler, auth));

        registerGetHandler("/health", new HealthCheckHandler());
        registerGetHandler("/time", new TimeHandler());

        final int[] httpPort = new int[2];

        if (config.isDevelopment()) {
            Optional.of((Handler<RoutingContext>) event -> {
                event.response().putHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
                event.next();
            }).ifPresent(router::handler);
        }

        Optional.of(new StaticResourceHandler(vertx.getOrCreateContext())
                        .setWebRoot("/webroot")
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
                        .setMaxAgeSeconds(2) // let us use 2 second segments
                        .setMaxCacheSize(32 * 1024 * 1024)
                        .setDirectoryListing(false)
                        .setIncludeHidden(false)
                        .skipCompressionForSuffixes(new HashSet<>(Arrays.asList("ts", "mp4", "m3u8")))
                        .setAlwaysAsyncFS(true)
                        .setEnableFSTuning(true)
                        .setEnableRangeSupport(true)).ifPresent(handler -> {
                    router.router.route("/media/*").handler(handler);
                    LOG.info("sslMedia = {}", sslMedia);
                    router.sslRouter.route("/media/*").handler(sslMedia ? handler : new RedirectHandler(() -> httpPort[0]));
                });
            } else {
                LOG.warn("Media directory not found or not readable: {}", config.getMediaRootDir());
            }
        }


        startTimer.touch("SetupScheduler");
        SetupScheduler.setup(scheduler);

        Promise<Void> startHttp = Promise.promise();
        Promise<Void> startHttps = Promise.promise();

        HttpServerOptions httpServerOptions = new HttpServerOptions();
        HttpServerOptions httpsServerOptions = new HttpServerOptions();

        ssc.ifPresent(selfSignedCertificate -> {
            httpsServerOptions.setSsl(true);
            httpsServerOptions.setKeyCertOptions(selfSignedCertificate.keyCertOptions());
            httpsServerOptions.setTrustOptions(selfSignedCertificate.trustOptions());
        });

        startTimer.touch("createHttpServer");
        vertx.createHttpServer(httpServerOptions)
                .requestHandler(router.router)
                .listen(Optional.ofNullable(ns.getInt("port")).orElse(config.getPort()))
                .onSuccess(httpServer -> {
                    startTimer.touch("http:listen done, port {}", httpServer.actualPort());
                    LOG.info("Started the http server on port {}", httpServer.actualPort());
                    httpPort[0] = httpServer.actualPort();
                    shutdownActions.add(() -> {
                        LOG.info("Shutting down httpServer");
                        httpServer.close().toCompletionStage().toCompletableFuture().join();
                    });
                    startHttp.complete();
                })
                .onFailure(ex -> {
                    startTimer.touch("http:listen failed, {}", ex.getMessage());
                    LOG.error("http:listen failed", ex);
                    startHttp.fail(ex);
                });


        startTimer.touch("createHttpsServer");
        vertx.createHttpServer(httpsServerOptions)
                .requestHandler(router.sslRouter)
                .listen(Optional.ofNullable(ns.getInt("sslPort")).orElse(config.getSslPort()))
                .onSuccess(httpsServer -> {
                    startTimer.touch("https:listen done, port {}", httpsServer.actualPort());
                    LOG.info("Started the https server on port {}", httpsServer.actualPort());
                    httpPort[1] = httpsServer.actualPort();
                    shutdownActions.add(() -> {
                        LOG.info("Shutting down httpsServer");
                        httpsServer.close().toCompletionStage().toCompletableFuture().join();
                    });
                    startHttps.complete();
                })
                .onFailure(ex -> {
                    startTimer.touch("https:listen failed, {}", ex.getMessage());
                    LOG.error("https:listen failed", ex);
                    startHttps.fail(ex);
                });

        Future.all(startHttp.future(), startHttps.future())
                .onSuccess(event -> {
                    startTimer.touch("Ports bound");
                    try {
                        scheduler.start();
                        Utils.triggerIfExists(scheduler, "start");
                    } catch (SchedulerException e) {
                        shutdown.completeExceptionally(e);
                        return;
                    }
                    startTimer.touch("Startup completed");
                    LOG.info("Trace {}", startTimer);
                    exitCode = 0;
                })
                .onFailure(shutdown::completeExceptionally);

    }

    private void registerGetHandler(String uri, Handler<RoutingContext> handler) {
        router.registerGetHandler(uri, handler);
    }

    private void registerPostApiHandler(String uri, Handler<RoutingContext> handler) {
        router.registerPostApiHandler(uri, handler);
    }

    private interface ShutdownAction {
        void call() throws Exception;
    }
}
