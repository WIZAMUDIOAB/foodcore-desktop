package com.foodcore.util;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.CodeSource;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Resolución canónica de rutas mutables e inmutables de FoodCore ERP.
 * Separa por completo los datos mutables del directorio de instalación del ejecutable:
 * {@code %LOCALAPPDATA%\FoodCoreERP} en Windows y {@code ~/.local/share/FoodCoreERP} en Linux.
 */
public final class FoodCorePaths {

    private static final Logger LOGGER = Logger.getLogger(FoodCorePaths.class.getName());
    public static final String PROP_DATA_DIR = "foodcore.data.dir";
    public static final String ENV_DATA_DIR = "FOODCORE_DATA_DIR";
    private static final String APP_DIR_NAME = "FoodCoreERP";

    private FoodCorePaths() {
    }

    /**
     * Retorna el directorio raíz de datos mutables de FoodCore ERP.
     */
    public static Path dataDir() {
        return resolveDataDir(
                System.getProperty("os.name", ""),
                System::getenv,
                System::getProperty,
                System.getProperty("user.home", ".")
        );
    }

    public static Path resolveDataDir(
            String osName,
            UnaryOperator<String> envLookup,
            UnaryOperator<String> propLookup,
            String userHome) {
        UnaryOperator<String> env = envLookup != null ? envLookup : System::getenv;
        UnaryOperator<String> prop = propLookup != null ? propLookup : System::getProperty;

        String propOverride = trimToNull(prop.apply(PROP_DATA_DIR));
        if (propOverride != null) {
            return Path.of(propOverride).toAbsolutePath().normalize();
        }
        String envOverride = trimToNull(env.apply(ENV_DATA_DIR));
        if (envOverride != null) {
            return Path.of(envOverride).toAbsolutePath().normalize();
        }

        String home = trimToNull(userHome);
        Path homePath = Path.of(home != null ? home : ".").toAbsolutePath().normalize();
        String osLower = osName != null ? osName.toLowerCase(Locale.ROOT) : "";
        if (osLower.contains("win")) {
            String localAppData = trimToNull(env.apply("LOCALAPPDATA"));
            if (localAppData != null) {
                return Path.of(localAppData).toAbsolutePath().normalize().resolve(APP_DIR_NAME);
            }
            return homePath.resolve("AppData").resolve("Local").resolve(APP_DIR_NAME);
        }

        String xdgDataHome = trimToNull(env.apply("XDG_DATA_HOME"));
        if (xdgDataHome != null) {
            return Path.of(xdgDataHome).toAbsolutePath().normalize().resolve(APP_DIR_NAME);
        }
        return homePath.resolve(".local").resolve("share").resolve(APP_DIR_NAME);
    }

    public static Path configFile() {
        return dataDir().resolve("config.properties");
    }

    public static Path logsDir() {
        return dataDir().resolve("logs");
    }

    public static Path logFile() {
        return logsDir().resolve("foodcore.log");
    }

    public static Path certsDir() {
        return dataDir().resolve("certs");
    }

    public static Path keystoreFile() {
        return certsDir().resolve("keystore.jks");
    }

    public static Path certFile() {
        return certsDir().resolve("foodcore.cer");
    }

    public static Path uploadsDir() {
        return dataDir().resolve("uploads");
    }

    public static Path uploadsPlatillosDir() {
        return uploadsDir().resolve("platillos");
    }

    public static Path uploadsQrDir() {
        return uploadsDir().resolve("qr");
    }

    public static Path uploadsExpedientesDir() {
        return uploadsDir().resolve("expedientes");
    }

    public static Path mysqlDataDir() {
        return dataDir().resolve("mysql-data");
    }

    public static Path embeddedMysqlIniFile() {
        return dataDir().resolve("my-embedded.ini");
    }

    public static Path lockFile() {
        return dataDir().resolve("foodcore.lock");
    }

    public static Path offlineDbFile() {
        return dataDir().resolve("offline").resolve("terminal_local.db");
    }

    /**
     * Resuelve el directorio raíz donde está instalado el ejecutable/JAR de FoodCore ERP.
     */
    public static Path resolveInstallDir() {
        String jpackageAppPath = trimToNull(System.getProperty("jpackage.app-path"));
        if (jpackageAppPath != null) {
            Path exeParent = Path.of(jpackageAppPath).toAbsolutePath().normalize().getParent();
            if (exeParent != null) {
                return exeParent;
            }
        }
        try {
            CodeSource cs = FoodCorePaths.class.getProtectionDomain().getCodeSource();
            if (cs != null && cs.getLocation() != null) {
                Path codePath = Path.of(cs.getLocation().toURI()).toAbsolutePath().normalize();
                Path base = Files.isRegularFile(codePath) ? codePath.getParent() : codePath;
                Path fileName = base != null ? base.getFileName() : null;
                if (fileName != null
                        && ("app".equalsIgnoreCase(fileName.toString())
                        || "target".equalsIgnoreCase(fileName.toString()))) {
                    Path parent = base.getParent();
                    if (parent != null) {
                        return parent;
                    }
                }
                if (base != null) {
                    return base;
                }
            }
        } catch (URISyntaxException | SecurityException ex) {
            LOGGER.log(Level.FINE, "No se pudo resolver directorio desde CodeSource", ex);
        }
        return Path.of(".").toAbsolutePath().normalize();
    }

    /**
     * Crea la estructura de directorios mutables dentro de {@link #dataDir()}.
     */
    public static void ensureDataDirectories() throws IOException {
        ensureDataDirectories(dataDir());
    }

    public static void ensureDataDirectories(Path rootDir) throws IOException {
        Files.createDirectories(rootDir);
        Files.createDirectories(rootDir.resolve("logs"));
        Files.createDirectories(rootDir.resolve("certs"));
        Files.createDirectories(rootDir.resolve("uploads").resolve("platillos"));
        Files.createDirectories(rootDir.resolve("uploads").resolve("qr"));
        Files.createDirectories(rootDir.resolve("uploads").resolve("expedientes"));
        Files.createDirectories(rootDir.resolve("offline"));
    }

    /**
     * Aplica permisos owner-only (POSIX 600/700 o Windows ACL restringida al usuario actual).
     */
    public static void restrictOwnerOnlyPermissions(Path targetPath) throws IOException {
        if (targetPath == null || Files.notExists(targetPath)) {
            return;
        }
        PosixFileAttributeView posixView = Files.getFileAttributeView(targetPath, PosixFileAttributeView.class);
        if (posixView != null) {
            posixView.setPermissions(PosixFilePermissions.fromString(
                    Files.isDirectory(targetPath) ? "rwx------" : "rw-------"));
            return;
        }
        AclFileAttributeView aclView = Files.getFileAttributeView(targetPath, AclFileAttributeView.class);
        if (aclView != null) {
            UserPrincipal owner = aclView.getOwner();
            AclEntry.Builder builder = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class));
            if (Files.isDirectory(targetPath)) {
                builder.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
            }
            aclView.setAcl(List.of(builder.build()));
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
