package com.foodcore.config;

import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.RuntimeConfigStore;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Gestor de ciclo de vida para MySQL 8.0 Portable embebido en {@code 127.0.0.1:3307}
 * con {@code --datadir=%LOCALAPPDATA%\FoodCoreERP\mysql-data}.
 * No interfiere con instalaciones previas de MySQL en el puerto 3306 ni solicita clave root al usuario.
 */
public final class EmbeddedDatabaseManager {

    private static final Logger LOGGER = Logger.getLogger(EmbeddedDatabaseManager.class.getName());

    public static final int DEFAULT_EMBEDDED_PORT = 3307;
    public static final String DEFAULT_DB_NAME = "foodcore";
    public static final String APP_USER = "foodcore_app";
    public static final String MIGRATOR_USER = "foodcore_migrator";
    public static final String PROP_EMBEDDED_MYSQL_DIR = "foodcore.mysql.embedded.dir";
    public static final String ENV_EMBEDDED_MYSQL_DIR = "FOODCORE_EMBEDDED_MYSQL_DIR";

    private static final Duration INIT_TIMEOUT = Duration.ofSeconds(120);
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(60);
    private static final long POLL_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(200);

    private static final EmbeddedDatabaseManager INSTANCE = new EmbeddedDatabaseManager();

    public enum Status {
        NOT_BUNDLED,
        PROVISIONED_FIRST_RUN,
        STARTED_EXISTING,
        ALREADY_RUNNING
    }

    public interface ProcessRunner {
        Process start(List<String> command, Path workDir, Path logFile) throws IOException;

        int runAndWait(List<String> command, Path workDir, Path logFile, Duration timeout)
                throws IOException, InterruptedException;
    }

    public interface PortProbe {
        boolean isOpen(String host, int port);
    }

    public interface SqlProvisioner {
        void provision(
                String rootJdbcUrl,
                String dbName,
                String migratorUser,
                String migratorPass,
                String appUser,
                String appPass,
                String newRootPass) throws SQLException;

        void shutdownGracefully(String jdbcUrl, String user, String pass);
    }

    private final Path dataDirOverride;
    private final Path mysqlDirOverride;
    private final int port;
    private final ProcessRunner processRunner;
    private final PortProbe portProbe;
    private final SqlProvisioner sqlProvisioner;
    private final Object lifecycleLock = new Object();

    private Process managedProcess;
    private boolean startedByManager;

    private EmbeddedDatabaseManager() {
        this(null, null, DEFAULT_EMBEDDED_PORT,
                new DefaultProcessRunner(),
                new DefaultPortProbe(),
                new DefaultSqlProvisioner());
    }

    private EmbeddedDatabaseManager(
            Path dataDirOverride,
            Path mysqlDirOverride,
            int port,
            ProcessRunner processRunner,
            PortProbe portProbe,
            SqlProvisioner sqlProvisioner) {
        this.dataDirOverride = dataDirOverride;
        this.mysqlDirOverride = mysqlDirOverride;
        this.port = port > 0 ? port : DEFAULT_EMBEDDED_PORT;
        this.processRunner = Objects.requireNonNull(processRunner, "processRunner requerido");
        this.portProbe = Objects.requireNonNull(portProbe, "portProbe requerido");
        this.sqlProvisioner = Objects.requireNonNull(sqlProvisioner, "sqlProvisioner requerido");
    }

    static EmbeddedDatabaseManager crearInstanciaAislada(
            Path dataDirOverride,
            Path mysqlDirOverride,
            int port,
            ProcessRunner processRunner,
            PortProbe portProbe,
            SqlProvisioner sqlProvisioner) {
        return new EmbeddedDatabaseManager(
                dataDirOverride, mysqlDirOverride, port, processRunner, portProbe, sqlProvisioner);
    }

    public static EmbeddedDatabaseManager getInstance() {
        return INSTANCE;
    }

    static ProcessRunner defaultProcessRunner() {
        return new DefaultProcessRunner();
    }

    static PortProbe defaultPortProbe() {
        return new DefaultPortProbe();
    }

