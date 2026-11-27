package com.foodcore.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guardas arquitectónicas de seguridad y concurrencia para Sub-Fase A (v5.1.0):
 * - ÍTEM 1: Sin bypass en memoria (pinsMemoria / AuthTestBypassConfig).
 * - ÍTEM 2: Sin contraseña de keystore hardcodeada.
 * - ÍTEM 3: Todos los hilos asíncronos de controladores unificados en UiAsyncExecutor (0 "new Thread").
 */
class ControllerThreadingArchitectureTest {

    @Test
    @DisplayName("ÍTEM 3: Ningún controlador JavaFX instancia 'new Thread' directamente")
    void ningunControladorUsaNewThreadManual() throws IOException {
        Path controllersDir = Path.of("src", "main", "java", "com", "foodcore", "controller");
        List<String> violaciones = new ArrayList<>();

        try (Stream<Path> files = Files.walk(controllersDir)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(path -> {
                try {
                    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        if (lines.get(i).contains("new Thread")) {
                            violaciones.add(path.getFileName() + ":" + (i + 1) + " -> " + lines.get(i).trim());
                        }
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }

        assertTrue(violaciones.isEmpty(),
                "Los controladores deben usar UiAsyncExecutor y no 'new Thread': " + violaciones);
    }

    @Test
    @DisplayName("ÍTEM 1 & 2: Cero referencias a bypass en memoria o clave keystore en texto plano")
    void ceroReferenciasABypassOKeystoreHardcodeado() throws IOException {
        Path srcDir = Path.of("src");
        List<String> violaciones = new ArrayList<>();

        try (Stream<Path> files = Files.walk(srcDir)) {
            files.filter(Files::isRegularFile).forEach(path -> {
                String pStr = path.toString();
                if (pStr.endsWith(".png") || pStr.endsWith(".jpg") || pStr.endsWith(".ttf")
                        || pStr.endsWith(".woff2") || pStr.endsWith(".cer") || pStr.endsWith(".jks")) {
                    return;
                }
                try {
                    String content = Files.readString(path, StandardCharsets.UTF_8);
                    if (path.getFileName().toString().equals("ControllerThreadingArchitectureTest.java")) {
                        return;
                    }
                    if (content.contains("pins" + "Memoria")
                            || content.contains("AuthTest" + "BypassConfig")
                            || content.contains("esCredencial" + "OperativaValida")
                            || content.contains("foodcore" + "123")) {
                        violaciones.add(path.toString());
                    }
                } catch (IOException ignored) {
                    // Ignorar binarios no UTF-8
                }
            });
        }

        assertTrue(violaciones.isEmpty(), "Archivos con referencias prohibidas: " + violaciones);
    }

    @Test
    @DisplayName("Ola 1: Ningún controlador JavaFX usa JDBC o ConexionBD directamente")
    void ningunControladorUsaJdbcDirecto() throws IOException {
        Path controllersDir = Path.of("src", "main", "java", "com", "foodcore", "controller");
        List<String> prohibidos = List.of(
                "ConexionBD",
                "java.sql.Connection",
                "PreparedStatement",
                "ResultSet",
                "DriverManager");
        List<String> violaciones = new ArrayList<>();

        try (Stream<Path> files = Files.walk(controllersDir)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(path -> {
                try {
                    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        for (String prohibido : prohibidos) {
                            if (lines.get(i).contains(prohibido)) {
                                violaciones.add(path.getFileName() + ":" + (i + 1)
                                        + " -> " + lines.get(i).trim());
                            }
                        }
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }

        assertTrue(violaciones.isEmpty(),
                "Los controladores deben delegar el acceso JDBC en servicios: " + violaciones);
    }

    @Test
    @DisplayName("Ola 1: Cero referencias a Gson en src y pom.xml")
    void ceroReferenciasAGsonEnCodigoFuente() throws IOException {
        String firmaGson = "com.google." + "gson";
        List<String> violaciones = new ArrayList<>();

        try (Stream<Path> files = Files.walk(Path.of("src"))) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(path -> {
                try {
                    String content = Files.readString(path, StandardCharsets.UTF_8);
                    if (content.contains(firmaGson)) {
                        violaciones.add(path.toString());
                    }
                } catch (IOException ignored) {
                    // Ignorar archivos no legibles como UTF-8
                }
            });
        }

        Path pom = Path.of("pom.xml");
        if (Files.exists(pom) && Files.readString(pom, StandardCharsets.UTF_8).contains(firmaGson)) {
            violaciones.add(pom.toString());
        }

        assertTrue(violaciones.isEmpty(), "Referencias a Gson prohibidas: " + violaciones);
    }

    @Test
    @DisplayName("PR-12: 100% de los controladores con I/O usan UiAsyncExecutor sin exenciones para Lote 1 ni Lote 2")
    void todosLosControladoresConServiciosUsanUiAsyncExecutor() throws IOException {
        Path controllersDir = Path.of("src", "main", "java", "com", "foodcore", "controller");
        Set<String> sinIoPermitidos = Set.of(
                "JavaFxVentaPosInteractionPort.java",
                "KdsUiConstants.java",
                "MainDashboardController.java",
                "SplashController.java",
                "PersonalizacionProductoController.java");

        List<String> sinAsync = new ArrayList<>();
        List<String> allowlistViolations = new ArrayList<>();
        try (Stream<Path> files = Files.list(controllersDir)) {
            for (Path path : files.filter(p -> !Files.isDirectory(p) && p.toString().endsWith(".java")).toList()) {
                String nombre = path.getFileName().toString();
                String content = Files.readString(path, StandardCharsets.UTF_8);
                if (sinIoPermitidos.contains(nombre)) {
                    if (content.contains("java.sql.")
                            || content.contains("SQLException")
                            || content.contains("FileOutputStream")
                            || content.contains("Files.")) {
                        allowlistViolations.add(nombre);
                    }
                    continue;
                }
                if ("VentaController.java".equals(nombre)) {
                    Path ventaPkg = controllersDir.resolve("venta");
                    for (String helper : List.of(
                            "VentaPosOrdenOperacionesHelper.java",
                            "VentaPosMesasCatalogoHelper.java",
                            "VentaPosFidelizacionHelper.java")) {
                        String helperSrc = Files.readString(ventaPkg.resolve(helper), StandardCharsets.UTF_8);
                        assertTrue(helperSrc.contains("UiAsyncExecutor"),
                                "Helper POS delegado debe usar UiAsyncExecutor: " + helper);
                    }
                    continue;
                }
                if (!content.contains("UiAsyncExecutor")) {
                    sinAsync.add(nombre);
                }
                assertFalse(content.contains("com.foodcore.dao.impl."),
                        "Controlador no debe referenciar dao.impl: " + nombre);
                assertFalse(content.contains("com.foodcore.service.impl."),
                        "Controlador no debe referenciar service.impl: " + nombre);
            }
        }

        assertTrue(allowlistViolations.isEmpty(),
                "Controladores declarados sin I/O no deben ejecutar I/O bloqueante: " + allowlistViolations);
        assertTrue(sinAsync.isEmpty(),
                "Todos los controladores con I/O/servicios deben usar UiAsyncExecutor: " + sinAsync);
    }

    @Test
    @DisplayName("PR-34 / F-CONC-023: Platform.runLater centralizado exclusivamente en UiAsyncExecutor")
    void platformRunLaterCentralizadoEnUiAsyncExecutor() throws IOException {
        Path mainSrc = Path.of("src", "main", "java");
        List<String> violaciones = new ArrayList<>();
        try (Stream<Path> files = Files.walk(mainSrc)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(path -> {
                if ("UiAsyncExecutor.java".equals(path.getFileName().toString())) {
                    return;
                }
                try {
                    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        if (lines.get(i).contains("Platform.runLater")) {
                            violaciones.add(path.getFileName() + ":" + (i + 1) + " -> " + lines.get(i).trim());
                        }
                    }
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            });
        }
        assertTrue(violaciones.isEmpty(),
                "Todo despacho al hilo FX debe centralizarse en UiAsyncExecutor.runOnFx / runOnFxIfActive: "
                        + violaciones);
    }

    @Test
    @DisplayName("PR-34 / F-TEST-008: Ningún handler @FXML invoca servicios/casos de uso bloqueantes fuera de UiAsyncExecutor")
    void ningunHandlerFxmlInvocaServicioBloqueanteEnFxat() throws IOException {
        Path controllersDir = Path.of("src", "main", "java", "com", "foodcore", "controller");
        List<Path> dirs = List.of(controllersDir, controllersDir.resolve("venta"));
        Pattern fieldPattern = Pattern.compile(
                "^\\s*private\\s+(?:final\\s+)?[A-Za-z0-9_<>]+(?:Service|UseCase)\\s+(\\w+)\\s*[;=]");
        Pattern methodPattern = Pattern.compile(
                "^\\s*(?:public|private|protected)\\s+[\\w<>\\[\\],\\s]+\\s+(\\w+)\\s*\\([^;]*\\)\\s*(?:throws\\s+[\\w,\\s]+)?\\{");
        Set<String> inMemoryHelpers = Set.of(
                "totpService.verificarCodigo",
                "totpService.generarSecretoBase32",
                "totpService.generarQrImageFx");

        List<String> violaciones = new ArrayList<>();
        for (Path dir : dirs) {
            if (!Files.exists(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.list(dir)) {
                for (Path path : files.filter(p -> !Files.isDirectory(p) && p.toString().endsWith(".java")).toList()) {
                    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                    List<String> svcFields = new ArrayList<>();
                    for (String line : lines) {
                        Matcher fm = fieldPattern.matcher(line);
                        if (fm.find()) {
                            svcFields.add(fm.group(1));
                        }
                    }
                    if (svcFields.isEmpty()) {
                        continue;
                    }
                    Pattern callPattern = Pattern.compile(
                            "\\b(" + String.join("|", svcFields) + ")\\.([a-zA-Z0-9_]+)\\s*\\(");
                    String currentMethod = "";
                    boolean inFxmlMethod = false;
                    int fxmlBraceDepth = -1;
                    int asyncDepth = -1;
                    int braceDepth = 0;

                    for (int i = 0; i < lines.size(); i++) {
                        String line = lines.get(i);
                        String trimmed = line.trim();
                        String prevTrimmed = i > 0 ? lines.get(i - 1).trim() : "";
                        Matcher mm = methodPattern.matcher(line);
                        if (mm.find()) {
                            currentMethod = mm.group(1) + ":" + (i + 1);
                            inFxmlMethod = prevTrimmed.contains("@FXML") || line.contains("@FXML");
                            fxmlBraceDepth = braceDepth;
                            asyncDepth = -1;
                        }
                        if (line.contains("UiAsyncExecutor.")
                                || line.contains("ejecutarMutacionAsync(")
                                || line.contains("exportarConSelector(")
                                || line.contains("ReporteExportUIHelper.exportarTablaConSelector(")
                                || line.contains("ImportacionUIHelper.")) {
                            if (asyncDepth < 0) {
                                asyncDepth = braceDepth;
                            }
                        }
                        if (inFxmlMethod && asyncDepth < 0 && !trimmed.startsWith("//") && !trimmed.startsWith("*")) {
                            Matcher cm = callPattern.matcher(line);
                            while (cm.find()) {
                                String targetCall = cm.group(1) + "." + cm.group(2);
                                if (!inMemoryHelpers.contains(targetCall)) {
                                    violaciones.add(path.getFileName() + ":" + (i + 1)
                                            + " [@FXML " + currentMethod + "] -> " + trimmed);
                                }
                            }
                        }
                        braceDepth += contarOcurrencias(line, '{') - contarOcurrencias(line, '}');
                        if (asyncDepth >= 0 && braceDepth <= asyncDepth && trimmed.endsWith(";")) {
                            asyncDepth = -1;
                        }
                        if (inFxmlMethod && braceDepth <= fxmlBraceDepth) {
                            inFxmlMethod = false;
                        }
                    }
                }
            }
        }
        assertTrue(violaciones.isEmpty(),
                "Handlers @FXML no deben invocar servicios bloqueantes fuera de UiAsyncExecutor: " + violaciones);
    }

    private static int contarOcurrencias(String text, char target) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }
}
