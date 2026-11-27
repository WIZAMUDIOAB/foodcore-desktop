package com.foodcore.dao;

import com.foodcore.model.dto.TurnoZResumenDTO;
import com.foodcore.model.dto.VentaSunatRowDTO;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * Acceso a datos contables consolidados para exportaciones PLE SUNAT y resumen mensual de cierres Z.
 */
public interface ExportacionContableDAO {

    List<VentaSunatRowDTO> listarVentasParaSunat(Connection conn, LocalDate inicio, LocalDate fin)
            throws SQLException;

    List<TurnoZResumenDTO> listarTurnosZCaja(Connection conn, LocalDate inicio, LocalDate fin)
            throws SQLException;

    List<VentaSunatRowDTO> listarVentasResumenPeriodo(Connection conn, LocalDate inicio, LocalDate fin)
            throws SQLException;
}
