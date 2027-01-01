package dev.muggel.wake.core;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

public final class Database implements AutoCloseable {
    private final ExecutorService thread = Executors.newSingleThreadExecutor(task -> new Thread(task, "Wake database"));
    private final List<String> tables = new ArrayList<>();
    private final String url;
    private final Executor mainThread;
    private final Logger logger;
    private Connection connection;
    private boolean failing;

    public Database(String url, Executor mainThread, Logger logger) {
        this.url = url;
        this.mainThread = mainThread;
        this.logger = logger;
    }

    public void createTable(String sql) {
        tables.add(sql);
    }

    // a failure here keeps Wake from starting, later ones don't stop it
    public void open() {
        try {
            connect();
        } catch (SQLException | ClassNotFoundException e) {
            throw new IllegalStateException("the database can't be opened: " + e.getMessage());
        }
    }

    public void update(String sql, Object... values) {
        run(sql, statement -> {
            statement.executeUpdate();
            if (failing) {
                logger.info("The database works again");
            }
            failing = false;
        }, values);
    }

    public <T> void query(String sql, Row<T> row, Consumer<List<T>> afterwards, Object... values) {
        run(sql, statement -> {
            List<T> rows = new ArrayList<>();
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(row.read(result));
                }
            }
            mainThread.execute(() -> afterwards.accept(rows));
        }, values);
    }

    @Override
    public void close() {
        thread.execute(this::disconnect);
        thread.shutdown();
        try {
            if (!thread.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("The database is too slow, the latest changes are lost");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void run(String sql, Work work, Object... values) {
        thread.execute(() -> {
            try {
                if (connection == null) {
                    connect();
                }
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    for (int i = 0; i < values.length; i++) {
                        statement.setObject(i + 1, values[i]);
                    }
                    work.run(statement);
                }
            } catch (SQLException | ClassNotFoundException e) {
                if (!failing) {
                    logger.warning("The database failed. Nothing is saved until it works again: " + e.getMessage());
                }
                failing = true;
                disconnect();
            }
        });
    }

    private void connect() throws SQLException, ClassNotFoundException {
        Class.forName("org.sqlite.JDBC"); // other plugins can keep DriverManager from finding it
        connection = DriverManager.getConnection(url);
        for (String table : tables) {
            try (PreparedStatement statement = connection.prepareStatement(table)) {
                statement.executeUpdate();
            }
        }
    }

    private void disconnect() {
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (SQLException e) {
            logger.warning("The database connection did not close: " + e.getMessage());
        }
        connection = null;
    }

    public interface Row<T> {
        T read(ResultSet result) throws SQLException;
    }

    private interface Work {
        void run(PreparedStatement statement) throws SQLException;
    }
}