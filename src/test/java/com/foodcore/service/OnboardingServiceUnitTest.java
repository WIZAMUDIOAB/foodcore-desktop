package com.foodcore.service;

import com.foodcore.dao.CategoriaDAO;
import com.foodcore.dao.ConfiguracionRestauranteDAO;
import com.foodcore.dao.MesaDAO;
import com.foodcore.dao.ProductoDAO;
import com.foodcore.model.Categoria;
import com.foodcore.model.dto.DatosRestauranteConfigDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OnboardingServiceUnitTest {

    @Test
    @DisplayName("Ejecuta flujo de Onboarding mediante DAOs sin PreparedStatement en servicio")
    void ejecutaPasosOnboardingViaDaos() throws Exception {
        AtomicInteger conteo = new AtomicInteger(0);
        AtomicReference<String> nombreFinal = new AtomicReference<>();
        ConfiguracionRestauranteDAO configDao = new ConfiguracionRestauranteDAO() {
            @Override
            public Optional<DatosRestauranteConfigDTO> cargarConfiguracion(Connection conn) {
                return Optional.empty();
            }

            @Override
            public void guardarConfiguracion(Connection conn, DatosRestauranteConfigDTO cfg) {
            }

            @Override
            public void guardarConfiguracionOnboarding(
                    Connection conn, String nombre, String direccion, String telefono, String ruc) {
                nombreFinal.set(nombre);
                conteo.set(1);
            }

            @Override
            public int contarConfiguraciones(Connection conn) {
                return conteo.get();
            }
        };

        AtomicInteger categoriaCreada = new AtomicInteger();
        CategoriaDAO categoriaDao = (CategoriaDAO) Proxy.newProxyInstance(
                CategoriaDAO.class.getClassLoader(),
                new Class<?>[]{CategoriaDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "listarNombresActivos" -> List.of("Parrillas");
                    case "buscarIdPorNombreIgnoreCase" -> Optional.empty();
                    case "crear" -> {
                        categoriaCreada.set(1);
                        yield 12;
                    }
                    default -> m.getReturnType() == int.class ? 0 : null;
                });

        AtomicBoolean insertado = new AtomicBoolean(false);
        ProductoDAO productoDao = (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "actualizarPlatilloOnboarding" -> false;
                    case "insertarPlatilloOnboarding" -> {
                        insertado.set(true);
                        yield 88;
                    }
                    default -> m.getReturnType() == boolean.class ? false : (m.getReturnType() == int.class ? 0 : null);
                });

        AtomicReference<String> mesaGuardada = new AtomicReference<>();
        MesaDAO mesaDao = (MesaDAO) Proxy.newProxyInstance(
                MesaDAO.class.getClassLoader(),
                new Class<?>[]{MesaDAO.class},
                (p, m, a) -> {
                    if ("upsertMesaInicial".equals(m.getName())) {
                        mesaGuardada.set((String) a[1]);
                    }
                    return m.getReturnType() == boolean.class ? false : null;
                });

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> null);

        OnboardingService service = new OnboardingService(configDao, categoriaDao, productoDao, mesaDao, () -> connStub);
        assertTrue(service.necesitaOnboarding());
        assertTrue(service.listarCategoriasSugeridas().contains("Parrillas"));

        int idPlatillo = service.guardarPrimerPlatillo(0, "Lomo Saltado", new BigDecimal("32.00"), "Especiales");
        assertEquals(88, idPlatillo);
        assertEquals(1, categoriaCreada.get());
        assertTrue(insertado.get());

        service.guardarPrimeraMesa("M-01", 4);
        assertEquals("M-01", mesaGuardada.get());

        service.finalizarOnboarding("La Esquina", "20601234567", "Av. Sol 10", "987654321");
        assertEquals("La Esquina", nombreFinal.get());
        assertFalse(service.necesitaOnboarding());
    }
}
