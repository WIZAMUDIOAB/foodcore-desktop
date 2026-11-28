package com.foodcore.service;

import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.dao.PromocionDAO;
import com.foodcore.dao.impl.PromocionDAOImpl;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Producto;
import com.foodcore.model.Promocion;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

public class PromocionService {

    private static final Logger LOGGER = Logger.getLogger(PromocionService.class.getName());
    private final PromocionDAO promocionDAO;
    private final ProductoDAO productoDAO;
    private final JdbcTransactionManager.ConnectionSupplier connectionSupplier;

    public PromocionService() {
        this(new PromocionDAOImpl(), new ProductoDAOImpl(), ConexionBD::getConnection);
    }

    public PromocionService(PromocionDAO promocionDAO) {
        this(promocionDAO, new ProductoDAOImpl(), ConexionBD::getConnection);
    }

    public PromocionService(PromocionDAO promocionDAO,
                            ProductoDAO productoDAO,
                            JdbcTransactionManager.ConnectionSupplier connectionSupplier) {
        this.promocionDAO = promocionDAO;
        this.productoDAO = Objects.requireNonNull(productoDAO, "productoDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "connectionSupplier requerido");
    }

    public List<Promocion> listarTodas() {
        try (Connection conn = connectionSupplier.getConnection()) {
            return promocionDAO.listarTodas(conn);
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Error al listar promociones: {0}", e.getMessage());
            return new ArrayList<>();
        }
    }

    public List<Promocion> listarActivas() {
        try (Connection conn = connectionSupplier.getConnection()) {
            return promocionDAO.listarActivas(conn);
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Error al listar promociones activas: {0}", e.getMessage());
            return new ArrayList<>();
        }
    }

    public int crearPromocion(Promocion promo) {
        validarReglaPromocion(promo);
        try (Connection conn = connectionSupplier.getConnection()) {
            return promocionDAO.crear(conn, promo);
        } catch (SQLException e) {
            throw new RuntimeException("Error al crear promocion: " + e.getMessage(), e);
        }
    }

    public boolean actualizarPromocion(Promocion promo) {
        validarReglaPromocion(promo);
        try (Connection conn = connectionSupplier.getConnection()) {
            return promocionDAO.actualizar(conn, promo);
        } catch (SQLException e) {
            throw new RuntimeException("Error al actualizar promocion: " + e.getMessage(), e);
        }
    }

    public boolean cambiarEstado(int idPromocion, boolean activo) {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (activo) {
                Optional<Promocion> existente = promocionDAO.buscarPorId(conn, idPromocion);
                if (existente.isPresent()) {
                    validarReglaPromocion(existente.get());
                }
            }
            return promocionDAO.cambiarEstado(conn, idPromocion, activo);
        } catch (SQLException e) {
            throw new RuntimeException("Error al cambiar estado de promocion: " + e.getMessage(), e);
        }
    }

