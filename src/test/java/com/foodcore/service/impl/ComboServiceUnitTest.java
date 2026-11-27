package com.foodcore.service.impl;

import com.foodcore.dao.CategoriaDAO;
import com.foodcore.dao.ComboDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Categoria;
import com.foodcore.model.Combo;
import com.foodcore.model.ComboDetalle;
import com.foodcore.model.Producto;
import com.foodcore.tx.TransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComboServiceUnitTest {

    @Test
    @DisplayName("Valida componentes vía ProductoDAO evitando anidar combos y crea combo sin SQL directo")
    void validaAntiAnidacionYCreaComboViaDaos() throws Exception {
        Producto burger = new Producto(10, 1, "PROD-10", "Burger Clásica", "",
                new BigDecimal("22.00"), new BigDecimal("8.00"), true);
        burger.setEsCombo(false);

        Producto otroCombo = new Producto(20, 1, "CMB-20", "Combo Doble", "",
                new BigDecimal("35.00"), new BigDecimal("12.00"), true);
        otroCombo.setEsCombo(true);

        ProductoDAO productoDao = crearProductoDaoStub(burger, otroCombo);
        CategoriaDAO categoriaDao = crearCategoriaDaoStub();
        AtomicInteger detallesGuardados = new AtomicInteger();
        AtomicReference<List<ComboDetalle>> capturados = new AtomicReference<>(List.of());
        ComboDAO comboDao = crearComboDaoStub(detallesGuardados, capturados);

        ComboServiceImpl service = new ComboServiceImpl(txStub(), comboDao, productoDao, categoriaDao);

        Combo comboInvalido = new Combo(0, null, "Combo Anidado", new BigDecimal("30.00"), true);
        comboInvalido.setDetalles(List.of(new ComboDetalle(0, 0, 20, 1)));
        NegocioException exAnidado = assertThrows(NegocioException.class,
                () -> service.guardarCombo(comboInvalido));
        assertTrue(exAnidado.getMessage().contains("anidar un combo"));

        Combo comboValido = new Combo(0, null, "Combo Burger x2", new BigDecimal("39.90"), true);
        comboValido.setDetalles(List.of(new ComboDetalle(0, 0, 10, 2)));
        Combo creado = service.guardarCombo(comboValido);
        assertEquals(77, creado.getIdCombo());
        assertEquals(1, detallesGuardados.get());
        assertEquals("Burger Clásica", capturados.get().get(0).getNombreProducto());
    }

    private static ProductoDAO crearProductoDaoStub(Producto burger, Producto otroCombo) {
        return (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, method, args) -> switch (method.getName()) {
                    case "buscarPorId" -> {
                        int id = (Integer) args[1];
                        if (id == 10) {
                            yield Optional.of(burger);
                        }
                        if (id == 20) {
                            yield Optional.of(otroCombo);
                        }
                        yield Optional.empty();
                    }
                    case "crear" -> 99;
                    case "listarCategorias", "listarProductosDisponibles",
                            "listarMenuDelDia", "listarTodos", "listarPorCategoria" -> List.of();
                    default -> method.getReturnType() == int.class ? 0 : null;
                });
    }

    private static CategoriaDAO crearCategoriaDaoStub() {
        return (CategoriaDAO) Proxy.newProxyInstance(
                CategoriaDAO.class.getClassLoader(),
                new Class<?>[]{CategoriaDAO.class},
                (p, m, a) -> "listarTodas".equals(m.getName())
                        ? List.of(new Categoria(3, "Combos", "Combos", true))
                        : 0);
    }

    @SuppressWarnings("unchecked")
    private static ComboDAO crearComboDaoStub(AtomicInteger detallesGuardados,
                                              AtomicReference<List<ComboDetalle>> capturados) {
        return (ComboDAO) Proxy.newProxyInstance(
                ComboDAO.class.getClassLoader(),
                new Class<?>[]{ComboDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "crearCombo" -> 77;
                    case "reemplazarDetalles" -> {
                        detallesGuardados.incrementAndGet();
                        capturados.set((List<ComboDetalle>) a[2]);
                        yield null;
                    }
                    case "obtenerPorId" -> {
                        Combo c = new Combo();
                        c.setIdCombo(77);
                        c.setIdProducto(99);
                        yield Optional.of(c);
                    }
                    case "obtenerPorIdProducto" -> Optional.empty();
                    case "listarCombosActivos" -> List.of();
                    default -> m.getReturnType() == int.class ? 0 : null;
                });
    }

    private static TransactionManager txStub() {
        Connection conn = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> null);
        return new TransactionManager() {
            @Override
            public <T> T execute(Function<Connection, T> work) {
                return work.apply(conn);
            }

            @Override
            public void executeVoid(Consumer<Connection> work) {
                work.accept(conn);
            }

            @Override
            public <T> T executeChecked(CheckedWork<T> work) throws NegocioException, SQLException {
                return work.apply(conn);
            }

            @Override
            public void executeVoidChecked(CheckedVoidWork work) throws NegocioException, SQLException {
                work.accept(conn);
            }
        };
    }
}