    static SqlProvisioner defaultSqlProvisioner() {
        return new DefaultSqlProvisioner();
    }

    /**
     * Indica si la distribución portable de MySQL 8.0 está presente junto al ejecutable o configurada.
     */
    public boolean isEmbeddedMysqlAvailable() {
        return resolveEmbeddedMysqlDir().isPresent();
    }

    /**
     * Resuelve el directorio raíz de MySQL 8.0 Portable si contiene {@code bin/mysqld[.exe]}.
     */
    public Optional<Path> resolveEmbeddedMysqlDir() {
        if (mysqlDirOverride != null) {
            return resolveValidMysqlDir(mysqlDirOverride);
        }
        String sysProp = System.getProperty(PROP_EMBEDDED_MYSQL_DIR);
        if (sysProp != null && !sysProp.isBlank()) {
            Optional<Path> resolved = resolveValidMysqlDir(Path.of(sysProp.trim()));
            if (resolved.isPresent()) {
                return resolved;
            }
        }
        String envVal = System.getenv(ENV_EMBEDDED_MYSQL_DIR);
        if (envVal != null && !envVal.isBlank()) {
            Optional<Path> resolved = resolveValidMysqlDir(Path.of(envVal.trim()));
            if (resolved.isPresent()) {
                return resolved;
            }
        }
        Path installDir = FoodCorePaths.resolveInstallDir();
        Optional<Path> inInstall = resolveValidMysqlDir(installDir.resolve("mysql"));
        if (inInstall.isPresent()) {
            return inInstall;
        }
        Path parent = installDir.getParent();
        if (parent != null) {
            Optional<Path> inParent = resolveValidMysqlDir(parent.resolve("mysql"));
            if (inParent.isPresent()) {
                return inParent;
            }
        }
        return resolveValidMysqlDir(Path.of("mysql").toAbsolutePath().normalize());
    }

    /**
     * Prepara e inicia MySQL 8.0 Portable en {@code 127.0.0.1:3307} si está empaquetado.
     * En primer arranque inicializa {@code mysql-data}, aprovisiona cuentas separadas y guarda {@code config.properties}.
     */
    public Status ensureReady() throws IOException, InterruptedException, SQLException {
        synchronized (lifecycleLock) {
            Optional<Path> mysqlDirOpt = resolveEmbeddedMysqlDir();
            if (mysqlDirOpt.isEmpty()) {
                return Status.NOT_BUNDLED;
            }

            Path mysqlDir = mysqlDirOpt.get();
            Path mysqldExe = resolveMysqldExecutable(mysqlDir)
                    .orElseThrow(() -> new IllegalStateException("No se encontró ejecutable mysqld en " + mysqlDir));

            Path activeDataDir = dataDirOverride != null ? dataDirOverride : FoodCorePaths.dataDir();
            FoodCorePaths.ensureDataDirectories(activeDataDir);

            Path mysqlDataDir = activeDataDir.resolve("mysql-data");
            Path iniFile = activeDataDir.resolve("my-embedded.ini");
            Path logsDir = activeDataDir.resolve("logs");
            Path mysqlLog = logsDir.resolve("mysql-embedded.log");
            Path configFile = activeDataDir.resolve("config.properties");

            boolean dataInitialized = Files.isDirectory(mysqlDataDir.resolve("mysql"));
            escribirConfiguracionIni(iniFile, mysqlDir, mysqlDataDir, mysqlLog, port);

            if (!dataInitialized) {
                Files.createDirectories(mysqlDataDir);
                LOGGER.info("Primer arranque: inicializando MySQL 8.0 Portable en " + mysqlDataDir);
                int initExit = processRunner.runAndWait(
                        List.of(
                                mysqldExe.toString(),
                                "--defaults-file=" + iniFile.toAbsolutePath().normalize(),
                                "--initialize-insecure",
                                "--console"
                        ),
                        mysqlDir,
                        mysqlLog,
                        INIT_TIMEOUT
                );
                if (initExit != 0) {
                    throw new IllegalStateException(
                            "mysqld --initialize-insecure finalizó con código " + initExit
                            + ". Revise " + mysqlLog);
                }

                iniciarProcesoYAguardarPuerto(mysqldExe, iniFile, mysqlDir, mysqlLog);

                String migratorPass = ZeroConfigBootstrap.generateStrongUrlToken(24);
                String appPass = ZeroConfigBootstrap.generateStrongUrlToken(24);
                String rootLockPass = ZeroConfigBootstrap.generateStrongUrlToken(24);

                String rootUrl = construirJdbcUrl("", port);
                sqlProvisioner.provision(
                        rootUrl, DEFAULT_DB_NAME, MIGRATOR_USER, migratorPass, APP_USER, appPass, rootLockPass);

                Properties props = RuntimeConfigStore.loadFromFile(configFile);
                props.setProperty("db.host", "127.0.0.1");
                props.setProperty("db.port", String.valueOf(port));
                props.setProperty("db.name", DEFAULT_DB_NAME);
                props.setProperty("db.sslMode", "REQUIRED");
                props.setProperty("db.serverTimezone", "America/Lima");
                props.setProperty("db.url", construirJdbcUrl(DEFAULT_DB_NAME, port));
                props.setProperty("db.user", APP_USER);
                props.setProperty("db.password", appPass);
                props.setProperty("db.migrator.user", MIGRATOR_USER);
                props.setProperty("db.migrator.password", migratorPass);
                RuntimeConfigStore.saveAndApply(configFile, props);
                LOGGER.info("Base de datos embebida aprovisionada exitosamente en 127.0.0.1:" + port);
                return Status.PROVISIONED_FIRST_RUN;
            }

            RuntimeConfigStore.loadFromFile(configFile);
            if (portProbe.isOpen("127.0.0.1", port)) {
                return Status.ALREADY_RUNNING;
            }

            iniciarProcesoYAguardarPuerto(mysqldExe, iniFile, mysqlDir, mysqlLog);
            return Status.STARTED_EXISTING;
        }
    }

