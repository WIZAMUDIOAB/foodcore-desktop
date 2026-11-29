package com.foodcore.dao.impl;

import com.foodcore.dao.ClienteDAO;
import com.foodcore.model.Cliente;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ClienteDAOImpl implements ClienteDAO {

    @Override
    public List<Cliente> listarTodos(Connection conn) throws SQLException {
        String sql = "SELECT c.*, "
                + "COALESCE(SUM(CASE WHEN cxc.estado <> 'COBRADA' THEN (cxc.monto_total - cxc.monto_cobrado) ELSE 0 END), 0) AS saldo_deudor, "
                + "COUNT(CASE WHEN cxc.estado <> 'COBRADA' THEN 1 END) AS comprobantes_pendientes "
                + "FROM cliente c "
                + "LEFT JOIN cuenta_por_cobrar cxc ON c.id_cliente = cxc.id_cliente "
                + "GROUP BY c.id_cliente "
                + "ORDER BY c.razon_social ASC";

        List<Cliente> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(mapearCliente(rs));
            }
        }
        return lista;
    }

    @Override
    public List<Cliente> listarActivos(Connection conn) throws SQLException {
        String sql = "SELECT c.*, "
                + "COALESCE(SUM(CASE WHEN cxc.estado <> 'COBRADA' THEN (cxc.monto_total - cxc.monto_cobrado) ELSE 0 END), 0) AS saldo_deudor, "
                + "COUNT(CASE WHEN cxc.estado <> 'COBRADA' THEN 1 END) AS comprobantes_pendientes "
                + "FROM cliente c "
                + "LEFT JOIN cuenta_por_cobrar cxc ON c.id_cliente = cxc.id_cliente "
                + "WHERE c.activo = 1 "
                + "GROUP BY c.id_cliente "
                + "ORDER BY c.razon_social ASC";

        List<Cliente> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(mapearCliente(rs));
            }
        }
        return lista;
    }

    @Override
    public List<Cliente> listarPorTipo(Connection conn, String tipoCliente) throws SQLException {
        String sql = "SELECT c.*, "
                + "COALESCE(SUM(CASE WHEN cxc.estado <> 'COBRADA' THEN (cxc.monto_total - cxc.monto_cobrado) ELSE 0 END), 0) AS saldo_deudor, "
                + "COUNT(CASE WHEN cxc.estado <> 'COBRADA' THEN 1 END) AS comprobantes_pendientes "
                + "FROM cliente c "
                + "LEFT JOIN cuenta_por_cobrar cxc ON c.id_cliente = cxc.id_cliente "
                + "WHERE UPPER(c.tipo_cliente) = UPPER(?) "
                + "GROUP BY c.id_cliente "
                + "ORDER BY c.razon_social ASC";

        List<Cliente> lista = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tipoCliente != null ? tipoCliente : "CORPORATIVO");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(mapearCliente(rs));
                }
            }
        }
        return lista;
    }

    @Override
    public Optional<Cliente> buscarPorId(Connection conn, int idCliente) throws SQLException {
        String sql = "SELECT c.*, "
                + "COALESCE(SUM(CASE WHEN cxc.estado <> 'COBRADA' THEN (cxc.monto_total - cxc.monto_cobrado) ELSE 0 END), 0) AS saldo_deudor, "
                + "COUNT(CASE WHEN cxc.estado <> 'COBRADA' THEN 1 END) AS comprobantes_pendientes "
                + "FROM cliente c "
                + "LEFT JOIN cuenta_por_cobrar cxc ON c.id_cliente = cxc.id_cliente "
                + "WHERE c.id_cliente = ? "
                + "GROUP BY c.id_cliente";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearCliente(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Cliente> buscarPorDocumento(Connection conn, String numeroDocumento) throws SQLException {
        String sql = "SELECT c.*, 0 AS saldo_deudor, 0 AS comprobantes_pendientes FROM cliente c WHERE c.numero_documento = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, numeroDocumento);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearCliente(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Cliente> buscarPorDniOTelefono(Connection conn, String criterio) throws SQLException {
        if (criterio == null || criterio.isBlank()) {
            return Optional.empty();
        }
        String clean = criterio.trim();
        String sql = "SELECT c.*, 0 AS saldo_deudor, 0 AS comprobantes_pendientes "
                + "FROM cliente c "
                + "WHERE c.activo = 1 AND (c.numero_documento = ? OR c.telefono = ?) "
                + "ORDER BY CASE WHEN c.tipo_cliente = 'MINORISTA' THEN 0 ELSE 1 END, c.id_cliente ASC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, clean);
            ps.setString(2, clean);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapearCliente(rs));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public int insertar(Connection conn, Cliente cliente) throws SQLException {
        String sql = "INSERT INTO cliente (tipo_documento, numero_documento, tipo_cliente, nombre_razon_social, razon_social, contacto, telefono, email, "
                + "limite_credito, dias_credito, puntos_fidelidad, puntos_acumulados, fecha_nacimiento, estado, activo) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int puntos = cliente.getPuntosAcumulados();
            ps.setString(1, cliente.getTipoDocumento());
            ps.setString(2, cliente.getNumeroDocumento());
            ps.setString(3, cliente.getTipoCliente());
            ps.setString(4, cliente.getRazonSocial());
            ps.setString(5, cliente.getRazonSocial());
            ps.setString(6, cliente.getContacto());
            ps.setString(7, cliente.getTelefono());
            ps.setString(8, cliente.getEmail());
            ps.setBigDecimal(9, normalizarMoneda(cliente.getLimiteCredito()));
            ps.setInt(10, cliente.getDiasCredito());
            ps.setInt(11, puntos);
            ps.setInt(12, puntos);
            if (cliente.getFechaNacimiento() != null) {
                ps.setDate(13, java.sql.Date.valueOf(cliente.getFechaNacimiento()));
            } else {
                ps.setNull(13, java.sql.Types.DATE);
            }
            ps.setString(14, cliente.getEstado());
            ps.setBoolean(15, cliente.isActivo());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    cliente.setIdCliente(rs.getInt(1));
                    return cliente.getIdCliente();
                }
            }
        }
        return 0;
    }

    @Override
    public boolean actualizar(Connection conn, Cliente cliente) throws SQLException {
        // Nunca sobrescribir puntos_fidelidad/puntos_acumulados desde edición de perfil para evitar lost updates concurrentes.
        String sql = "UPDATE cliente SET tipo_documento = ?, numero_documento = ?, tipo_cliente = ?, nombre_razon_social = ?, razon_social = ?, contacto = ?, "
                + "telefono = ?, email = ?, limite_credito = ?, dias_credito = ?, fecha_nacimiento = ?, estado = ?, activo = ? "
                + "WHERE id_cliente = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cliente.getTipoDocumento());
            ps.setString(2, cliente.getNumeroDocumento());
            ps.setString(3, cliente.getTipoCliente());
            ps.setString(4, cliente.getRazonSocial());
            ps.setString(5, cliente.getRazonSocial());
            ps.setString(6, cliente.getContacto());
            ps.setString(7, cliente.getTelefono());
            ps.setString(8, cliente.getEmail());
            ps.setBigDecimal(9, normalizarMoneda(cliente.getLimiteCredito()));
            ps.setInt(10, cliente.getDiasCredito());
            if (cliente.getFechaNacimiento() != null) {
                ps.setDate(11, java.sql.Date.valueOf(cliente.getFechaNacimiento()));
            } else {
                ps.setNull(11, java.sql.Types.DATE);
            }
            ps.setString(12, cliente.getEstado());
            ps.setBoolean(13, cliente.isActivo());
            ps.setInt(14, cliente.getIdCliente());
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public boolean cambiarEstado(Connection conn, int idCliente, boolean activo) throws SQLException {
        String sql = "UPDATE cliente SET activo = ?, estado = ? WHERE id_cliente = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, activo);
            ps.setString(2, activo ? "ACTIVO" : "INACTIVO");
            ps.setInt(3, idCliente);
            return ps.executeUpdate() > 0;
        }
    }

    @Override
    public boolean bloquearPorIdParaActualizar(Connection conn, int idCliente) throws SQLException {
        String sql = "SELECT id_cliente FROM cliente WHERE id_cliente = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    @Override
    public Optional<Cliente> bloquearClienteCreditoParaActualizar(Connection conn, int idCliente)
            throws SQLException {
        String sql = "SELECT limite_credito, dias_credito, activo FROM cliente WHERE id_cliente = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Cliente c = new Cliente();
                c.setIdCliente(idCliente);
                c.setActivo(rs.getBoolean("activo"));
                BigDecimal limite = rs.getBigDecimal("limite_credito");
                c.setLimiteCredito(limite != null ? limite : BigDecimal.ZERO);
                c.setDiasCredito(rs.getInt("dias_credito"));
                return Optional.of(c);
            }
        }
    }

    private Cliente mapearCliente(ResultSet rs) throws SQLException {
        Cliente c = new Cliente();
        c.setIdCliente(rs.getInt("id_cliente"));
        c.setTipoDocumento(rs.getString("tipo_documento"));
        c.setTipoCliente(ResultSetColumnHelper.hasColumn(rs, "tipo_cliente")
                ? rs.getString("tipo_cliente")
                : ("DNI".equalsIgnoreCase(c.getTipoDocumento()) ? "MINORISTA" : "CORPORATIVO"));
        c.setNumeroDocumento(rs.getString("numero_documento"));
        c.setRazonSocial(rs.getString("razon_social"));
        c.setContacto(rs.getString("contacto"));
        c.setTelefono(rs.getString("telefono"));
        c.setEmail(rs.getString("email"));
        c.setLimiteCredito(leerMoneda(rs, "limite_credito"));
        c.setDiasCredito(rs.getInt("dias_credito"));
        int pf = rs.getInt("puntos_fidelidad");
        c.setPuntosFidelidad(pf);
        if (ResultSetColumnHelper.hasColumn(rs, "puntos_acumulados")) {
            int pa = rs.getInt("puntos_acumulados");
            c.setPuntosAcumulados(pa > 0 ? pa : pf);
        } else {
            c.setPuntosAcumulados(pf);
        }
        java.sql.Date fn = ResultSetColumnHelper.getDateIfPresent(rs, "fecha_nacimiento");
        if (fn != null) {
            c.setFechaNacimiento(fn.toLocalDate());
        }
        c.setEstado(rs.getString("estado"));
        c.setActivo(rs.getBoolean("activo"));
        if (rs.getTimestamp("fecha_registro") != null) {
            c.setFechaRegistro(rs.getTimestamp("fecha_registro").toLocalDateTime());
        }
        c.setSaldoDeudor(leerMoneda(rs, "saldo_deudor"));
        c.setComprobantesPendientes(rs.getInt("comprobantes_pendientes"));
        return c;
    }

    private static BigDecimal normalizarMoneda(BigDecimal valor) {
        return valor != null
                ? valor.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal leerMoneda(ResultSet rs, String columna) throws SQLException {
        return normalizarMoneda(rs.getBigDecimal(columna));
    }
}
