package net.akaritakai.stream.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.quartz.utils.ConnectionProvider;
import org.slf4j.LoggerFactory;
import org.sqlite.SQLiteConfig;
import org.sqlite.javax.SQLiteConnectionPoolDataSource;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;

public class DataSourceImpl implements DataSource, ConnectionProvider {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(DataSourceImpl.class);

    public static final String URL;
    private static DataSourceImpl instance = null;

    private final HikariDataSource ds;

    static {
        URL = "jdbc:sqlite:scheduler.db";
    }

    public DataSourceImpl() {
        SQLiteConfig sqliteConfig = new SQLiteConfig();
        SQLiteConnectionPoolDataSource sqliteDS = new SQLiteConnectionPoolDataSource(sqliteConfig);
        sqliteDS.setUrl(URL);

        HikariConfig config = new HikariConfig();
        config.setDataSource(sqliteDS);
        config.setRegisterMbeans(true);

        ds = new HikariDataSource(config);
    }


    @Override
    public Connection getConnection() throws SQLException {
        return ds.getConnection();
    }

    @Override
    public void shutdown() throws SQLException {
        LOG.info("shutdown");
        ds.close();
    }

    @Override
    public void initialize() throws SQLException {
        LOG.info("initialize");
        instance = this;
    }

    public static DataSourceImpl getInstance() {
        return instance;
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return ds.getConnection(username, password);
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return ds.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        ds.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        ds.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return ds.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return ds.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        return ds.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return ds.isWrapperFor(iface);
    }
}