    /**
     * Detiene limpiamente la instancia gestionada de MySQL Portable si fue iniciada por esta aplicación.
     */
    public void stop() {
        synchronized (lifecycleLock) {
            if (!startedByManager || managedProcess == null) {
                return;
            }
            Process proc = managedProcess;
            try {
                if (proc.isAlive()) {
                    String migUser = RuntimeConfigStore.getProperty("db.migrator.user");
                    String migPass = RuntimeConfigStore.getProperty("db.migrator.password");
                    if (migUser != null && migPass != null) {
                        sqlProvisioner.shutdownGracefully(construirJdbcUrl(DEFAULT_DB_NAME, port), migUser, migPass);
                    }
                    if (!proc.waitFor(8, TimeUnit.SECONDS)) {
                        proc.destroy();
                        if (!proc.waitFor(3, TimeUnit.SECONDS)) {
                            proc.destroyForcibly();
                        }
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                proc.destroyForcibly();
            } finally {
                managedProcess = null;
                startedByManager = false;
            }
        }
    }

    public boolean isRunningManaged() {
        synchronized (lifecycleLock) {
            return managedProcess != null && managedProcess.isAlive();
        }
    }

    static String construirJdbcUrl(String dbName, int port) {
        String dbPart = (dbName == null || dbName.isBlank()) ? "" : dbName.trim();
        return "jdbc:mysql://127.0.0.1:" + port + "/" + dbPart
                + "?sslMode=REQUIRED&allowPublicKeyRetrieval=true"
                + "&serverTimezone=America/Lima&characterEncoding=UTF-8";
    }

    private void iniciarProcesoYAguardarPuerto(Path mysqldExe, Path iniFile, Path mysqlDir, Path mysqlLog)
            throws IOException, InterruptedException {
        Process proc = processRunner.start(
                List.of(
                        mysqldExe.toString(),
                        "--defaults-file=" + iniFile.toAbsolutePath().normalize(),
                        "--console"
                ),
                mysqlDir,
                mysqlLog
        );
        this.managedProcess = proc;
        this.startedByManager = true;

        long deadlineNanos = System.nanoTime() + STARTUP_TIMEOUT.toNanos();
        while (System.nanoTime() < deadlineNanos) {
            if (portProbe.isOpen("127.0.0.1", port)) {
                return;
            }
            if (!proc.isAlive()) {
                int code = proc.exitValue();
                this.managedProcess = null;
                this.startedByManager = false;
                throw new IllegalStateException(
                        "mysqld finalizó prematuramente durante el arranque (código " + code + "). Revise " + mysqlLog);
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Espera de arranque de MySQL embebido interrumpida.");
            }
            LockSupport.parkNanos(POLL_INTERVAL_NANOS);
        }
        proc.destroyForcibly();
        this.managedProcess = null;
        this.startedByManager = false;
        throw new IllegalStateException(
                "Tiempo de espera agotado iniciando MySQL embebido en 127.0.0.1:" + port + ". Revise " + mysqlLog);
    }

    private static void escribirConfiguracionIni(
            Path iniFile, Path mysqlDir, Path mysqlDataDir, Path logError, int port) throws IOException {
        String basePath = mysqlDir.toAbsolutePath().normalize().toString().replace('\\', '/');
        String dataPath = mysqlDataDir.toAbsolutePath().normalize().toString().replace('\\', '/');
        String errPath = logError.toAbsolutePath().normalize().toString().replace('\\', '/');

        String iniContent = String.join(System.lineSeparator(),
                "[mysqld]",
                "basedir=" + basePath,
                "datadir=" + dataPath,
                "port=" + port,
                "bind-address=127.0.0.1",
                "character-set-server=utf8mb4",
                "collation-server=utf8mb4_unicode_ci",
                "default_authentication_plugin=caching_sha2_password",
                "innodb_buffer_pool_size=128M",
                "max_connections=50",
                "mysqlx=0",
                "log-error=" + errPath,
                ""
        );
        Files.writeString(iniFile, iniContent, StandardCharsets.UTF_8);
    }

    private static Optional<Path> resolveValidMysqlDir(Path candidate) {
        if (candidate == null) {
            return Optional.empty();
        }
        Path normalized = candidate.toAbsolutePath().normalize();
        if (resolveMysqldExecutable(normalized).isPresent()) {
            return Optional.of(normalized);
        }
        return Optional.empty();
    }

    private static Optional<Path> resolveMysqldExecutable(Path mysqlDir) {
        if (mysqlDir == null || !Files.isDirectory(mysqlDir)) {
            return Optional.empty();
        }
        Path binDir = mysqlDir.resolve("bin");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path primary = binDir.resolve(windows ? "mysqld.exe" : "mysqld");
        if (Files.isRegularFile(primary)) {
            return Optional.of(primary.toAbsolutePath().normalize());
        }
        Path fallback = binDir.resolve(windows ? "mysqld" : "mysqld.exe");
        if (Files.isRegularFile(fallback)) {
            return Optional.of(fallback.toAbsolutePath().normalize());
        }
        return Optional.empty();
    }

    private static final class DefaultProcessRunner implements ProcessRunner {
        @Override
        public Process start(List<String> command, Path workDir, Path logFile) throws IOException {
            if (command == null || command.isEmpty()) {
                throw new IllegalArgumentException("Comando de MySQL embebido vacío");
            }
            Path exeName = Path.of(command.get(0)).getFileName();
            String exe = exeName != null ? exeName.toString().toLowerCase(Locale.ROOT) : "";
            if (!"mysqld".equals(exe) && !"mysqld.exe".equals(exe)) {
                throw new IllegalArgumentException("Ejecutable no permitido para MySQL embebido: " + exe);
            }
            Path logParent = logFile != null ? logFile.getParent() : null;
            if (logParent != null) {
                Files.createDirectories(logParent);
            }
            ProcessBuilder pb = new ProcessBuilder(command);
            if (workDir != null) {
                pb.directory(workDir.toFile());
            }
            pb.redirectErrorStream(true);
            if (logFile != null) {
                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            }
            return pb.start();
        }

        @Override
        public int runAndWait(List<String> command, Path workDir, Path logFile, Duration timeout)
                throws IOException, InterruptedException {
            Process proc = start(command, workDir, logFile);
            boolean finished = proc.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
                throw new IllegalStateException("Timeout ejecutando comando MySQL embebido.");
            }
            return proc.exitValue();
        }
    }

    private static final class DefaultPortProbe implements PortProbe {
        @Override
        public boolean isOpen(String host, int port) {
            try (SocketChannel channel = SocketChannel.open()) {
                channel.socket().connect(
                        new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 250);
                return true;
            } catch (IOException ex) {
                return false;
            }
        }
    }

    private static final class DefaultSqlProvisioner implements SqlProvisioner {
        @Override
        public void provision(
                String rootJdbcUrl,
                String dbName,
                String migratorUser,
                String migratorPass,
                String appUser,
                String appPass,
                String newRootPass) throws SQLException {
            Properties rootProps = new Properties();
            rootProps.setProperty("user", "root");
            try (Connection conn = DriverManager.getConnection(rootJdbcUrl, rootProps)) {
                try (Statement st = conn.createStatement()) {
                    st.execute("CREATE DATABASE IF NOT EXISTS foodcore "
                            + "CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "CREATE USER IF NOT EXISTS 'foodcore_migrator'@'127.0.0.1' IDENTIFIED BY ? REQUIRE SSL")) {
                    ps.setString(1, migratorPass);
                    ps.execute();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "CREATE USER IF NOT EXISTS 'foodcore_migrator'@'localhost' IDENTIFIED BY ? REQUIRE SSL")) {
                    ps.setString(1, migratorPass);
                    ps.execute();
                }
                try (Statement st = conn.createStatement()) {
                    st.execute("GRANT CREATE, ALTER, DROP, INDEX, REFERENCES, CREATE ROUTINE, ALTER ROUTINE, "
                            + "EXECUTE, TRIGGER, CREATE VIEW, SHOW VIEW, SELECT, INSERT, UPDATE, DELETE "
                            + "ON foodcore.* TO 'foodcore_migrator'@'127.0.0.1'");
                    st.execute("GRANT SHUTDOWN ON *.* TO 'foodcore_migrator'@'127.0.0.1'");
                    st.execute("GRANT CREATE, ALTER, DROP, INDEX, REFERENCES, CREATE ROUTINE, ALTER ROUTINE, "
                            + "EXECUTE, TRIGGER, CREATE VIEW, SHOW VIEW, SELECT, INSERT, UPDATE, DELETE "
                            + "ON foodcore.* TO 'foodcore_migrator'@'localhost'");
                    st.execute("GRANT SHUTDOWN ON *.* TO 'foodcore_migrator'@'localhost'");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "CREATE USER IF NOT EXISTS 'foodcore_app'@'127.0.0.1' IDENTIFIED BY ? REQUIRE SSL")) {
                    ps.setString(1, appPass);
                    ps.execute();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "CREATE USER IF NOT EXISTS 'foodcore_app'@'localhost' IDENTIFIED BY ? REQUIRE SSL")) {
                    ps.setString(1, appPass);
                    ps.execute();
                }
                try (Statement st = conn.createStatement()) {
                    st.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON foodcore.* TO 'foodcore_app'@'127.0.0.1'");
                    st.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON foodcore.* TO 'foodcore_app'@'localhost'");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "ALTER USER 'root'@'localhost' IDENTIFIED BY ?")) {
                    ps.setString(1, newRootPass);
                    ps.execute();
                }
                try (Statement st = conn.createStatement()) {
                    st.execute("FLUSH PRIVILEGES");
                }
            }
        }

        @Override
        public void shutdownGracefully(String jdbcUrl, String user, String pass) {
            try (Connection conn = DriverManager.getConnection(jdbcUrl, user, pass);
                 Statement st = conn.createStatement()) {
                st.execute("SHUTDOWN");
            } catch (SQLException ex) {
                LOGGER.log(Level.FINE, "Aviso enviando SHUTDOWN a MySQL embebido: " + ex.getMessage(), ex);
            }
        }
    }
}
