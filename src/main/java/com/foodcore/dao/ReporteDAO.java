package com.foodcore.dao;

import com.foodcore.model.ResumenKpi;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;
import com.foodcore.model.dto.RentabilidadProductoRawDTO;
import com.foodcore.model.dto.ReporteAvanzadoFilaRawDTO;
import com.foodcore.model.dto.VencimientoPersonalRawDTO;
import com.foodcore.model.dto.VentaMozoResumenDTO;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface ReporteDAO {
    Map<String, BigDecimal> obtenerVentasUltimosDias(Connection conn, int dias) throws SQLException;
    Map<String, Integer> obtenerPlatosBajaRotacion(Connection conn, int limite) throws SQLException;
    Map<String, BigDecimal> obtenerVentasPorMetodoPago(Connection conn, int dias) throws SQLException;
    ResumenKpi obtenerResumenKpi(Connection conn, int dias) throws SQLException;

    DashboardDiaKpiDTO obtenerKpisDia(Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo)
            throws SQLException;

    Map<String, BigDecimal> obtenerVentasPorHoraDia(Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo)
            throws SQLException;

    List<DashboardTopPlatoDTO> obtenerTopPlatosDia(Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo)
            throws SQLException;

    List<DashboardVentaRecienteDTO> obtenerVentasRecientesDia(
            Connection conn, LocalDateTime inicio, LocalDateTime finExclusivo) throws SQLException;

    int contarTransaccionesCompletadas(Connection conn) throws SQLException;

    BigDecimal obtenerTicketPromedioCompletadas(Connection conn) throws SQLException;

    DashboardTopPlatoDTO obtenerPlatoTopGlobal(Connection conn) throws SQLException;

    Map<String, BigDecimal> obtenerVentasPorHoraGlobal(Connection conn) throws SQLException;

    List<VentaMozoResumenDTO> listarVentasPorMozo(Connection conn) throws SQLException;

    List<RentabilidadProductoRawDTO> listarRentabilidadProductos(Connection conn) throws SQLException;

    List<VencimientoPersonalRawDTO> listarVencimientosPersonal(Connection conn) throws SQLException;

    List<ReporteAvanzadoFilaRawDTO> consultarVentasPorMedioPagoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException;

    List<ReporteAvanzadoFilaRawDTO> consultarVentasPorMozoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException;

    List<ReporteAvanzadoFilaRawDTO> consultarVentasPorProductoRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException;

    List<ReporteAvanzadoFilaRawDTO> consultarComprasPorProveedorRango(
            Connection conn, LocalDate ini, LocalDate fin) throws SQLException;

    List<ReporteAvanzadoFilaRawDTO> consultarRentabilidadCarta(Connection conn) throws SQLException;
}
