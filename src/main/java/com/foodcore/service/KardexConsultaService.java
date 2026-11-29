package com.foodcore.service;

import com.foodcore.dao.KardexDAO;
import com.foodcore.dao.impl.KardexDAOImpl;
import com.foodcore.model.dto.KardexMovimientoVistaDTO;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.UnidadMedidaFormatter;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Servicio de consulta del Kárdex de insumos según UI-REDESIGN-SPEC-FOODCORE-v1.1 (§10)
 * y SPEC-FOODCORE-v1.2 (§1.1): delega el acceso JDBC en {@link KardexDAO}, aplica formateo
 * con {@link UnidadMedidaFormatter} y acota los datos demo al modo {@code foodcore.demoFallback}.
 */
public class KardexConsultaService {

    private static final Logger LOGGER = Logger.getLogger(KardexConsultaService.class.getName());
    private static final int LIMITE_CONSULTA_KARDEX = 5000;
    private static final DateTimeFormatter FMT_FECHA_KARDEX = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final KardexDAO kardexDAO;
    private final ConnectionSupplier connectionSupplier;

    /**
     * Fila plana del Kárdex para la vista: fecha, tipo, insumo, cantidad con unidad,
     * saldo posterior con unidad y usuario que registró el movimiento.
     */
    public record FilaKardexData(String fecha, String tipo, String insumo, String cantidad, String saldo, String usuario) {
    }

    public record KardexCargaData(List<String> insumos, List<FilaKardexData> filas) {
        public KardexCargaData {
            insumos = insumos != null ? List.copyOf(insumos) : List.of();
            filas = filas != null ? List.copyOf(filas) : List.of();
        }
    }

    public KardexConsultaService() {
        this(new KardexDAOImpl(), ConexionBD::getConnection);
    }

    public KardexConsultaService(KardexDAO kardexDAO, ConnectionSupplier connectionSupplier) {
        this.kardexDAO = Objects.requireNonNull(kardexDAO, "KardexDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    /**
     * Consulta los movimientos del Kárdex junto con el listado de nombres de insumos.
     */
    public KardexCargaData consultarMovimientosKardex() {
        List<String> listaInsumos = new ArrayList<>();
        listaInsumos.add("Todos los insumos");
        List<FilaKardexData> filas = new ArrayList<>();

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("Sin conexión activa al consultar Kárdex.");
            }
            listaInsumos.addAll(kardexDAO.listarNombresInsumos(conn));
            for (KardexMovimientoVistaDTO dto : kardexDAO.listarMovimientosRecientes(conn, LIMITE_CONSULTA_KARDEX)) {
                String fecha = dto.fechaHora() != null ? FMT_FECHA_KARDEX.format(dto.fechaHora()) : "";
                String tipo = resolverEtiquetaTipo(dto.tipoMovimiento(), dto.referenciaTipo());
                String cant = UnidadMedidaFormatter.formatear(dto.cantidad(), dto.unidadMedida(), true);
                String saldo = UnidadMedidaFormatter.formatear(dto.saldoPosterior(), dto.unidadMedida(), false);
                filas.add(new FilaKardexData(fecha, tipo, dto.insumoNombre(), cant, saldo, dto.usuario()));
            }
        } catch (SQLException | RuntimeException e) {
            if (!Boolean.getBoolean("foodcore.demoFallback")) {
                LOGGER.log(Level.WARNING, "Error consultando movimientos del Kárdex", e);
                throw new IllegalStateException("No se pudieron consultar los movimientos del Kárdex: " + e.getMessage(), e);
            }
            LOGGER.log(Level.FINE, "Cargando datos semilla de Kardex (foodcore.demoFallback=true)", e);
        }

        if (filas.isEmpty() && Boolean.getBoolean("foodcore.demoFallback")) {
            agregarDatosDemo(listaInsumos, filas);
        }
        return new KardexCargaData(listaInsumos, filas);
    }

    private static void agregarDatosDemo(List<String> listaInsumos, List<FilaKardexData> filas) {
        filas.add(new FilaKardexData("2026-11-04 18:10", "ENTRADA_COMPRA", "Carne de Res Angus 150g",
                UnidadMedidaFormatter.formatear(new BigDecimal("50.0000"), "UNIDAD", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("120.0000"), "UNIDAD", false),
                "admin · Almacén"));
        filas.add(new FilaKardexData("2026-11-04 18:42", "SALIDA_VENTA", "Carne de Res Angus 150g",
                UnidadMedidaFormatter.formatear(new BigDecimal("-4.0000"), "UNIDAD", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("116.0000"), "UNIDAD", false),
                "cajero · POS-01"));
        filas.add(new FilaKardexData("2026-11-04 19:05", "SALIDA_VENTA", "Papa Amarilla Bastón",
                UnidadMedidaFormatter.formatear(new BigDecimal("-1.8000"), "KG", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("38.2000"), "KG", false),
                "cajero · POS-01"));
        filas.add(new FilaKardexData("2026-11-04 19:18", "AJUSTE_INV", "Queso Cheddar Laminado",
                UnidadMedidaFormatter.formatear(new BigDecimal("10.0000"), "UNIDAD", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("85.0000"), "UNIDAD", false),
                "admin · Auditoría"));
        filas.add(new FilaKardexData("2026-11-04 19:35", "MERMA", "Pan Brioche Artesanal",
                UnidadMedidaFormatter.formatear(new BigDecimal("-2.0000"), "UNIDAD", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("64.0000"), "UNIDAD", false),
                "cocinero · KDS"));
        filas.add(new FilaKardexData("2026-11-04 19:50", "SALIDA_VENTA", "Alitas de Pollo Frescas",
                UnidadMedidaFormatter.formatear(new BigDecimal("-6.0000"), "UNIDAD", true),
                UnidadMedidaFormatter.formatear(new BigDecimal("94.0000"), "UNIDAD", false),
                "cajero · POS-01"));
        if (listaInsumos.size() == 1) {
            listaInsumos.add("Carne de Res Angus 150g");
            listaInsumos.add("Papa Amarilla Bastón");
            listaInsumos.add("Queso Cheddar Laminado");
            listaInsumos.add("Pan Brioche Artesanal");
            listaInsumos.add("Alitas de Pollo Frescas");
        }
    }

    private String resolverEtiquetaTipo(String tipoRaw, String refTipo) {
        if (tipoRaw == null) {
            return "MOVIMIENTO";
        }
        if ("SALIDA".equalsIgnoreCase(tipoRaw) && "VENTA".equalsIgnoreCase(refTipo)) {
            return "SALIDA_VENTA";
        }
        if ("ENTRADA".equalsIgnoreCase(tipoRaw) && "COMPRA".equalsIgnoreCase(refTipo)) {
            return "ENTRADA_COMPRA";
        }
        return tipoRaw;
    }
}
