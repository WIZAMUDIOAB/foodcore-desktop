package com.foodcore.dao;

import com.foodcore.model.dto.ResumenDemoDTO;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Acceso a datos para carga idempotente, conteo y depuración segura de registros demo ({@code es_demo = 1}).
 */
public interface DemoDataDAO {

    void ejecutarSentenciasSeed(Connection conn, List<String> sentencias) throws SQLException;

    int borrarRegistrosDemo(Connection conn) throws SQLException;

    ResumenDemoDTO contarDatosDemo(Connection conn) throws SQLException;
}
