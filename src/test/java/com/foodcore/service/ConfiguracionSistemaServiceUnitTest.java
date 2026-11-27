package com.foodcore.service;

import com.foodcore.dao.ConfiguracionImpresoraDAO;
import com.foodcore.dao.ConfiguracionRestauranteDAO;
import com.foodcore.model.ConfiguracionImpresora;
import com.foodcore.model.dto.DatosRestauranteConfigDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfiguracionSistemaServiceUnitTest {

    @Test
    @DisplayName("Delega ruteo de impresoras y configuración de restaurante sin SQL directo en el servicio")
    void delegaEnDaosSinSqlDirecto() throws Exception {
        ConfiguracionImpresoraDAO impresoraDao = (ConfiguracionImpresoraDAO) Proxy.newProxyInstance(
                ConfiguracionImpresoraDAO.class.getClassLoader(),
                new Class<?>[]{ConfiguracionImpresoraDAO.class},
                (p, m, a) -> switch (m.getName()) {
                    case "obtenerMapaNombreCategorias" -> Map.of(1, "Bebidas");
                    case "listarTodas" -> List.of(new ConfiguracionImpresora(1, 1, "Bebidas", "BARRA", true));
                    default -> null;
                });

        AtomicReference<DatosRestauranteConfigDTO> guardada = new AtomicReference<>();
        ConfiguracionRestauranteDAO restDao = new ConfiguracionRestauranteDAO() {
            @Override
            public Optional<DatosRestauranteConfigDTO> cargarConfiguracion(Connection conn) {
                return Optional.of(new DatosRestauranteConfigDTO(
                        "FoodCore Bistro", "Av. Lima 100", "999888777", "20601234567", "CAJA-01"));
            }

            @Override
            public void guardarConfiguracion(Connection conn, DatosRestauranteConfigDTO cfg) {
                guardada.set(cfg);
            }

            @Override
            public void guardarConfiguracionOnboarding(
                    Connection conn, String nombre, String direccion, String telefono, String ruc) {
            }

            @Override
            public int contarConfiguraciones(Connection conn) {
                return 1;
            }
        };

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, a) -> null);

        ConfiguracionSistemaService service = new ConfiguracionSistemaService(impresoraDao, restDao, () -> connStub);
        ConfiguracionSistemaService.RuteoImpresorasData ruteo = service.cargarRuteoImpresoras();
        assertEquals("Bebidas", ruteo.categorias().get(1));
        assertEquals(1, ruteo.asignaciones().size());

        Optional<ConfiguracionSistemaService.DatosRestauranteConfig> cfg = service.cargarConfiguracionRestaurante();
        assertTrue(cfg.isPresent());
        assertEquals("20601234567", cfg.get().ruc());

        service.guardarConfiguracionRestaurante(
                new ConfiguracionSistemaService.DatosRestauranteConfig(
                        "Nuevo Local", "Calle 2", "999111222", "20609999999", "COCINA"));
        assertEquals("Nuevo Local", guardada.get().nombreRestaurante());
        assertEquals("COCINA", guardada.get().nombreImpresora());
    }
}
