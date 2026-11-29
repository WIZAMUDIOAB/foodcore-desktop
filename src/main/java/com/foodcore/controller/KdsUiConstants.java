package com.foodcore.controller;

/**
 * Constantes visuales compartidas del módulo KDS extraídas para eliminar ciclos
 * entre {@code KitchenDisplayController} y {@code ComandaCardController} (PR-21).
 */
public final class KdsUiConstants {

    public static final String TIMER_FONT_FAMILY = "JetBrains Mono";
    public static final double TIMER_FONT_SIZE = 28.0;

    private KdsUiConstants() {
    }
}
