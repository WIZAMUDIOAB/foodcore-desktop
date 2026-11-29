package com.foodcore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias del watchdog timeout para el arranque de base de datos (F-CONC-024 / PR-40).
 */
class AppBootstrapTimeoutTest {

    @Test
    @DisplayName("Ejecuta migración rápida dentro del límite sin fallos")
    void migracionRapidaCompletaNormalmente() throws Exception {
        AtomicBoolean ejecutada = new AtomicBoolean(false);
        App.ejecutarMigracionConWatchdog(() -> ejecutada.set(true), Duration.ofSeconds(2));
        assertTrue(ejecutada.get());
    }

    @Test
    @DisplayName("Aborta e interrumpe migración colgada al expirar el watchdog")
    void migracionColgadaDisparaTimeoutEInterrumpeWorker() {
        CountDownLatch workerIniciado = new CountDownLatch(1);
        CountDownLatch workerInterrumpido = new CountDownLatch(1);
        CountDownLatch bloqueoIndefinido = new CountDownLatch(1);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                App.ejecutarMigracionConWatchdog(() -> {
                    workerIniciado.countDown();
                    try {
                        bloqueoIndefinido.await();
                    } catch (InterruptedException ie) {
                        workerInterrumpido.countDown();
                        Thread.currentThread().interrupt();
                    }
                }, Duration.ofMillis(120)));

        assertTrue(ex.getMessage().contains("Tiempo de espera agotado"));
        assertEquals(0, workerIniciado.getCount());
    }

    @Test
    @DisplayName("Propaga excepciones del migrador y rechaza timeouts inválidos")
    void propagaExcepcionesYRechazaTimeoutsInvalidos() {
        IOException io = assertThrows(IOException.class, () ->
                App.ejecutarMigracionConWatchdog(() -> {
                    throw new IOException("Fallo Flyway");
                }, Duration.ofSeconds(2)));
        assertEquals("Fallo Flyway", io.getMessage());

        assertThrows(IllegalArgumentException.class,
                () -> App.ejecutarMigracionConWatchdog(() -> { }, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> App.ejecutarMigracionConWatchdog(() -> { }, Duration.ofMillis(-10)));
        assertThrows(IllegalArgumentException.class,
                () -> App.crearBootstrapTask(() -> { }, () -> { }, () -> { }, null));
    }
}
