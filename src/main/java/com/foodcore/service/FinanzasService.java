package com.foodcore.service;

import com.foodcore.dao.CajaDAO;
import com.foodcore.dao.ClienteDAO;
import com.foodcore.dao.CuentaPorCobrarDAO;
import com.foodcore.dao.CuentaPorPagarDAO;
import com.foodcore.dao.HistorialPrecioDAO;
import com.foodcore.dao.InsumoDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.dao.ProveedorDAO;
import com.foodcore.dao.VentaDAO;
import com.foodcore.dao.impl.CajaDAOImpl;
import com.foodcore.dao.impl.ClienteDAOImpl;
import com.foodcore.dao.impl.CuentaPorCobrarDAOImpl;
import com.foodcore.dao.impl.CuentaPorPagarDAOImpl;
import com.foodcore.dao.impl.HistorialPrecioDAOImpl;
import com.foodcore.dao.impl.InsumoDAOImpl;
import com.foodcore.dao.impl.ProveedorDAOImpl;
import com.foodcore.dao.impl.VentaDAOImpl;
import com.foodcore.model.Insumo;
import com.foodcore.model.Venta;
import com.foodcore.service.finanzas.CambioPrecioUseCase;
import com.foodcore.service.finanzas.CuentaCorrienteUseCase;
import com.foodcore.service.finanzas.DefaultCambioPrecioUseCase;
import com.foodcore.service.finanzas.DefaultCuentaCorrienteUseCase;
import com.foodcore.service.finanzas.DefaultFinanzasDocumentoPdfGenerator;
import com.foodcore.service.finanzas.FinanzasDocumentoPdfGenerator;
import com.foodcore.service.finanzas.PeriodoContableValidator;
import com.foodcore.tx.TransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager;

import java.io.File;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/**
 * Fachada financiera transaccional (cuentas corrientes, cambios de precio y documentos PDF).
 */
public class FinanzasService {
    private final CuentaCorrienteUseCase cuentaCorrienteUseCase;
    private final CambioPrecioUseCase cambioPrecioUseCase;
    private final FinanzasDocumentoPdfGenerator documentoPdfGenerator;

    public FinanzasService() {
        this(new JdbcTransactionManager(),
                new ProveedorDAOImpl(), new CuentaPorPagarDAOImpl(), new ClienteDAOImpl(),
                new CuentaPorCobrarDAOImpl(), new HistorialPrecioDAOImpl(), new InsumoDAOImpl(),
                new ProductoDAOImpl(), new CajaDAOImpl(), new VentaDAOImpl(),
                new CierreContableService());
    }

    public FinanzasService(TransactionManager tx,
                           ProveedorDAO proveedorDAO, CuentaPorPagarDAO cuentaPorPagarDAO,
                           ClienteDAO clienteDAO, CuentaPorCobrarDAO cuentaPorCobrarDAO,
                           HistorialPrecioDAO historialPrecioDAO, InsumoDAO insumoDAO,
                           ProductoDAO productoDAO, CajaDAO cajaDAO, VentaDAO ventaDAO) {
        this(tx, proveedorDAO, cuentaPorPagarDAO, clienteDAO, cuentaPorCobrarDAO,
                historialPrecioDAO, insumoDAO, productoDAO, cajaDAO, ventaDAO,
                new CierreContableService());
    }

    public FinanzasService(TransactionManager tx,
                           ProveedorDAO proveedorDAO, CuentaPorPagarDAO cuentaPorPagarDAO,
                           ClienteDAO clienteDAO, CuentaPorCobrarDAO cuentaPorCobrarDAO,
                           HistorialPrecioDAO historialPrecioDAO, InsumoDAO insumoDAO,
                           ProductoDAO productoDAO, CajaDAO cajaDAO, VentaDAO ventaDAO,
                           PeriodoContableValidator periodoContableValidator) {
        this(new DefaultCuentaCorrienteUseCase(
                        Objects.requireNonNull(tx, "TransactionManager no puede ser nulo"),
                        cuentaPorPagarDAO, cuentaPorCobrarDAO, clienteDAO, cajaDAO, ventaDAO,
                        Objects.requireNonNull(periodoContableValidator, "PeriodoContableValidator no puede ser nulo")),
                new DefaultCambioPrecioUseCase(
                        Objects.requireNonNull(tx, "TransactionManager no puede ser nulo"),
                        historialPrecioDAO,
                        productoDAO,
                        insumoDAO),
                new DefaultFinanzasDocumentoPdfGenerator(proveedorDAO, clienteDAO, cuentaPorCobrarDAO));
    }

    public FinanzasService(CuentaCorrienteUseCase cuentaCorrienteUseCase,
                           CambioPrecioUseCase cambioPrecioUseCase,
                           FinanzasDocumentoPdfGenerator documentoPdfGenerator) {
        this.cuentaCorrienteUseCase = cuentaCorrienteUseCase;
        this.cambioPrecioUseCase = cambioPrecioUseCase;
        this.documentoPdfGenerator = documentoPdfGenerator;
    }

    public boolean registrarPagoProveedor(int idCuentaPagar, BigDecimal monto, String metodoPago,
                                          Integer idCaja, int idUsuario, String nota) throws SQLException {
        return cuentaCorrienteUseCase.registrarPagoProveedor(idCuentaPagar, monto, metodoPago, idCaja, idUsuario, nota);
    }

    public boolean registrarCobroCliente(int idCuentaCobrar, BigDecimal monto, String metodoPago,
                                         Integer idCaja, int idUsuario, String nota) throws SQLException {
        return cuentaCorrienteUseCase.registrarCobroCliente(idCuentaCobrar, monto, metodoPago, idCaja, idUsuario, nota);
    }

    public int registrarVentaCreditoCorporativo(Venta venta, int idCliente, int diasCredito) throws SQLException {
        return cuentaCorrienteUseCase.registrarVentaCreditoCorporativo(venta, idCliente, diasCredito);
    }

    public boolean registrarCambioPrecioConMotivo(String tipoEntidad, int idEntidad, String nombreEntidad,
                                                  BigDecimal precioAnterior, BigDecimal precioNuevo,
                                                  int idUsuario, String nombreUsuario, String motivo)
            throws SQLException {
        return cambioPrecioUseCase.registrarCambioPrecioConMotivo(
                tipoEntidad, idEntidad, nombreEntidad, precioAnterior, precioNuevo, idUsuario, nombreUsuario, motivo);
    }

    public void generarOrdenCompraPdf(int idProveedor, List<Insumo> insumosRequeridos, File archivoDestino)
            throws Exception {
        documentoPdfGenerator.generarOrdenCompraPdf(idProveedor, insumosRequeridos, archivoDestino);
    }

    public void generarEstadoCuentaClientePdf(int idCliente, File archivoDestino) throws Exception {
        documentoPdfGenerator.generarEstadoCuentaClientePdf(idCliente, archivoDestino);
    }
}