    /**
     * Valida que la promoción no sea una regla muerta (ej. porcentaje/monto <= 0 o porcentaje > 100%).
     */
    public static void validarReglaPromocion(Promocion promo) {
        if (promo == null) {
            throw new IllegalArgumentException("La promoción no puede ser nula.");
        }
        if (promo.getNombre() == null || promo.getNombre().isBlank()) {
            throw new IllegalArgumentException("El nombre de la promoción es obligatorio.");
        }
        String tipo = promo.getTipoPromocion() != null ? promo.getTipoPromocion().trim() : "";
        if (tipo.isEmpty()) {
            throw new IllegalArgumentException("El tipo de promoción es obligatorio.");
        }
        BigDecimal valor = promo.getValorDescuento();
        if ("PORCENTAJE".equalsIgnoreCase(tipo)) {
            if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0
                    || valor.compareTo(new BigDecimal("100")) > 0) {
                throw new IllegalArgumentException(
                        "Para promociones de porcentaje, el valor del descuento debe ser mayor a 0% y hasta 100%.");
            }
        } else if ("MONTO_FIJO".equalsIgnoreCase(tipo)) {
            if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException(
                        "Para promociones de monto fijo, el valor del descuento debe ser mayor a S/ 0.00.");
            }
        }
        if (promo.getMontoMinimo() != null && promo.getMontoMinimo().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El monto mínimo de la promoción no puede ser negativo.");
        }
    }

    public Optional<Promocion> buscarPorCodigo(String codigo) {
        try (Connection conn = connectionSupplier.getConnection()) {
            return promocionDAO.buscarPorCodigo(conn, codigo);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error al buscar promoción por código: " + codigo, ex);
            throw new IllegalStateException("Error al buscar promoción por código: " + ex.getMessage(), ex);
        }
    }

    /**
     * Evalúa automáticamente las promociones activas para los ítems y subtotal dados.
     */
    public ResultadoEvaluacion evaluarPromociones(List<DetalleVenta> items, BigDecimal subtotalTotal) {
        return evaluarPromociones(items, subtotalTotal, LocalDate.now().getDayOfWeek(), LocalTime.now());
    }

    public ResultadoEvaluacion evaluarPromociones(List<DetalleVenta> items, BigDecimal subtotalTotal,
                                                 DayOfWeek diaActual, LocalTime horaActual) {
        List<Promocion> activas = listarActivas();
        BigDecimal descuentoTotal = BigDecimal.ZERO;
        List<String> aplicadas = new ArrayList<>();

        if (items == null || items.isEmpty() || subtotalTotal == null || subtotalTotal.compareTo(BigDecimal.ZERO) <= 0) {
            return new ResultadoEvaluacion(BigDecimal.ZERO, subtotalTotal != null ? subtotalTotal : BigDecimal.ZERO, aplicadas);
        }

        for (Promocion promo : activas) {
            if (!aplicaDiaYHora(promo, diaActual, horaActual)) {
                continue;
            }

            BigDecimal desc = BigDecimal.ZERO;

            if ("DOS_POR_UNO".equalsIgnoreCase(promo.getTipoPromocion())) {
                // 2x1: por cada 2 unidades del producto aplicable, se descuenta 1 unidad
                for (DetalleVenta d : items) {
                    if (promo.getIdProductoAplica() != null && promo.getIdProductoAplica() == d.getIdProducto()) {
                        int pares = d.getCantidad() / 2;
                        if (pares > 0) {
                            BigDecimal ahorroItem = d.getPrecioUnitario().multiply(BigDecimal.valueOf(pares));
                            desc = desc.add(ahorroItem);
                        }
                    }
                }
            } else if ("TRES_POR_DOS".equalsIgnoreCase(promo.getTipoPromocion())) {
                // 3x2: por cada 3 unidades, se descuenta 1 unidad
                for (DetalleVenta d : items) {
                    if (promo.getIdProductoAplica() != null && promo.getIdProductoAplica() == d.getIdProducto()) {
                        int trios = d.getCantidad() / 3;
                        if (trios > 0) {
                            BigDecimal ahorroItem = d.getPrecioUnitario().multiply(BigDecimal.valueOf(trios));
                            desc = desc.add(ahorroItem);
                        }
                    }
                }
            } else if ("PORCENTAJE".equalsIgnoreCase(promo.getTipoPromocion())) {
                if (promo.getValorDescuento() == null || promo.getValorDescuento().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal porcentaje = promo.getValorDescuento().divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                if ("PRODUCTO".equalsIgnoreCase(promo.getAplicaA()) && promo.getIdProductoAplica() != null) {
                    for (DetalleVenta d : items) {
                        if (promo.getIdProductoAplica() == d.getIdProducto()) {
                            desc = desc.add(d.getSubtotal().multiply(porcentaje));
                        }
                    }
                } else if ("TOTAL_ORDEN".equalsIgnoreCase(promo.getAplicaA())) {
                    if (promo.getMontoMinimo() == null || subtotalTotal.compareTo(promo.getMontoMinimo()) >= 0) {
                        desc = subtotalTotal.multiply(porcentaje);
                    }
                } else if ("CATEGORIA".equalsIgnoreCase(promo.getAplicaA())) {
                    java.util.Map<Integer, Integer> mapCat = obtenerMapaProductoCategoria();
                    for (DetalleVenta d : items) {
                        Integer idCatProd = mapCat.get(d.getIdProducto());
                        if (idCatProd != null && promo.getIdCategoriaAplica() != null && idCatProd.equals(promo.getIdCategoriaAplica())) {
                            desc = desc.add(d.getSubtotal().multiply(porcentaje));
                        }
                    }
                }
            } else if ("MONTO_FIJO".equalsIgnoreCase(promo.getTipoPromocion())) {
                if (promo.getValorDescuento() != null && promo.getValorDescuento().compareTo(BigDecimal.ZERO) > 0
                        && (promo.getMontoMinimo() == null || subtotalTotal.compareTo(promo.getMontoMinimo()) >= 0)) {
                    desc = promo.getValorDescuento();
                }
            }

            if (desc.compareTo(BigDecimal.ZERO) > 0) {
                desc = desc.setScale(2, RoundingMode.HALF_UP);
                descuentoTotal = descuentoTotal.add(desc);
                aplicadas.add(promo.getNombre() + " (-S/ " + desc + ")");
            }
        }

        // El descuento no puede exceder el subtotal
        if (descuentoTotal.compareTo(subtotalTotal) > 0) {
            descuentoTotal = subtotalTotal;
        }

        BigDecimal totalFinal = subtotalTotal.subtract(descuentoTotal).setScale(2, RoundingMode.HALF_UP);
        return new ResultadoEvaluacion(descuentoTotal.setScale(2, RoundingMode.HALF_UP), totalFinal, aplicadas);
    }

    boolean aplicaDiaYHora(Promocion p, DayOfWeek dia, LocalTime hora) {
        if (p == null || dia == null || hora == null) {
            return false;
        }
        LocalTime inicio = p.getHoraInicio();
        LocalTime fin = p.getHoraFin();
        DayOfWeek diaEfectivo = dia;

        if (inicio != null && fin != null && fin.isBefore(inicio)) {
            // Ventana nocturna que cruza medianoche (ej. 22:00 a 02:00)
            boolean enTramoNocturno = !hora.isBefore(inicio);
            boolean enTramoMadrugada = !hora.isAfter(fin);
            if (!enTramoNocturno && !enTramoMadrugada) {
                return false;
            }
            if (enTramoMadrugada) {
                diaEfectivo = dia.minus(1);
            }
        } else {
            if (inicio != null && hora.isBefore(inicio)) {
                return false;
            }
            if (fin != null && hora.isAfter(fin)) {
                return false;
            }
        }

        if (p.getDiasSemana() != null && !p.getDiasSemana().isBlank()) {
            String diaAbrev = traducirDia(diaEfectivo);
            if (!p.getDiasSemana().toUpperCase(java.util.Locale.ROOT).contains(diaAbrev)) {
                return false;
            }
        }
        return true;
    }

    private String traducirDia(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "LUN";
            case TUESDAY -> "MAR";
            case WEDNESDAY -> "MIE";
            case THURSDAY -> "JUE";
            case FRIDAY -> "VIE";
            case SATURDAY -> "SAB";
            case SUNDAY -> "DOM";
        };
    }

    public static class ResultadoEvaluacion {
        private final BigDecimal descuentoTotal;
        private final BigDecimal totalFinal;
        private final List<String> promocionesAplicadas;

        public ResultadoEvaluacion(BigDecimal descuentoTotal, BigDecimal totalFinal, List<String> promocionesAplicadas) {
            this.descuentoTotal = descuentoTotal;
            this.totalFinal = totalFinal;
            this.promocionesAplicadas = promocionesAplicadas != null ? List.copyOf(promocionesAplicadas) : List.of();
        }

        public BigDecimal getDescuentoTotal() {
            return descuentoTotal;
        }

        public BigDecimal getTotalFinal() {
            return totalFinal;
        }

        public List<String> getPromocionesAplicadas() {
            return promocionesAplicadas;
        }

        public boolean tieneDescuento() {
            return descuentoTotal.compareTo(BigDecimal.ZERO) > 0;
        }

        public String getResumenDetallado() {
            if (!tieneDescuento()) {
                return "Sin promociones aplicadas";
            }
            return String.join(" | ", promocionesAplicadas);
        }
    }

    private Map<Integer, Integer> obtenerMapaProductoCategoria() {
        Map<Integer, Integer> map = new HashMap<>();
        if (Boolean.getBoolean("foodcore.demoFallback")) {
            map.put(1, 1);
            map.put(2, 2);
            map.put(3, 3);
        }
        try (Connection conn = connectionSupplier.getConnection()) {
            for (Producto p : productoDAO.listarTodos(conn)) {
                map.put(p.getIdProducto(), p.getIdCategoria());
            }
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error cargando mapa producto-categoría para promociones", ex);
            if (!Boolean.getBoolean("foodcore.demoFallback")) {
                throw new IllegalStateException("Error cargando categorías de productos: " + ex.getMessage(), ex);
            }
        }
        return map;
    }

}
