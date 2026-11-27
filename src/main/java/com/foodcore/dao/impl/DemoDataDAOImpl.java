package com.foodcore.dao.impl;

import com.foodcore.dao.DemoDataDAO;
import com.foodcore.model.dto.ResumenDemoDTO;
import org.flywaydb.core.internal.jdbc.JdbcTemplate;
import org.flywaydb.core.internal.jdbc.Results;
import org.flywaydb.database.mysql.MySQLDatabaseType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * Implementación JDBC de {@link DemoDataDAO} en {@code com.foodcore.dao.impl}.
 */
public class DemoDataDAOImpl implements DemoDataDAO {

    @Override
    public void ejecutarSentenciasSeed(Connection conn, List<String> sentencias) throws SQLException {
        if (sentencias == null || sentencias.isEmpty()) {
            return;
        }
        JdbcTemplate jdbc = new JdbcTemplate(conn, new MySQLDatabaseType());
        for (String stmt : sentencias) {
            Results results = jdbc.executeStatement(stmt);
            if (results.getException() != null) {
                throw results.getException();
            }
        }
    }

    @Override
    public int borrarRegistrosDemo(Connection conn) throws SQLException {
        int eliminados = 0;
        eliminados += ejecutarDelete(conn,
                "DELETE FROM detalle_venta WHERE es_demo = 1 "
                        + "OR id_venta IN (SELECT id_venta FROM venta WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM comprobante_pago WHERE id_venta IN (SELECT id_venta FROM venta WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM fidelizacion_movimiento WHERE id_venta IN (SELECT id_venta FROM venta WHERE es_demo = 1) "
                        + "OR id_cliente IN (SELECT id_cliente FROM cliente WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM historial_puntos WHERE id_venta IN (SELECT id_venta FROM venta WHERE es_demo = 1) "
                        + "OR id_cliente IN (SELECT id_cliente FROM cliente WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM cuenta_por_cobrar WHERE id_venta IN (SELECT id_venta FROM venta WHERE es_demo = 1) "
                        + "OR id_cliente IN (SELECT id_cliente FROM cliente WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM cupon_cumpleanos WHERE id_cliente IN (SELECT id_cliente FROM cliente WHERE es_demo = 1)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM venta WHERE es_demo = 1");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM producto WHERE es_demo = 1 "
                        + "AND NOT EXISTS (SELECT 1 FROM detalle_venta dv WHERE dv.id_producto = producto.id_producto)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM cliente WHERE es_demo = 1 "
                        + "AND NOT EXISTS (SELECT 1 FROM venta v WHERE v.id_cliente = cliente.id_cliente)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM categoria WHERE es_demo = 1 "
                        + "AND NOT EXISTS (SELECT 1 FROM producto p WHERE p.id_categoria = categoria.id_categoria)");
        eliminados += ejecutarDelete(conn,
                "DELETE FROM caja WHERE es_demo = 1 "
                        + "AND NOT EXISTS (SELECT 1 FROM venta v WHERE v.id_caja = caja.id_caja)");
        return eliminados;
    }

    @Override
    public ResumenDemoDTO contarDatosDemo(Connection conn) throws SQLException {
        if (conn == null) {
            return new ResumenDemoDTO(0, 0, 0);
        }
        int clientes = consultarConteo(conn, "SELECT COUNT(*) FROM cliente WHERE es_demo = 1");
        int productos = consultarConteo(conn, "SELECT COUNT(*) FROM producto WHERE es_demo = 1");
        int ventas = consultarConteo(conn, "SELECT COUNT(*) FROM venta WHERE es_demo = 1");
        return new ResumenDemoDTO(clientes, productos, ventas);
    }

    private static int ejecutarDelete(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }

    private static int consultarConteo(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
