package com.foodcore;

import atlantafx.base.theme.PrimerLight;
import com.foodcore.api.ApiServer;
import com.foodcore.config.AppContainer;
import com.foodcore.config.EmbeddedDatabaseManager;
import com.foodcore.config.FlywayMigrator;
import com.foodcore.config.LoggingBootstrap;
import com.foodcore.config.SingleInstanceLock;
import com.foodcore.config.ZeroConfigBootstrap;
import com.foodcore.controller.ExternalDbWizardDialog;
import com.foodcore.controller.SplashController;
import com.foodcore.controller.StartupErrorDialog;
import com.foodcore.util.AppVersion;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.FoodCorePaths;
import com.foodcore.net.ServidorSockets;
import com.foodcore.util.UiAsyncExecutor;
import com.foodcore.util.UiHostContext;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

/**
 * Punto de entrada principal para el ERP de Escritorio FoodCore v1.1.
 */
public class App extends Application {

    private static final Logger LOGGER = Logger.getLogger(App.class.getName());
    private static final String PREF_KEY_DARK_MODE = "foodcore.ui.darkMode";
    private static final java.time.Duration BOOTSTRAP_TIMEOUT_DEFAULT = java.time.Duration.ofSeconds(120);
    private static final AtomicBoolean SHUTDOWN_HOOK_REGISTRADO = new AtomicBoolean(false);
    private static Stage primaryStage;
    private static volatile boolean darkModeActivo = leerPreferenciaModoOscuro();

    static {
        UiHostContext.register(
                App::getPrimaryStage,
                App::isDarkModeActivo,
                App::setDarkModeActivo,
                App::applyStylesheets,
                App::aplicarModoOscuro,
                App::setRoot
        );
    }

    @Override
    public void start(Stage stage) {
        LoggingBootstrap.installBridge();
        registrarManejadorExcepcionesNoCapturadas();
        setPrimaryStage(stage);
        registrarShutdownHookUnaVez();
        stage.setOnCloseRequest(event -> detenerServiciosAplicacion());
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());
        cargarFuentesSistema();

        BootstrapSplash splash = crearPantallaSplashBootstrap();
        Scene splashScene = new Scene(splash.root(), 1080, 700);
        applyStylesheets(splashScene);

        stage.setTitle(AppVersion.appTitle("Sistema de Gestión Gastronómica"));
        stage.setMinWidth(1280);
        stage.setMinHeight(720);
        stage.setScene(splashScene);
        stage.setMaximized(true);
        stage.show();

        if (!EmbeddedDatabaseManager.getInstance().isEmbeddedMysqlAvailable()
                && !ZeroConfigBootstrap.hasValidDatabaseConfig()) {
            try {
                ZeroConfigBootstrap.ensureBaseConfig();
                boolean configurado = ExternalDbWizardDialog.showAndWaitFromBackground();
                if (!configurado) {
                    splash.spinner().setVisible(false);
                    splash.spinner().setManaged(false);
                    String msg = "Configuración de base de datos MySQL cancelada por el usuario.";
                    splash.statusLabel().setText(msg);
                    StartupErrorDialog.showFatalError(
                            "Configuración requerida",
                            "No se configuró una base de datos MySQL",
                            msg,
                            FoodCorePaths.logFile(),
                            null
                    );
                    return;
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
                LOGGER.log(Level.SEVERE, "Error preparando configuración inicial", ex);
                StartupErrorDialog.showFatalError(
                        "Error al iniciar FoodCore ERP",
                        "No se pudo preparar la configuración inicial",
                        ex.getMessage(),
                        FoodCorePaths.logFile(),
                        ex
                );
                return;
            }
        }

        Task<Void> bootstrapTask = crearBootstrapTask(
            () -> {
                ZeroConfigBootstrap.ensureBaseConfig();
                if (EmbeddedDatabaseManager.getInstance().isEmbeddedMysqlAvailable()) {
                    EmbeddedDatabaseManager.getInstance().ensureReady();
                }
                ConexionBD.validarVariablesEntornoObligatorias();
                FlywayMigrator.migrateOnBootstrap();
            },
            () -> ServidorSockets.getInstance().iniciar(),
            () -> {
                ApiServer.getInstance().iniciar();
                com.foodcore.service.TunnelService.iniciarEnSegundoPlano();
            }
        );
        splash.statusLabel().textProperty().bind(bootstrapTask.messageProperty());
        if (splash.progressBar() != null) {
            splash.progressBar().progressProperty().bind(bootstrapTask.progressProperty());
        }

        bootstrapTask.setOnSucceeded(ev -> {
            splash.statusLabel().textProperty().unbind();
            if (splash.progressBar() != null) {
                splash.progressBar().progressProperty().unbind();
            }
            cargarVistaLoginInicial(stage, splash);
        });
        bootstrapTask.setOnFailed(ev -> {
            splash.statusLabel().textProperty().unbind();
            if (splash.progressBar() != null) {
                splash.progressBar().progressProperty().unbind();
            }
            splash.spinner().setVisible(false);
            splash.spinner().setManaged(false);
            Throwable cause = bootstrapTask.getException();
            LOGGER.log(Level.SEVERE, "Error crítico durante el arranque de FoodCore ERP", cause);
            String detail = (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank())
                ? cause.getMessage()
                : "Error inesperado al inicializar servicios.";
            splash.statusLabel().setText("No se pudo iniciar FoodCore ERP: " + detail);
            StartupErrorDialog.showFatalError(
                    "Error al iniciar FoodCore ERP",
                    "No se pudieron inicializar los servicios de base de datos o red",
                    detail,
                    FoodCorePaths.logFile(),
                    cause
            );
        });

        UiAsyncExecutor.ejecutar(bootstrapTask);
    }

