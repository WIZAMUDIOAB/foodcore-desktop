package com.foodcore.dao;

import com.foodcore.model.ResumenKpi;
import com.foodcore.model.dto.DashboardDiaKpiDTO;
import com.foodcore.model.dto.DashboardTopPlatoDTO;
import com.foodcore.model.dto.DashboardVentaRecienteDTO;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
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
}
