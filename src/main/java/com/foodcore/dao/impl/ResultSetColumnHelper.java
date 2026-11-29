package com.foodcore.dao.impl;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Utilidad para leer columnas opcionales de un {@link ResultSet} inspeccionando su {@link ResultSetMetaData}
 * sin ocultar excepciones SQL reales mediante {@code catch (SQLException ignored)}.
 */
public final class ResultSetColumnHelper {

    private ResultSetColumnHelper() {
    }

    /**
     * Indica si el {@link ResultSet} contiene una columna por etiqueta o nombre (sin distinguir mayúsculas).
     */
    public static boolean hasColumn(ResultSet rs, String columnName) throws SQLException {
        return findColumnIndex(rs, columnName) > 0;
    }

    public static String getStringIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        return idx > 0 ? rs.getString(idx) : null;
    }

    public static Integer getIntIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        if (idx <= 0) {
            return null;
        }
        int val = rs.getInt(idx);
        return rs.wasNull() ? null : val;
    }

    public static Timestamp getTimestampIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        return idx > 0 ? rs.getTimestamp(idx) : null;
    }

    public static LocalDateTime getLocalDateTimeIfPresent(ResultSet rs, String columnName) throws SQLException {
        Timestamp ts = getTimestampIfPresent(rs, columnName);
        return ts != null ? ts.toLocalDateTime() : null;
    }

    public static BigDecimal getBigDecimalIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        return idx > 0 ? rs.getBigDecimal(idx) : null;
    }

    public static Long getLongIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        if (idx <= 0) {
            return null;
        }
        long val = rs.getLong(idx);
        return rs.wasNull() ? null : val;
    }

    public static boolean getBooleanIfPresent(ResultSet rs, String columnName, boolean defaultValue)
            throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        if (idx <= 0) {
            return defaultValue;
        }
        boolean val = rs.getBoolean(idx);
        return rs.wasNull() ? defaultValue : val;
    }

    public static Date getDateIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        return idx > 0 ? rs.getDate(idx) : null;
    }

    public static LocalDate getLocalDateIfPresent(ResultSet rs, String columnName) throws SQLException {
        Date date = getDateIfPresent(rs, columnName);
        return date != null ? date.toLocalDate() : null;
    }

    public static Time getTimeIfPresent(ResultSet rs, String columnName) throws SQLException {
        int idx = findColumnIndex(rs, columnName);
        return idx > 0 ? rs.getTime(idx) : null;
    }

    public static LocalTime getLocalTimeIfPresent(ResultSet rs, String columnName) throws SQLException {
        Time time = getTimeIfPresent(rs, columnName);
        return time != null ? time.toLocalTime() : null;
    }

    private static int findColumnIndex(ResultSet rs, String columnName) throws SQLException {
        if (rs == null || columnName == null || columnName.isBlank()) {
            return -1;
        }
        ResultSetMetaData meta = rs.getMetaData();
        int count = meta.getColumnCount();
        for (int i = 1; i <= count; i++) {
            if (columnName.equalsIgnoreCase(meta.getColumnLabel(i))
                    || columnName.equalsIgnoreCase(meta.getColumnName(i))) {
                return i;
            }
        }
        return -1;
    }
}
