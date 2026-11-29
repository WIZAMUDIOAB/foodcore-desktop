package com.foodcore.config;

import com.foodcore.util.RuntimeConfigStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbeddedDatabaseManagerUnitTest {

    @AfterEach
    void limpiarEstado() {
        RuntimeConfigStore.clear();
        System.clearProperty(EmbeddedDatabaseManager.PROP_EMBEDDED_MYSQL_DIR);
        Thread.interrupted();
    }

    @Test
    @DisplayName("Retorna NOT_BUNDLED si no existe mysql/ portátil empaquetado")
    void retornaNotBundledCuandoNoExisteMysql(@TempDir Path tempDir) throws Exception {
        EmbeddedDatabaseManager mgr = EmbeddedDatabaseManager.crearInstanciaAislada(
                tempDir.resolve("data"),
                tempDir.resolve("mysql-inexistente"),
                3307,
                new StubProcessRunner(),
                (h, p) -> false,
                new StubProvisioner());

        assertFalse(mgr.isEmbeddedMysqlAvailable());
        assertEquals(EmbeddedDatabaseManager.Status.NOT_BUNDLED, mgr.ensureReady());
    }

    @Test
    @DisplayName("Primer arranque inicializa mysql-data, aprovisiona cuentas separadas, guarda config.properties y detiene limpio")
    void primerArranqueYAplicacionPosterior(@TempDir Path tempDir) throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path mysqlDir = crearFakeMysqlDir(tempDir);

        StubProcessRunner runner = new StubProcessRunner();
        AtomicInteger portChecks = new AtomicInteger();
        EmbeddedDatabaseManager.PortProbe probe = (host, port) -> portChecks.getAndIncrement() >= 1;
        StubProvisioner provisioner = new StubProvisioner();

        EmbeddedDatabaseManager mgr = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, runner, probe, provisioner);

        assertTrue(mgr.isEmbeddedMysqlAvailable());
        EmbeddedDatabaseManager.Status st1 = mgr.ensureReady();
        assertEquals(EmbeddedDatabaseManager.Status.PROVISIONED_FIRST_RUN, st1);
        assertEquals(1, runner.initCalls);
        assertEquals(1, runner.startCalls);
        assertTrue(provisioner.provisioned);
        assertEquals("foodcore_migrator", provisioner.migratorUser);
        assertEquals("foodcore_app", provisioner.appUser);
        assertNotEquals(provisioner.migratorPass, provisioner.appPass);
        assertTrue(Files.isRegularFile(dataDir.resolve("my-embedded.ini")));
        assertEquals("3307", RuntimeConfigStore.getProperty("db.port"));
        assertTrue(mgr.isRunningManaged());

        mgr.stop();
        assertTrue(provisioner.shutdownCalled);
        assertFalse(mgr.isRunningManaged());
        // stop() debe ser idempotente
        mgr.stop();

        // Segundo arranque con mysql-data ya existente no re-ejecuta --initialize-insecure
        Files.createDirectories(dataDir.resolve("mysql-data").resolve("mysql"));
        portChecks.set(0);
        EmbeddedDatabaseManager mgr2 = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, runner, (h, p) -> true, provisioner);
        assertEquals(EmbeddedDatabaseManager.Status.ALREADY_RUNNING, mgr2.ensureReady());
        assertEquals(1, runner.initCalls);

        EmbeddedDatabaseManager mgr3 = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, runner, (h, p) -> portChecks.getAndIncrement() >= 1, provisioner);
        assertEquals(EmbeddedDatabaseManager.Status.STARTED_EXISTING, mgr3.ensureReady());
        assertEquals(2, runner.startCalls);
        mgr3.stop();
    }

    @Test
    @DisplayName("Propaga errores claros cuando --initialize-insecure falla o mysqld muere prematuramente")
    void fallaClaroEnErroresDeProceso(@TempDir Path tempDir) throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path mysqlDir = crearFakeMysqlDir(tempDir);

        StubProcessRunner failingInitRunner = new StubProcessRunner();
        failingInitRunner.initExitCode = 1;
        EmbeddedDatabaseManager mgrInitFail = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, failingInitRunner, (h, p) -> false, new StubProvisioner());
        assertThrows(IllegalStateException.class, mgrInitFail::ensureReady);

        StubProcessRunner deadStartRunner = new StubProcessRunner();
        deadStartRunner.processAlive = false;
        deadStartRunner.processExitCode = 2;
        EmbeddedDatabaseManager mgrDead = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, deadStartRunner, (h, p) -> false, new StubProvisioner());
        assertThrows(IllegalStateException.class, mgrDead::ensureReady);
    }

    @Test
    @DisplayName("Cubre resolución por propiedad, interrupción de arranque, stop forzado y validaciones de runner/probe")
    void cubreRamasResolvingStopYPortProbe(@TempDir Path tempDir) throws Exception {
        Path mysqlDir = crearFakeMysqlDir(tempDir);
        System.setProperty(EmbeddedDatabaseManager.PROP_EMBEDDED_MYSQL_DIR, mysqlDir.toString());
        EmbeddedDatabaseManager singleton = EmbeddedDatabaseManager.getInstance();
        Optional<Path> resolved = singleton.resolveEmbeddedMysqlDir();
        assertTrue(resolved.isPresent());
        assertEquals(mysqlDir.toAbsolutePath().normalize(), resolved.get());

        // Construir JDBC URL con y sin nombre de esquema
        assertTrue(EmbeddedDatabaseManager.construirJdbcUrl("", 3307).contains(":3307/?"));
        assertTrue(EmbeddedDatabaseManager.construirJdbcUrl("foodcore", 3308).contains(":3308/foodcore?"));

        // Stop forzado cuando waitFor devuelve false
        Path dataDir = tempDir.resolve("data-stop");
        StubProcessRunner stubbornRunner = new StubProcessRunner();
        stubbornRunner.waitForResult = false;
        EmbeddedDatabaseManager mgrStubborn = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 3307, stubbornRunner, (h, p) -> true, new StubProvisioner());
        mgrStubborn.ensureReady();
        assertTrue(mgrStubborn.isRunningManaged());
        mgrStubborn.stop();
        assertFalse(mgrStubborn.isRunningManaged());

        // Interrupción controlada durante espera de arranque
        Path dataInt = tempDir.resolve("data-int");
        Files.createDirectories(dataInt.resolve("mysql-data").resolve("mysql"));
        EmbeddedDatabaseManager mgrInterrupted = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataInt,
                mysqlDir,
                3307,
                new StubProcessRunner(),
                (h, p) -> {
                    Thread.currentThread().interrupt();
                    return false;
                },
                new StubProvisioner());
        assertThrows(InterruptedException.class, mgrInterrupted::ensureReady);
        assertTrue(Thread.interrupted(), "Limpiar flag de interrupción tras el test");

        // DefaultPortProbe y validaciones de DefaultProcessRunner y DefaultSqlProvisioner
        EmbeddedDatabaseManager.PortProbe portProbe = EmbeddedDatabaseManager.defaultPortProbe();
        int closedPort;
        try (ServerSocket ss = new ServerSocket(0)) {
            int openPort = ss.getLocalPort();
            closedPort = openPort;
            assertTrue(portProbe.isOpen("127.0.0.1", openPort));
        }
        assertFalse(portProbe.isOpen("127.0.0.1", closedPort));

        EmbeddedDatabaseManager.ProcessRunner defaultRunner = EmbeddedDatabaseManager.defaultProcessRunner();
        assertThrows(IllegalArgumentException.class,
                () -> defaultRunner.start(List.of(), tempDir, tempDir.resolve("p.log")));
        assertThrows(IllegalArgumentException.class,
                () -> defaultRunner.start(List.of("cmd.exe", "/c", "echo"), tempDir, tempDir.resolve("p.log")));
        assertThrows(IllegalArgumentException.class,
                () -> defaultRunner.runAndWait(List.of(), tempDir, tempDir.resolve("p.log"), Duration.ofSeconds(1)));

        EmbeddedDatabaseManager.SqlProvisioner defaultProvisioner = EmbeddedDatabaseManager.defaultSqlProvisioner();
        String closedJdbc = "jdbc:mysql://127.0.0.1:" + closedPort + "/foodcore?connectTimeout=200&socketTimeout=200";
        defaultProvisioner.shutdownGracefully(closedJdbc, "foodcore_migrator", "dummy");
        assertThrows(SQLException.class,
                () -> defaultProvisioner.provision(closedJdbc, "foodcore", "mig", "p1", "app", "p2", "rootp"));

        // Stop cuando el proceso ya murió + puerto <= 0 usa default
        EmbeddedDatabaseManager deadStopMgr = EmbeddedDatabaseManager.crearInstanciaAislada(
                dataDir, mysqlDir, 0, new StubProcessRunner(), (h, p) -> true, new StubProvisioner());
        deadStopMgr.ensureReady();
        deadStopMgr.stop();
        assertFalse(deadStopMgr.isRunningManaged());

        // Ruta fallback sin mysqld válido + ProcessBuilder sobre stub no ejecutable
        System.setProperty(EmbeddedDatabaseManager.PROP_EMBEDDED_MYSQL_DIR, tempDir.resolve("inexistente").toString());
        assertFalse(singleton.resolveEmbeddedMysqlDir().isPresent());
        System.clearProperty(EmbeddedDatabaseManager.PROP_EMBEDDED_MYSQL_DIR);
        assertFalse(singleton.resolveEmbeddedMysqlDir().isPresent());
        assertThrows(IOException.class,
                () -> defaultRunner.start(
                        List.of(mysqlDir.resolve("bin").resolve("mysqld.exe").toString()),
                        tempDir,
                        null));
    }

    private static Path crearFakeMysqlDir(Path root) throws Exception {
        Path mysqlDir = root.resolve("mysql");
        Path bin = mysqlDir.resolve("bin");
        Files.createDirectories(bin);
        Files.writeString(bin.resolve("mysqld.exe"), "stub");
        Files.writeString(bin.resolve("mysqld"), "stub");
        return mysqlDir;
    }

    private static final class StubProcessRunner implements EmbeddedDatabaseManager.ProcessRunner {
        int initCalls;
        int startCalls;
        int initExitCode;
        boolean processAlive = true;
        int processExitCode;
        boolean waitForResult = true;
        final List<List<String>> commands = new ArrayList<>();

        @Override
        public Process start(List<String> command, Path workDir, Path logFile) {
            startCalls++;
            commands.add(command);
            return new FakeProcess(processAlive, processExitCode, waitForResult);
        }

        @Override
        public int runAndWait(List<String> command, Path workDir, Path logFile, Duration timeout) {
            initCalls++;
            commands.add(command);
            return initExitCode;
        }
    }

    private static final class StubProvisioner implements EmbeddedDatabaseManager.SqlProvisioner {
        boolean provisioned;
        boolean shutdownCalled;
        String migratorUser;
        String migratorPass;
        String appUser;
        String appPass;

        @Override
        public void provision(String rootJdbcUrl, String dbName, String migratorUser,
                              String migratorPass, String appUser, String appPass, String newRootPass)
                throws SQLException {
            this.provisioned = true;
            this.migratorUser = migratorUser;
            this.migratorPass = migratorPass;
            this.appUser = appUser;
            this.appPass = appPass;
        }

        @Override
        public void shutdownGracefully(String jdbcUrl, String user, String pass) {
            this.shutdownCalled = true;
        }
    }

    private static final class FakeProcess extends Process {
        private final AtomicBoolean alive;
        private final int exitCode;
        private final boolean waitForResult;

        private FakeProcess(boolean initialAlive, int exitCode, boolean waitForResult) {
            this.alive = new AtomicBoolean(initialAlive);
            this.exitCode = exitCode;
            this.waitForResult = waitForResult;
        }

        @Override
        public OutputStream getOutputStream() {
            return new ByteArrayOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public int waitFor() {
            alive.set(false);
            return exitCode;
        }

        @Override
        public boolean waitFor(long timeout, java.util.concurrent.TimeUnit unit) {
            if (waitForResult) {
                alive.set(false);
            }
            return waitForResult;
        }

        @Override
        public int exitValue() {
            return exitCode;
        }

        @Override
        public boolean isAlive() {
            return alive.get();
        }

        @Override
        public void destroy() {
            alive.set(false);
        }

        @Override
        public Process destroyForcibly() {
            alive.set(false);
            return this;
        }
    }
}
