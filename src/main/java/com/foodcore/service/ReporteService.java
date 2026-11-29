package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.FinanzasBiDAO;
import com.foodcore.dao.ReporteDAO;
import com.foodcore.dao.impl.AuditoriaDAOImpl;
import com.foodcore.dao.impl.FinanzasBiDAOImpl;
import com.foodcore.dao.impl.ReporteDAOImpl;
import com.foodcore.model.AlertaVencimiento;
import com.foodcore.model.ComparativaPeriodos;
import com.foodcore.model.FilaRentabilidad;
import com.foodcore.model.FilaVentasMozo;
import com.foodcore.model.ResumenDashboard;
import com.foodcore.model.ResumenKpi;
import com.foodcore.model.ResumenSeguridadHoy;
import com.foodcore.model.ResultadoReporteAvanzado;
import com.foodcore.model.ResultadoReporteAvanzado.RebanadaPie;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.RentabilidadProductoRawDTO;
import com.foodcore.model.dto.ReporteAvanzadoFilaRawDTO;
import com.foodcore.model.dto.VencimientoPersonalRawDTO;
import com.foodcore.model.dto.VentaMozoResumenDTO;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ReporteService {

    private static final Logger LOGGER = Logger.getLogger(ReporteService.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final BigDecimal CERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final BigDecimal MIN_SLICE = new BigDecimal("0.01");

    private final ReporteDAO reporteDAO;
    private final FinanzasBiDAO finanzasBiDao;
    private final AuditoriaDAO auditoriaDao;
    private final ConnectionSupplier connectionSupplier;

    public ReporteService() {
        this(new ReporteDAOImpl(), new FinanzasBiDAOImpl(), new AuditoriaDAOImpl(), ConexionBD::getConnection);
    }

    public ReporteService(ReporteDAO reporteDAO,
                          FinanzasBiDAO finanzasBiDao,
                          AuditoriaDAO auditoriaDao,
                          ConnectionSupplier connectionSupplier) {
        this.reporteDAO = Objects.requireNonNull(reporteDAO, "ReporteDAO requerido");
        this.finanzasBiDao = Objects.requireNonNull(finanzasBiDao, "FinanzasBiDAO requerido");
        this.auditoriaDao = Objects.requireNonNull(auditoriaDao, "AuditoriaDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    public Map<String, BigDecimal> getVentasUltimos7Dias() throws SQLException {
        return getVentasPeriodo(7);
    }

    public Map<String, BigDecimal> getVentasPeriodo(int dias) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return reporteDAO.obtenerVentasUltimosDias(conn, dias);
        }
    }

    public Map<String, Integer> getRankingPlatosBajaRotacion(int limite) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return reporteDAO.obtenerPlatosBajaRotacion(conn, limite);
        }
    }

    public Map<String, BigDecimal> getVentasPorMetodoPago(int dias) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return reporteDAO.obtenerVentasPorMetodoPago(conn, dias);
        }
    }

    public ResumenKpi getResumenKpi(int dias) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return reporteDAO.obtenerResumenKpi(conn, dias);
        }
    }

    /**
     * Construye el agregado completo del Dashboard Gerencial (KPIs del día, comparativas,
     * ventas por hora, ranking por mozo, rentabilidad por receta y alertas de vencimiento).
     *
     * @param fechaReferencia Fecha de corte America/Lima para las comparativas de período.
     * @return Resumen del dashboard; ante BD vacía o error retorna un resumen válido con ceros.
     */
    public ResumenDashboard consultarResumenDashboard(LocalDate fechaReferencia) {
        LocalDate hoy = fechaReferencia != null ? fechaReferencia : LocalDate.now(ZONA_LIMA);

        ComparativaPeriodos comparativa = new ComparativaPeriodos(
                hoy, CERO, CERO, BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP),
                CERO, CERO, BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP));
        BigDecimal ventasDia = CERO;
        int numTx = 0;
        BigDecimal ticketProm = CERO;
        String platoTop = "Sin ventas registradas";
        int platoTopCant = 0;
        Map<String, BigDecimal> ventasPorHora = new TreeMap<>();
        List<FilaVentasMozo> filasMozo = new ArrayList<>();
        List<FilaRentabilidad> filasRent = new ArrayList<>();
        List<AlertaVencimiento> alertasPersonal = new ArrayList<>();
        ResumenSeguridadHoy seguridadHoy = ResumenSeguridadHoy.normal();

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                comparativa = finanzasBiDao.obtenerComparativaPeriodos(conn, hoy);
                try {
                    seguridadHoy = auditoriaDao.obtenerResumenSeguridadHoy(conn);
                } catch (Exception exSec) {
                    LOGGER.log(Level.WARNING, "Aviso consultando alertas de seguridad en auditoria", exSec);
                }

                numTx = reporteDAO.contarTransaccionesCompletadas(conn);
                ticketProm = escalaMoneda(reporteDAO.obtenerTicketPromedioCompletadas(conn));
                ventasDia = comparativa.ventasHoy();

                DashboardTopPlatoDTO top = reporteDAO.obtenerPlatoTopGlobal(conn);
                if (top != null) {
                    platoTop = top.nombre();
                    platoTopCant = top.unidades();
                }

                Map<String, BigDecimal> horaMap = reporteDAO.obtenerVentasPorHoraGlobal(conn);
                if (horaMap != null) {
                    ventasPorHora = horaMap;
                }
                filasMozo = construirFilasVentasMozo(reporteDAO.listarVentasPorMozo(conn));
                filasRent = construirFilasRentabilidad(reporteDAO.listarRentabilidadProductos(conn));
                alertasPersonal = consultarAlertasVencimiento30Dias(conn, hoy);
            }
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Error consultando métricas del Dashboard gerencial", e);
        }

        return new ResumenDashboard(
                comparativa,
                seguridadHoy,
                ventasDia,
                numTx,
                ticketProm,
                platoTop,
                platoTopCant,
                ventasPorHora,
                filasMozo,
                filasRent,
                alertasPersonal
        );
    }

    /**
     * Consulta colaboradores activos cuyo contrato, carné de sanidad o documento venza en los
     * próximos 30 días, abriendo su propia conexión del pool HikariCP (v4.4.0 §4).
     *
     * @return Alertas de vencimiento ordenadas por cercanía; lista vacía si la BD falla.
     */
    public List<AlertaVencimiento> consultarAlertasVencimiento30Dias() {
        try (Connection conn = connectionSupplier.getConnection()) {
            return consultarAlertasVencimiento30Dias(conn, LocalDate.now(ZONA_LIMA));
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Sin conexión para consultar alertas de vencimiento", e);
            return List.of();
        }
    }

    List<AlertaVencimiento> consultarAlertasVencimiento30Dias(Connection conn) throws SQLException {
        return consultarAlertasVencimiento30Dias(conn, LocalDate.now(ZONA_LIMA));
    }

    private List<AlertaVencimiento> consultarAlertasVencimiento30Dias(Connection conn, LocalDate hoy)
            throws SQLException {
        if (conn == null) {
            return List.of();
        }
        Map<String, AlertaVencimiento> alertasPorClave = new LinkedHashMap<>();
        List<VencimientoPersonalRawDTO> registros = reporteDAO.listarVencimientosPersonal(conn);
        if (registros != null) {
            for (VencimientoPersonalRawDTO reg : registros) {
                registrarSiVenceEn30Dias(alertasPorClave, reg, hoy);
            }
        }
        List<AlertaVencimiento> resultado = new ArrayList<>(alertasPorClave.values());
        resultado.sort(Comparator.comparingLong(AlertaVencimiento::diasRestantes));
        return resultado;
    }

    private static void registrarSiVenceEn30Dias(
            Map<String, AlertaVencimiento> mapa, VencimientoPersonalRawDTO reg, LocalDate hoy) {
        if (reg == null || reg.fechaVencimiento() == null || reg.nombreColaborador() == null) {
            return;
        }
        long diasRestantes = ChronoUnit.DAYS.between(hoy, reg.fechaVencimiento());
        if (diasRestantes >= 0 && diasRestantes <= 30) {
            String key = reg.nombreColaborador().trim().toUpperCase(Locale.ROOT) + "|" + reg.nombreDocumento();
            mapa.putIfAbsent(key, new AlertaVencimiento(
                    reg.nombreColaborador().trim(),
                    reg.cargo(),
                    reg.nombreDocumento(),
                    reg.fechaVencimiento(),
                    diasRestantes));
        }
    }

    private static List<FilaVentasMozo> construirFilasVentasMozo(List<VentaMozoResumenDTO> resumenes) {
        List<FilaVentasMozo> filas = new ArrayList<>();
        if (resumenes == null) {
            return filas;
        }
        for (VentaMozoResumenDTO r : resumenes) {
            BigDecimal tot = escalaMoneda(r.totalVentas());
            BigDecimal prom = escalaMoneda(r.ticketPromedio());
            filas.add(new FilaVentasMozo(
                    r.username() + " (" + r.codigoRol() + ")",
                    "S/ " + tot,
                    String.valueOf(r.pedidos()),
                    "S/ " + prom));
        }
        return filas;
    }

    private static List<FilaRentabilidad> construirFilasRentabilidad(List<RentabilidadProductoRawDTO> datos) {
        List<FilaRentabilidad> filas = new ArrayList<>();
        if (datos == null) {
            return filas;
        }
        for (RentabilidadProductoRawDTO d : datos) {
            BigDecimal precio = escalaMoneda(d.precioVenta());
            BigDecimal costoRec = d.costoReceta();
            if (costoRec == null || costoRec.compareTo(BigDecimal.ZERO) <= 0) {
                BigDecimal est = d.costoEstimado();
                costoRec = (est != null && est.compareTo(BigDecimal.ZERO) > 0 && est.compareTo(precio) < 0)
                        ? est : precio.multiply(new BigDecimal("0.38"));
            }
            costoRec = costoRec.setScale(2, RoundingMode.HALF_UP);
            BigDecimal margen = precio.compareTo(BigDecimal.ZERO) > 0
                    ? precio.subtract(costoRec).multiply(CIEN).divide(precio, 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            filas.add(new FilaRentabilidad(
                    d.nombreProducto(),
                    "S/ " + costoRec,
                    "S/ " + precio,
                    margen + "%",
                    margen));
        }
        return filas;
    }

    /**
     * Ejecuta el análisis avanzado de una categoría de reporte (ventas por medio de pago,
     * mozo/operador, producto, compras por proveedor y rentabilidad real de carta).
     *
     * @param categoria Nombre de la categoría seleccionada.
     * @param ini       Fecha inicial del período (incluida).
     * @param fin       Fecha final del período (incluida).
     * @return Resultado con encabezados, filas de 5 columnas, rodajas y KPIs derivados.
     */
    public ResultadoReporteAvanzado consultarAnalisisAvanzado(String categoria, LocalDate ini, LocalDate fin) {
        String[] headers = resolverHeadersAvanzados(categoria);
        List<String[]> filas = new ArrayList<>();
        List<RebanadaPie> slices = new ArrayList<>();
        BigDecimal montoTotal = CERO;
        int cantidadTotal = 0;
        String topItem = "-";
        BigDecimal topValor = CERO;

        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                if ("Rentabilidad Carta".equals(categoria)
                        || (!"Ventas por Medio de Pago".equals(categoria)
                        && !"Ventas por Mozo / Operador".equals(categoria)
                        && !"Ventas por Producto".equals(categoria)
                        && !"Compras por Proveedor".equals(categoria))) {
                    List<ReporteAvanzadoFilaRawDTO> carta = reporteDAO.consultarRentabilidadCarta(conn);
                    if (carta != null) {
                        for (ReporteAvanzadoFilaRawDTO item : carta) {
                            BigDecimal pv = escalaMoneda(item.valorSecundario());
                            BigDecimal cr = escalaMoneda(item.valorPrincipal());
                            BigDecimal mgSoles = pv.subtract(cr).setScale(2, RoundingMode.HALF_UP).max(MIN_SLICE);
                            BigDecimal mgPct = calcularPorcentaje(mgSoles, pv);
                            filas.add(new String[]{
                                    item.nombre(),
                                    formatearSoles(pv),
                                    formatearSoles(cr),
                                    formatearSoles(mgSoles),
                                    String.format(Locale.US, "%.1f%%", mgPct)});
                            slices.add(new RebanadaPie(item.nombre(), mgSoles));
                            montoTotal = montoTotal.add(mgSoles).setScale(2, RoundingMode.HALF_UP);
                            cantidadTotal++;
                        }
                        topItem = "Margen Promedio";
                        topValor = cantidadTotal > 0
                                ? montoTotal.divide(BigDecimal.valueOf(cantidadTotal), 2, RoundingMode.HALF_UP)
                                : CERO;
                    }
                } else {
                    String sufijoQty = resolverSufijoCantidad(categoria);
                    List<ReporteAvanzadoFilaRawDTO> crudos = consultarDatosPorCategoria(conn, categoria, ini, fin);
                    for (ReporteAvanzadoFilaRawDTO row : crudos) {
                        BigDecimal tot = escalaMoneda(row.valorPrincipal());
                        montoTotal = montoTotal.add(tot).setScale(2, RoundingMode.HALF_UP);
                        cantidadTotal += row.cantidad();
                    }
                    for (ReporteAvanzadoFilaRawDTO row : crudos) {
                        BigDecimal sub = escalaMoneda(row.valorSecundario());
                        BigDecimal tot = escalaMoneda(row.valorPrincipal());
                        BigDecimal pct = calcularPorcentaje(tot, montoTotal);
                        filas.add(new String[]{
                                row.nombre(),
                                row.cantidad() + sufijoQty,
                                formatearSoles(sub),
                                formatearSoles(tot),
                                String.format(Locale.US, "%.1f%%", pct)});
                        slices.add(new RebanadaPie(
                                row.nombre() + " (" + String.format(Locale.US, "%.1f%%", pct) + ")",
                                tot.max(MIN_SLICE)));
                        if (tot.compareTo(topValor) > 0) {
                            topValor = tot;
                            topItem = row.nombre();
                        }
                    }
                }
            }
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error en reporte avanzado", ex);
        }

        if (slices.isEmpty() && Boolean.getBoolean("foodcore.demoFallback")) {
            filas.add(new String[]{"EFECTIVO", "12 ops", "S/ 457.63", "S/ 540.00", "45.0%"});
            filas.add(new String[]{"TARJETA", "8 ops", "S/ 322.03", "S/ 380.00", "31.7%"});
            filas.add(new String[]{"YAPE / PLIN", "6 ops", "S/ 237.29", "S/ 280.00", "23.3%"});
            slices.add(new RebanadaPie("EFECTIVO (45.0%)", new BigDecimal("540.00")));
            slices.add(new RebanadaPie("TARJETA (31.7%)", new BigDecimal("380.00")));
            slices.add(new RebanadaPie("YAPE / PLIN (23.3%)", new BigDecimal("280.00")));
            montoTotal = new BigDecimal("1200.00");
            cantidadTotal = 26;
            topItem = "EFECTIVO";
            topValor = new BigDecimal("540.00");
        }

        return new ResultadoReporteAvanzado(
                headers,
                filas,
                slices,
                montoTotal,
                cantidadTotal,
                topItem,
                topValor,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private List<ReporteAvanzadoFilaRawDTO> consultarDatosPorCategoria(
            Connection conn, String categoria, LocalDate ini, LocalDate fin) throws SQLException {
        List<ReporteAvanzadoFilaRawDTO> res = switch (categoria) {
            case "Ventas por Medio de Pago" -> reporteDAO.consultarVentasPorMedioPagoRango(conn, ini, fin);
            case "Ventas por Mozo / Operador" -> reporteDAO.consultarVentasPorMozoRango(conn, ini, fin);
            case "Ventas por Producto" -> reporteDAO.consultarVentasPorProductoRango(conn, ini, fin);
            case "Compras por Proveedor" -> reporteDAO.consultarComprasPorProveedorRango(conn, ini, fin);
            default -> List.of();
        };
        return res != null ? res : List.of();
    }

    private static String[] resolverHeadersAvanzados(String categoria) {
        if ("Ventas por Medio de Pago".equals(categoria)) {
            return new String[]{"Medio de Pago", "Comprobantes", "Subtotal S/", "Total Ventas S/", "Participación %"};
        }
        if ("Ventas por Mozo / Operador".equals(categoria)) {
            return new String[]{"Usuario / Mozo", "Comprobantes", "Subtotal S/", "Total Facturado S/", "Participación %"};
        }
        if ("Ventas por Producto".equals(categoria)) {
            return new String[]{"Producto Vendido", "Unidades", "Precio Prom.", "Total Vendido S/", "Participación %"};
        }
        if ("Compras por Proveedor".equals(categoria)) {
            return new String[]{"Proveedor / Razón Social", "Facturas", "Base Imponible", "Total Compras S/", "Participación %"};
        }
        return new String[]{"Platillo Carta", "Precio Venta", "Costo Receta", "Margen Bruto S/", "Margen %"};
    }

    private static String resolverSufijoCantidad(String categoria) {
        return switch (categoria) {
            case "Ventas por Mozo / Operador" -> " pedidos";
            case "Ventas por Producto" -> " und";
            case "Compras por Proveedor" -> " facturas";
            default -> " ops";
        };
    }

    private static BigDecimal escalaMoneda(BigDecimal valor) {
        return valor != null ? valor.setScale(2, RoundingMode.HALF_UP) : CERO;
    }

    private static String formatearSoles(BigDecimal valor) {
        return "S/ " + escalaMoneda(valor).toPlainString();
    }

    private static BigDecimal calcularPorcentaje(BigDecimal parcial, BigDecimal total) {
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return parcial.multiply(CIEN).divide(total, 1, RoundingMode.HALF_UP);
    }
}
