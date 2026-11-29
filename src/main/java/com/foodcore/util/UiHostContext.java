package com.foodcore.util;

import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Contexto desacoplado del host JavaFX para que controladores y utilidades UI
 * accedan a {@link Stage}, estilos CSS, modo oscuro y navegación raíz sin importar {@code com.foodcore.App}.
 */
public final class UiHostContext {

    @FunctionalInterface
    public interface RootNavigator {
        void navigate(String fxml) throws IOException;
    }

    private static volatile boolean fallbackDarkMode = false;
    private static volatile Supplier<Stage> primaryStageSupplier = () -> null;
    private static volatile BooleanSupplier darkModeSupplier = () -> fallbackDarkMode;
    private static volatile Consumer<Boolean> darkModeUpdater = activo -> fallbackDarkMode = activo;
    private static volatile Consumer<Scene> stylesheetApplier = UiHostContext::aplicarEstilosPorDefecto;
    private static volatile BiConsumer<Scene, Boolean> darkModeSceneApplier = (scene, activo) -> { };
    private static volatile RootNavigator rootNavigator = fxml -> { };

    private UiHostContext() {
    }

    public static void register(
            Supplier<Stage> stageSupplier,
            BooleanSupplier darkSupplier,
            Consumer<Boolean> darkUpdater,
            Consumer<Scene> cssApplier,
            BiConsumer<Scene, Boolean> darkSceneApplier,
            RootNavigator navigator) {
        primaryStageSupplier = Objects.requireNonNull(stageSupplier, "stageSupplier requerido");
        darkModeSupplier = Objects.requireNonNull(darkSupplier, "darkSupplier requerido");
        darkModeUpdater = Objects.requireNonNull(darkUpdater, "darkUpdater requerido");
        stylesheetApplier = Objects.requireNonNull(cssApplier, "cssApplier requerido");
        darkModeSceneApplier = Objects.requireNonNull(darkSceneApplier, "darkSceneApplier requerido");
        rootNavigator = Objects.requireNonNull(navigator, "navigator requerido");
    }

    public static Stage getPrimaryStage() {
        return primaryStageSupplier.get();
    }

    public static boolean isDarkModeActivo() {
        return darkModeSupplier.getAsBoolean();
    }

    public static void setDarkModeActivo(boolean activo) {
        darkModeUpdater.accept(activo);
    }

    public static void applyStylesheets(Scene scene) {
        stylesheetApplier.accept(scene);
    }

    public static void aplicarModoOscuro(Scene scene, boolean activo) {
        darkModeSceneApplier.accept(scene, activo);
    }

    public static void setRoot(String fxml) throws IOException {
        rootNavigator.navigate(fxml);
    }

    private static void aplicarEstilosPorDefecto(Scene scene) {
        if (scene == null) {
            return;
        }
        URL foodcoreCss = UiHostContext.class.getResource("/css/foodcore.css");
        if (foodcoreCss != null) {
            String url = foodcoreCss.toExternalForm();
            if (!scene.getStylesheets().contains(url)) {
                scene.getStylesheets().add(url);
            }
        }
    }
}