    /**
     * Construye la tarea en segundo plano que ejecuta validación, migración Flyway y servidores locales
     * sin bloquear el JavaFX Application Thread.
     */
    public static Task<Void> crearBootstrapTask(
            UiAsyncExecutor.ThrowingRunnable migratorTask,
            UiAsyncExecutor.ThrowingRunnable socketStarter,
            UiAsyncExecutor.ThrowingRunnable apiStarter) {
        return crearBootstrapTask(migratorTask, socketStarter, apiStarter, BOOTSTRAP_TIMEOUT_DEFAULT);
    }

    /**
     * Construye la tarea de arranque en segundo plano aplicando un límite máximo (watchdog)
     * sobre la fase de validación y migración de base de datos.
     */
    public static Task<Void> crearBootstrapTask(
            UiAsyncExecutor.ThrowingRunnable migratorTask,
            UiAsyncExecutor.ThrowingRunnable socketStarter,
            UiAsyncExecutor.ThrowingRunnable apiStarter,
            java.time.Duration timeout) {
        Objects.requireNonNull(migratorTask, "La tarea de migración no puede ser nula.");
        Objects.requireNonNull(socketStarter, "La tarea de sockets no puede ser nula.");
        Objects.requireNonNull(apiStarter, "La tarea de API REST no puede ser nula.");
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("El timeout de bootstrap debe ser positivo.");
        }
        return new Task<>() {
            @Override
            protected Void call() throws Exception {
                updateMessage("Migrando base de datos…");
                updateProgress(0.25, 1.0);
                ejecutarMigracionConWatchdog(migratorTask, timeout);

                updateMessage("Iniciando servicios locales…");
                updateProgress(0.65, 1.0);
                try {
                    socketStarter.run();
                } catch (IOException | RuntimeException e) {
                    LOGGER.log(Level.WARNING, "No se pudo iniciar ServidorSockets en el arranque", e);
                }

                try {
                    apiStarter.run();
                } catch (IOException | RuntimeException e) {
                    LOGGER.log(Level.WARNING, "No se pudo iniciar ApiServer en el arranque", e);
                }

                updateMessage("Cargando interfaz de acceso…");
                updateProgress(1.0, 1.0);
                return null;
            }
        };
    }

    static void ejecutarMigracionConWatchdog(
            UiAsyncExecutor.ThrowingRunnable tarea, java.time.Duration timeout) throws Exception {
        Objects.requireNonNull(tarea, "La tarea de migración no puede ser nula.");
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("El timeout de bootstrap debe ser positivo.");
        }
        ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread worker = new Thread(runnable, "foodcore-bootstrap-watchdog");
            worker.setDaemon(true);
            return worker;
        });
        Future<Void> future = executor.submit(() -> {
            tarea.run();
            return null;
        });
        try {
            future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new IllegalStateException(
                    "Tiempo de espera agotado (" + timeout.toMillis() + " ms) durante la inicialización de base de datos.",
                    ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Error inesperado durante la inicialización de base de datos.", cause);
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw ex;
        } finally {
            executor.shutdownNow();
        }
    }

    private BootstrapSplash crearPantallaSplashBootstrap() {
        try {
            FXMLLoader loader = AppContainer.getDefault().createLoader(
                    getClass().getResource("/com/foodcore/view/SplashView.fxml"));
            Parent loaded = loader.load();
            SplashController ctrl = loader.getController();
            if (loaded instanceof StackPane root && ctrl != null) {
                return new BootstrapSplash(
                        root,
                        ctrl.getSpinnerBootstrap(),
                        ctrl.getLblEstadoBootstrap(),
                        ctrl.getProgressBarSplash());
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "No se pudo cargar SplashView.fxml; usando respaldo programático", e);
        }

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setId("spinnerBootstrap");
        spinner.setMaxSize(48.0, 48.0);
        spinner.setPrefSize(48.0, 48.0);

        ProgressBar progressBar = new ProgressBar(0.15);
        progressBar.setId("progressBarSplash");
        progressBar.setPrefWidth(340.0);
        progressBar.getStyleClass().add("splash-progress-bar");

        Label title = new Label("FoodCore ERP");
        title.getStyleClass().add("text-display");

        Label statusLabel = new Label("Migrando base de datos…");
        statusLabel.setId("lblEstadoBootstrap");
        statusLabel.getStyleClass().add("text-body-secondary");
        statusLabel.setWrapText(true);

        VBox card = new VBox(16.0, title, progressBar, spinner, statusLabel);
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(440.0);
        card.setMaxHeight(280.0);
        card.getStyleClass().addAll("card", "splash-card");
        card.setStyle("-fx-padding: 36 32;");

        StackPane root = new StackPane(card);
        root.setId("bootstrapSplashRoot");
        root.getStyleClass().add("login-canvas");
        return new BootstrapSplash(root, spinner, statusLabel, progressBar);
    }

    private void cargarVistaLoginInicial(Stage stage, BootstrapSplash splash) {
        try {
            FXMLLoader loader = AppContainer.getDefault().createLoader(
                    getClass().getResource("/com/foodcore/view/LoginView.fxml"));
            Parent root = loader.load();
            Scene scene = stage.getScene();
            if (scene == null) {
                scene = new Scene(root, 1080, 700);
                applyStylesheets(scene);
                stage.setScene(scene);
                stage.setMaximized(true);
            } else {
                applyStylesheets(scene);
                transicionarSplashALogin(scene, splash != null ? splash.root() : null, root,
                        () -> stage.setMaximized(true));
            }
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Error cargando vista inicial LoginView.fxml", e);
            splash.spinner().setVisible(false);
            splash.spinner().setManaged(false);
            splash.statusLabel().setText("Error cargando vista inicial: " + e.getMessage());
        }
    }

    /**
     * Ejecuta fade-out sobre el Splash y fade-in sobre la vista Login dentro de la escena activa (F2).
     */
    public static void transicionarSplashALogin(
            Scene scene, Parent splashRoot, Parent loginRoot, Runnable onComplete) {
        if (scene == null || loginRoot == null) {
            return;
        }
        if (splashRoot == null) {
            loginRoot.setOpacity(1.0);
            scene.setRoot(loginRoot);
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }
        FadeTransition fadeOut = new FadeTransition(Duration.millis(200), splashRoot);
        fadeOut.setFromValue(splashRoot.getOpacity());
        fadeOut.setToValue(0.0);
        fadeOut.setInterpolator(Interpolator.EASE_BOTH);
        fadeOut.setOnFinished(ev -> {
            loginRoot.setOpacity(0.0);
            scene.setRoot(loginRoot);
            FadeTransition fadeIn = new FadeTransition(Duration.millis(250), loginRoot);
            fadeIn.setFromValue(0.0);
            fadeIn.setToValue(1.0);
            fadeIn.setInterpolator(Interpolator.EASE_BOTH);
            if (onComplete != null) {
                fadeIn.setOnFinished(e2 -> onComplete.run());
            }
            fadeIn.play();
        });
        fadeOut.play();
    }

    private record BootstrapSplash(
            StackPane root, ProgressIndicator spinner, Label statusLabel, ProgressBar progressBar) {
    }

    /**
     * Carga la fuente Inter desde /fonts/ con fallback automático a Segoe UI (§12.3).
     */
    public static void cargarFuentesSistema() {
        String[] fontPaths = {
            "/fonts/Inter-Regular.ttf",
            "/fonts/Inter-SemiBold.ttf",
            "/fonts/Inter-Bold.ttf",
            "/fonts/JetBrainsMono-Regular.ttf"
        };
        for (String path : fontPaths) {
            try (InputStream is = App.class.getResourceAsStream(path)) {
                if (is != null) {
                    Font.loadFont(is, 15);
                }
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING, "No se pudo cargar fuente local " + path + "; usando respaldo CSS.", ex);
            }
        }
    }

    /**
     * Extiende PrimerLight cargando foodcore.css después del tema base (§12.1)
     * y opcionalmente dark-theme.css cuando el Modo Oscuro está habilitado (Sub-Fase D - D4).
     */
    public static void applyStylesheets(Scene scene) {
        if (scene == null) {
            return;
        }
        URL foodcoreCss = App.class.getResource("/css/foodcore.css");
        if (foodcoreCss != null) {
            String url = foodcoreCss.toExternalForm();
            if (!scene.getStylesheets().contains(url)) {
                scene.getStylesheets().add(url);
            }
        }
        aplicarModoOscuro(scene, darkModeActivo);
    }

    /**
     * Activa o desactiva {@code /css/dark-theme.css} sobre la escena indicada (D4).
     */
    public static void aplicarModoOscuro(Scene scene, boolean activo) {
        if (scene == null) {
            return;
        }
        URL darkCss = App.class.getResource("/css/dark-theme.css");
        if (darkCss == null) {
            return;
        }
        String darkUrl = darkCss.toExternalForm();
        actualizarStylesheetEnLista(scene.getStylesheets(), darkUrl, activo);
        if (scene.getRoot() != null) {
            actualizarDarkModeEnNodos(scene.getRoot(), darkUrl, activo, true);
        }
    }

    private static void actualizarStylesheetEnLista(
            javafx.collections.ObservableList<String> stylesheets, String darkUrl, boolean activo) {
        if (activo) {
            if (!stylesheets.contains(darkUrl)) {
                stylesheets.add(darkUrl);
            }
        } else {
            stylesheets.remove(darkUrl);
        }
    }

    private static void actualizarDarkModeEnNodos(
            Parent parent, String darkUrl, boolean activo, boolean esRaizEscena) {
        if (!parent.getStylesheets().isEmpty() || esRaizEscena) {
            actualizarStylesheetEnLista(parent.getStylesheets(), darkUrl, activo);
        }
        if (parent instanceof javafx.scene.control.ScrollPane sp && sp.getContent() instanceof Parent content) {
            actualizarDarkModeEnNodos(content, darkUrl, activo, false);
        }
        for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
            if (child instanceof Parent childParent) {
                actualizarDarkModeEnNodos(childParent, darkUrl, activo, false);
            }
        }
    }

    public static boolean isDarkModeActivo() {
        return darkModeActivo;
    }

    public static void setDarkModeActivo(boolean activo) {
        darkModeActivo = activo;
        guardarPreferenciaModoOscuro(activo);
    }

    private static boolean leerPreferenciaModoOscuro() {
        try {
            return Preferences.userNodeForPackage(App.class).getBoolean(PREF_KEY_DARK_MODE, false);
        } catch (SecurityException ex) {
            LOGGER.log(Level.FINE, "No se pudo leer preferencia de modo oscuro", ex);
            return false;
        }
    }

    private static void guardarPreferenciaModoOscuro(boolean activo) {
        try {
            Preferences.userNodeForPackage(App.class).putBoolean(PREF_KEY_DARK_MODE, activo);
        } catch (SecurityException ex) {
            LOGGER.log(Level.FINE, "No se pudo persistir preferencia de modo oscuro", ex);
        }
    }

    public static void setRoot(String fxml) throws IOException {
        FXMLLoader loader = AppContainer.getDefault().createLoader(
                App.class.getResource("/com/foodcore/view/" + fxml + ".fxml"));
        Parent root = loader.load();
        if (primaryStage != null && primaryStage.getScene() != null) {
            applyStylesheets(primaryStage.getScene());
            primaryStage.getScene().setRoot(root);
            primaryStage.setMinWidth(1280);
            primaryStage.setMinHeight(720);
            primaryStage.setMaximized(true);
        }
    }

    private static void setPrimaryStage(Stage stage) {
        primaryStage = stage;
    }

    public static Stage getPrimaryStage() {
        return primaryStage;
    }

    public static void registrarManejadorExcepcionesNoCapturadas() {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) ->
            LOGGER.log(
                Level.SEVERE,
                "Excepción no capturada en hilo " + (thread != null ? thread.getName() : "desconocido"),
                throwable
            )
        );
    }

    public static void registrarShutdownHookUnaVez() {
        if (SHUTDOWN_HOOK_REGISTRADO.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(
                new Thread(App::detenerServiciosAplicacion, "foodcore-app-shutdown")
            );
        }
    }

    /**
     * Detiene de forma ordenada e idempotente SyncWorker, el túnel externo, la API HTTP/HTTPS (8080/8443),
     * el servidor TCP KDS (9090), el pool asíncrono UI y el pool HikariCP al cerrar la aplicación.
     */
    public static void detenerServiciosAplicacion() {
        AppContainer.getDefault().close();
        try {
            ConexionBD.closePool();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Aviso al cerrar pool HikariCP durante el cierre", e);
        }
        try {
            EmbeddedDatabaseManager.getInstance().stop();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Aviso al detener MySQL embebido durante el cierre", e);
        }
        SingleInstanceLock.releaseGlobal();
    }

    @Override
    public void stop() throws Exception {
        detenerServiciosAplicacion();
        super.stop();
    }

    public static void main(String[] args) {
        registrarManejadorExcepcionesNoCapturadas();
        launch(args);
    }
}
