package com.foodcore.service;

import com.foodcore.dao.CategoriaDAO;
import com.foodcore.dao.ConfiguracionRestauranteDAO;
import com.foodcore.dao.MesaDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.dao.impl.CategoriaDAOImpl;
import com.foodcore.dao.impl.ConfiguracionRestauranteDAOImpl;
import com.foodcore.dao.impl.MesaDAOImpl;
import com.foodcore.dao.impl.ProductoDAOImpl;
import com.foodcore.model.Categoria;
import com.foodcore.tx.impl.JdbcTransactionManager.ConnectionSupplier;
import com.foodcore.util.ConexionBD;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Servicio de configuración inicial guiada (Onboarding Wizard - Sub-Fase E E2).
 * Verifica si {@code configuracion_restaurante} está vacía y valida/persiste los 4 pasos
 * delegando en los DAOs correspondientes.
 */
public class OnboardingService {

    private static final Logger LOGGER = Logger.getLogger(OnboardingService.class.getName());
    private static final List<String> CATEGORIAS_SUGERIDAS = List.of(
            "Hamburguesas", "Platos de Fondo", "Bebidas", "Entradas", "Postres"
    );

    private final ConfiguracionRestauranteDAO configuracionRestauranteDAO;
    private final CategoriaDAO categoriaDAO;
    private final ProductoDAO productoDAO;
    private final MesaDAO mesaDAO;
    private final ConnectionSupplier connectionSupplier;

    public OnboardingService() {
        this(
                new ConfiguracionRestauranteDAOImpl(),
                new CategoriaDAOImpl(),
                new ProductoDAOImpl(),
                new MesaDAOImpl(),
                ConexionBD::getConnection
        );
    }

