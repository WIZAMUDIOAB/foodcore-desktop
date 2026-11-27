package com.foodcore.service;

import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.MermaDAO;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.dao.impl.MermaDAOImpl;
import com.foodcore.model.Insumo;
import com.foodcore.model.KardexMovimiento;
import com.foodcore.model.Merma;
import com.foodcore.model.dto.MermaKardexRowDTO;
import com.foodcore.security.ActorContext;
import com.foodcore.tx.TransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.UnidadMedidaFormatter;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

public class AnalisisMermasService {

    private static final Logger LOGGER = Logger.getLogger(AnalisisMermasService.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final DateTimeFormatter FMT_FECHA_MERMA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int LIMITE_MERMAS_KARDEX = 100;

    private final MermaDAO mermaDAO;
    private final InsumoDAO insumoDAO;
    private final CierreContableService cierreContableService;
    private final TransactionManager transactionManager;
    private final ConnectionSupplier connectionSupplier;

    public AnalisisMermasService() {
        this(new MermaDAOImpl(), new InsumoDAOImpl(), new CierreContableService(),
                new JdbcTransactionManager(), ConexionBD::getConnection);
    }

    public AnalisisMermasService(MermaDAO mermaDAO, InsumoDAO insumoDAO) {
        this(mermaDAO, insumoDAO, new CierreContableService(),
                new JdbcTransactionManager(), ConexionBD::getConnection);
    }

    public AnalisisMermasService(MermaDAO mermaDAO, InsumoDAO insumoDAO, CierreContableService cierreContableService) {
        this(mermaDAO, insumoDAO, cierreContableService,
                new JdbcTransactionManager(), ConexionBD::getConnection);
    }

    public AnalisisMermasService(MermaDAO mermaDAO, InsumoDAO insumoDAO,
                                 CierreContableService cierreContableService, TransactionManager transactionManager) {
        this(mermaDAO, insumoDAO, cierreContableService, transactionManager, ConexionBD::getConnection);
    }

    public AnalisisMermasService(MermaDAO mermaDAO, InsumoDAO insumoDAO,
                                 CierreContableService cierreContableService,
                                 TransactionManager transactionManager,
                                 ConnectionSupplier connectionSupplier) {
        this.mermaDAO = Objects.requireNonNull(mermaDAO, "MermaDAO requerido");
        this.insumoDAO = Objects.requireNonNull(insumoDAO, "InsumoDAO requerido");
        this.cierreContableService = cierreContableService != null ? cierreContableService : new CierreContableService();
        this.transactionManager = transactionManager != null ? transactionManager : new JdbcTransactionManager();
        this.connectionSupplier = connectionSupplier != null ? connectionSupplier : ConexionBD::getConnection;
    }

    public int registrarMerma(long idInsumo, int idUsuario, BigDecimal cantidad, String motivo, String observacion)
            throws Exception {
        if (idInsumo <= 0) {
            throw new IllegalArgumentException("Debe seleccionar un insumo válido");
        }
        if (cantidad == null || cantidad.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("La cantidad mermada debe ser mayor a cero");
        }
        int actorId = ActorContext.requireUserId(idUsuario, "analisisMermas.registrarMerma");

        return transactionManager.executeChecked(conn -> {
            cierreContableService.validarPeriodoAbierto(conn, LocalDate.now(ZONA_LIMA));

            insumoDAO.lockearPorIds(conn, List.of(idInsumo));
            Insumo ins = insumoDAO.obtenerPorId(conn, idInsumo);
            if (ins == null) {
                throw new IllegalArgumentException("No se encontró el insumo #" + idInsumo);
            }
            BigDecimal costoUnit = ins.getCostoUnitario() != null ? ins.getCostoUnitario() : BigDecimal.ZERO;
            BigDecimal costoTotal = cantidad.multiply(costoUnit);

            Merma m = new Merma();
            m.setIdInsumo(idInsumo);
            m.setIdUsuario(actorId);
            m.setCantidad(cantidad);
            m.setMotivo(motivo != null ? motivo : "Quemado");
            m.setCostoUnitario(costoUnit);
            m.setCostoTotal(costoTotal);
            m.setObservacion(observacion);
            m.setFechaHora(LocalDateTime.now(ZONA_LIMA));

            int idMerma = mermaDAO.registrarMerma(conn, m);

            insumoDAO.registrarMovimientoKardexAtomico(
                    conn, idInsumo, "MERMA", cantidad, actorId,
                    "Merma (" + m.getMotivo() + "): " + (observacion != null ? observacion : ""));

            return idMerma;
        });
    }

    /**
     * Registra una merma descontando el stock del insumo y creando el movimiento {@code MERMA}
     * en el Kardex de forma atómica (§3.3). Toda la lógica transaccional vive en la capa de servicios.
     */
    public KardexMovimiento registrarMermaKardexDirecto(long idInsumo, BigDecimal cantidad, String motivo)
            throws Exception {
        if (cantidad == null || cantidad.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("La cantidad de merma debe ser mayor a cero.");
        }
        String obs = (motivo != null && !motivo.isBlank()) ? motivo.trim() : "Merma operativa de cocina";
        long idUsuario = ActorContext.requireSessionUserId("registrarMermaKardexDirecto");

        return transactionManager.executeChecked(conn -> {
            insumoDAO.lockearPorIds(conn, List.of(idInsumo));
            insumoDAO.registrarMovimientoInventario(conn, idInsumo, "MERMA", cantidad, obs, null);
            return insumoDAO.registrarMovimientoKardexAtomico(conn, idInsumo, "MERMA", cantidad, idUsuario, obs);
        });
    }

    public List<Merma> listarTodas() throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return mermaDAO.listarTodas(conn);
        }
    }

    /**
     * Lista todos los insumos activos disponibles para el registro de mermas.
     *
     * @return insumos activos ordenados por nombre.
     * @throws SQLException si falla la consulta en base de datos.
     */
    public List<Insumo> listarTodosInsumos() throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return insumoDAO.listarTodos(conn);
        }
    }

    public Map<String, BigDecimal> obtenerMermasPorMotivo(int anio, int mes) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return mermaDAO.obtenerMermasPorMotivo(conn, anio, mes);
        }
    }

    public Map<String, BigDecimal> obtenerMermasPorMes(int anio) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return mermaDAO.obtenerMermasPorMes(conn, anio);
        }
    }

    public List<Merma> obtenerTopInsumosPerdida(int anio, int mes, int limite) throws SQLException {
        try (Connection conn = connectionSupplier.getConnection()) {
            return mermaDAO.obtenerTopInsumosPerdida(conn, anio, mes, limite);
        }
    }

    /**
     * Fila plana de merma para la vista de registro (§3.3): fecha, insumo, cantidad con unidad,
     * saldo posterior con unidad y motivo/observación.
     */
    public record FilaMermaRegistro(String fecha, String insumo, String cantidad, String saldo, String motivo) {
    }

    /**
     * Consulta las mermas recientes del Kárdex junto con el listado de insumos activos.
     * Delega las consultas JDBC en {@link InsumoDAO} y {@link MermaDAO}.
     */
    public DatosMermasCarga consultarDatosMermas() {
        List<Insumo> insumos;
        List<FilaMermaRegistro> filas;
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                throw new SQLException("Sin conexión activa al consultar mermas.");
            }
            insumos = insumoDAO.listarTodos(conn);
            filas = new ArrayList<>();
            for (MermaKardexRowDTO row : mermaDAO.listarMovimientosMermaKardex(conn, LIMITE_MERMAS_KARDEX)) {
                String fecha = row.fechaHora() != null ? FMT_FECHA_MERMA.format(row.fechaHora()) : "";
                String um = row.unidadMedida();
                String cant = UnidadMedidaFormatter.formatear(row.cantidad(), um, true);
                String saldo = UnidadMedidaFormatter.formatear(row.saldoPosterior(), um, false);
                String obs = row.observacion() != null ? row.observacion() : "Merma de cocina";
                filas.add(new FilaMermaRegistro(fecha, row.insumoNombre(), cant, saldo, obs));
            }
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Error cargando mermas y movimientos de Kárdex", e);
            insumos = new ArrayList<>();
            filas = new ArrayList<>();
        }
        return new DatosMermasCarga(insumos, filas);
    }

    public List<Merma> listarMovimientosMermaRecientes(int limite) {
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn == null) {
                return List.of();
            }
            return mermaDAO.listarMovimientosMermaRecientes(conn, limite);
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Error listando movimientos de merma recientes", e);
            return List.of();
        }
    }

    public record DatosMermasCarga(List<Insumo> insumos, List<FilaMermaRegistro> filas) {
        public DatosMermasCarga {
            insumos = insumos != null ? List.copyOf(insumos) : List.of();
            filas = filas != null ? List.copyOf(filas) : List.of();
        }
    }

    public List<String> obtenerAlertasInsumosCriticos(int anio, int mes) throws SQLException {
        List<String> alertas = new ArrayList<>();
        try (Connection conn = connectionSupplier.getConnection()) {
            List<Insumo> todos = insumoDAO.listarTodos(conn);
            for (Insumo ins : todos) {
                int cantMermas = mermaDAO.contarMermasPorInsumoEnMes(conn, ins.getIdInsumo(), anio, mes);
                if (cantMermas >= 3) {
                    alertas.add(String.format(
                            "Alerta Crítica: El insumo '%s' registra %d mermas en el mes actual. Revisar rotación y cocción.",
                            ins.getNombre(), cantMermas));
                }
            }
        }
        return alertas;
    }
}
