package com.foodcore.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Resolución confinada de imágenes de platillos bajo {@code uploads/platillos}.
 */
public final class ImagenPlatilloResolver {

    public static final Path DIRECTORIO_UPLOADS = FoodCorePaths.uploadsPlatillosDir();
    private static final String PREFIJO_RELATIVO = "uploads/platillos/";

    private ImagenPlatilloResolver() {
    }

    /**
     * Resuelve de forma segura una imagen relativa dentro del directorio indicado,
     * rechazando path traversal ({@code ..}), symlinks externos o extensiones no permitidas.
     */
    public static Path resolverImagenSegura(Path baseDir, String imagenUrl) {
        if (baseDir == null || imagenUrl == null || imagenUrl.isBlank()) {
            return null;
        }
        String limpio = imagenUrl.trim().replace('\\', '/');
        if (limpio.startsWith("/")) {
            limpio = limpio.substring(1);
        }
        String nombreArchivo;
        if (limpio.startsWith(PREFIJO_RELATIVO)) {
            nombreArchivo = limpio.substring(PREFIJO_RELATIVO.length());
        } else if (!limpio.contains("/")) {
            nombreArchivo = limpio;
        } else {
            return null;
        }
        if (nombreArchivo.contains("..")
                || !nombreArchivo.matches("^[A-Za-z0-9._-]+\\.(?i)(png|jpg|jpeg|webp)$")) {
            return null;
        }
        try {
            Path baseNormalizada = baseDir.toAbsolutePath().normalize();
            if (!Files.isDirectory(baseNormalizada)) {
                return null;
            }
            Path baseReal = baseNormalizada.toRealPath();
            try (Stream<Path> entradas = Files.list(baseReal)) {
                Optional<Path> match = entradas
                        .filter(p -> p.getFileName() != null && p.getFileName().toString().equals(nombreArchivo))
                        .filter(Files::isRegularFile)
                        .findFirst();
                if (match.isEmpty()) {
                    return null;
                }
                Path candidatoReal = match.get().toRealPath();
                return candidatoReal.startsWith(baseReal) ? candidatoReal : null;
            }
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * Resuelve una imagen dentro del directorio canónico activo de uploads.
     */
    public static Path resolverImagenPlatilloSegura(String imagenUrl) {
        Path actual = FoodCorePaths.uploadsPlatillosDir();
        Path resolved = resolverImagenSegura(actual, imagenUrl);
        if (resolved != null) {
            return resolved;
        }
        return !actual.equals(DIRECTORIO_UPLOADS)
                ? resolverImagenSegura(DIRECTORIO_UPLOADS, imagenUrl)
                : null;
    }
}