    public OnboardingService(ConfiguracionRestauranteDAO configuracionRestauranteDAO,
                             CategoriaDAO categoriaDAO,
                             ProductoDAO productoDAO,
                             MesaDAO mesaDAO,
                             ConnectionSupplier connectionSupplier) {
        this.configuracionRestauranteDAO = Objects.requireNonNull(
                configuracionRestauranteDAO, "ConfiguracionRestauranteDAO requerido");
        this.categoriaDAO = Objects.requireNonNull(categoriaDAO, "CategoriaDAO requerido");
        this.productoDAO = Objects.requireNonNull(productoDAO, "ProductoDAO requerido");
        this.mesaDAO = Objects.requireNonNull(mesaDAO, "MesaDAO requerido");
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "ConnectionSupplier requerido");
    }

    public boolean necesitaOnboarding() {
        try (Connection conn = connectionSupplier.getConnection()) {
            return necesitaOnboarding(conn);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "No se pudo consultar configuracion_restaurante para onboarding", ex);
            return false;
        }
    }

    public boolean necesitaOnboarding(Connection conn) throws SQLException {
        if (conn == null) {
            return false;
        }
        return configuracionRestauranteDAO.contarConfiguraciones(conn) == 0;
    }

    public List<String> listarCategoriasSugeridas() {
        Set<String> categorias = new LinkedHashSet<>();
        try (Connection conn = connectionSupplier.getConnection()) {
            if (conn != null) {
                categorias.addAll(categoriaDAO.listarNombresActivos(conn));
            }
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Usando categorías sugeridas por defecto en onboarding", ex);
        }
        categorias.addAll(CATEGORIAS_SUGERIDAS);
        return new ArrayList<>(categorias);
    }

    public static void validarPasoRestaurante(String nombre, String ruc, String direccion, String telefono) {
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("Ingrese el nombre del restaurante.");
        }
        if (nombre.trim().length() > 120) {
            throw new IllegalArgumentException("El nombre del restaurante no debe exceder 120 caracteres.");
        }
        if (ruc == null || !ruc.trim().matches("\\d{8,15}")) {
            throw new IllegalArgumentException("Ingrese un RUC válido (solo dígitos, entre 8 y 15 cifras).");
        }
        if (direccion == null || direccion.isBlank()) {
            throw new IllegalArgumentException("Ingrese la dirección del local.");
        }
        if (telefono == null || telefono.isBlank()) {
            throw new IllegalArgumentException("Ingrese el teléfono de contacto.");
        }
    }

    public static BigDecimal validarPasoPlatillo(String nombre, String precioTexto, String categoria) {
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("Ingrese el nombre del primer platillo.");
        }
        if (categoria == null || categoria.isBlank()) {
            throw new IllegalArgumentException("Seleccione o ingrese una categoría para el platillo.");
        }
        if (precioTexto == null || precioTexto.isBlank()) {
            throw new IllegalArgumentException("Ingrese el precio de venta del platillo.");
        }
        try {
            BigDecimal precio = new BigDecimal(precioTexto.trim().replace(",", "."));
            if (precio.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("El precio del platillo debe ser mayor a 0.");
            }
            return precio;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Precio inválido: ingrese un número positivo (ej. 24.50).");
        }
    }

    public static int validarPasoMesa(String numeroMesa, String capacidadTexto) {
        if (numeroMesa == null || numeroMesa.isBlank()) {
            throw new IllegalArgumentException("Ingrese el número o código de la primera mesa.");
        }
        if (numeroMesa.trim().length() > 10) {
            throw new IllegalArgumentException("El número de mesa no debe exceder 10 caracteres.");
        }
        if (capacidadTexto == null || capacidadTexto.isBlank()) {
            throw new IllegalArgumentException("Ingrese la capacidad de la mesa.");
        }
        try {
            int capacidad = Integer.parseInt(capacidadTexto.trim());
            if (capacidad < 1 || capacidad > 50) {
                throw new IllegalArgumentException("La capacidad de la mesa debe estar entre 1 y 50 personas.");
            }
            return capacidad;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Capacidad inválida: ingrese un número entero (ej. 4).");
        }
    }

    /**
     * Crea la categoría si no existe y registra o actualiza el primer platillo del wizard.
     */
    public int guardarPrimerPlatillo(Connection conn, int idProductoExistente,
                                     String nombre, BigDecimal precio, String categoriaNombre) throws SQLException {
        BigDecimal precioValidado = validarPasoPlatillo(
                nombre, precio != null ? precio.toPlainString() : "", categoriaNombre);
        int idCategoria = resolverOCrearCategoria(conn, categoriaNombre.trim());
        String nombreLimpio = nombre.trim();
        BigDecimal costoEstimado = precioValidado.multiply(new BigDecimal("0.40"));

        if (idProductoExistente > 0 && productoDAO.actualizarPlatilloOnboarding(
                conn, idProductoExistente, idCategoria, nombreLimpio, precioValidado, costoEstimado)) {
            return idProductoExistente;
        }

        String codigo = "ONB-" + String.format("%05d", Math.floorMod(System.nanoTime(), 100_000L));
        return productoDAO.insertarPlatilloOnboarding(
                conn, idCategoria, codigo, nombreLimpio,
                "Platillo inicial creado en Onboarding Wizard", precioValidado, costoEstimado);
    }

    /**
     * Registra o actualiza la primera mesa con su capacidad en BD.
     */
    public void guardarPrimeraMesa(Connection conn, String numeroMesa, int capacidad) throws SQLException {
        validarPasoMesa(numeroMesa, String.valueOf(capacidad));
        mesaDAO.upsertMesaInicial(conn, numeroMesa.trim(), capacidad);
    }

    /**
     * Persiste la configuración inicial del restaurante en {@code configuracion_restaurante}.
     */
    public void finalizarOnboarding(Connection conn, String nombre, String ruc,
                                    String direccion, String telefono) throws SQLException {
        validarPasoRestaurante(nombre, ruc, direccion, telefono);
        configuracionRestauranteDAO.guardarConfiguracionOnboarding(
                conn, nombre.trim(), direccion.trim(), telefono.trim(), ruc.trim());
    }

    public int guardarPrimerPlatillo(int idProductoExistente, String nombre,
                                     BigDecimal precio, String categoriaNombre) throws SQLException {
        try (Connection conn = abrirConexionObligatoria()) {
            return guardarPrimerPlatillo(conn, idProductoExistente, nombre, precio, categoriaNombre);
        }
    }

    public void guardarPrimeraMesa(String numeroMesa, int capacidad) throws SQLException {
        try (Connection conn = abrirConexionObligatoria()) {
            guardarPrimeraMesa(conn, numeroMesa, capacidad);
        }
    }

    public void finalizarOnboarding(String nombre, String ruc,
                                    String direccion, String telefono) throws SQLException {
        try (Connection conn = abrirConexionObligatoria()) {
            finalizarOnboarding(conn, nombre, ruc, direccion, telefono);
        }
    }

    private Connection abrirConexionObligatoria() throws SQLException {
        Connection conn = connectionSupplier.getConnection();
        if (conn == null) {
            throw new SQLException("Sin conexión activa a base de datos.");
        }
        return conn;
    }

    private int resolverOCrearCategoria(Connection conn, String categoriaNombre) throws SQLException {
        Optional<Integer> existente = categoriaDAO.buscarIdPorNombreIgnoreCase(conn, categoriaNombre);
        if (existente.isPresent()) {
            return existente.get();
        }
        Categoria nueva = new Categoria(0, categoriaNombre, "Categoría creada en configuración inicial", true);
        return categoriaDAO.crear(conn, nueva);
    }
}
