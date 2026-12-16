package com.jobtracker.common;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ExclusiveJobs {

    private static final Logger log = LoggerFactory.getLogger(ExclusiveJobs.class);
    private static final int NAMESPACE = 0x4A54;

    private final DataSource dataSource;

    ExclusiveJobs(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean runAlone(String name, Runnable job) {
        try (Connection connection = dataSource.getConnection()) {
            if (!lock(connection, "pg_try_advisory_lock", name)) {
                log.info("Skipped {}: another instance is running it", name);
                return false;
            }
            try {
                job.run();
                return true;
            } finally {
                if (!release(connection, name)) {
                    discard(connection, name);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not take the database lock for " + name, e);
        }
    }

    boolean release(Connection connection, String name) {
        try {
            return lock(connection, "pg_advisory_unlock", name);
        } catch (SQLException e) {
            log.error("Could not release the database lock for {}", name, e);
            return false;
        }
    }

    private void discard(Connection connection, String name) {
        log.error("The database lock for {} may still be held; closing its connection so Postgres releases it", name);
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
            } else {
                connection.abort(Runnable::run);
            }
        } catch (SQLException e) {
            log.error("Could not close the connection holding the lock for {}", name, e);
        }
    }

    private static boolean lock(Connection connection, String function, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + function + "(?, ?)")) {
            statement.setInt(1, NAMESPACE);
            statement.setInt(2, name.hashCode());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

}
