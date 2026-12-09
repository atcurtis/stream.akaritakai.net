package net.akaritakai.stream.config;

import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;

public final class GlobalNames {
    private GlobalNames() {
    }

    public static final String ROOT_LOGGER_NAME = ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME;

    /** The application database, relative to the working directory. */
    public static final String DB_FILE = "data.db";

    public static final String JDBC_URL = jdbcUrl(DB_FILE);

    /**
     * SQLite URL for the application database. Transactions start IMMEDIATE (taking the write lock up front)
     * so that concurrent writers, such as the Quartz scheduler thread and an API call, wait for each other
     * instead of deadlocking on lock upgrade and failing with SQLITE_BUSY.
     * The cost: every transaction, read-only ones included, holds the write lock from BEGIN, so keep
     * transactions short.
     */
    public static String jdbcUrl(String path) {
        return "jdbc:sqlite:" + path + "?transaction_mode=IMMEDIATE";
    }

    public static final ObjectName streamerName;
    public static final ObjectName chatManagerName;
    public static final ObjectName scriptManagerName;
    public static final ObjectName scheduleManagerName;
    public static final ObjectName telemetryStoreName;
    public static final ObjectName fortuneStoreName;
    public static final ObjectName stateStoreName;
    public static final ObjectName discordManagerName;

    static {
        try {
            streamerName = new ObjectName("net.akaritakai.stream:type=Streamer");
            chatManagerName = new ObjectName("net.akaritakai.stream:type=ChatManager");
            scriptManagerName = new ObjectName("net.akaritakai.stream:type=ScriptManager");
            scheduleManagerName = new ObjectName("net.akaritakai.stream:type=ScheduleManager");
            telemetryStoreName = new ObjectName("net.akaritakai.stream:type=TelemetryStore");
            fortuneStoreName = new ObjectName("net.akaritakai.stream:type=FortuneStore");
            stateStoreName = new ObjectName("net.akaritakai.stream:type=StateStore");
            discordManagerName = new ObjectName("net.akaritakai.stream:type=DiscordManager");
        } catch (MalformedObjectNameException e) {
            throw new RuntimeException(e);
        }
    }
}
