package com.foodcore.offline;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Codificador monetario canónico {@code BigDecimal <-> TEXT} para almacenamiento SQLite sin pérdida IEEE-754.
 */
final class SqliteMoneyCodec {

    private static final int ESCALA_MONETARIA = 2;
    private static final RoundingMode MODO_REDONDEO = RoundingMode.HALF_UP;

    private SqliteMoneyCodec() {
    }

    static String encode(BigDecimal value) {
        return normalize(value).toPlainString();
    }

    static BigDecimal normalize(BigDecimal value) {
        return value != null
                ? value.setScale(ESCALA_MONETARIA, MODO_REDONDEO)
                : BigDecimal.ZERO.setScale(ESCALA_MONETARIA, MODO_REDONDEO);
    }

    static BigDecimal decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO.setScale(ESCALA_MONETARIA, MODO_REDONDEO);
        }
        return new BigDecimal(raw.trim()).setScale(ESCALA_MONETARIA, MODO_REDONDEO);
    }

    static BigDecimal decode(ResultSet rs, String column) throws SQLException {
        return decode(rs.getString(column));
    }
}
