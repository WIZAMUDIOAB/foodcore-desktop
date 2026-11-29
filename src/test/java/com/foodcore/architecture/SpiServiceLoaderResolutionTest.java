package com.foodcore.architecture;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.ConfiguracionImpresoraDAO;
import com.foodcore.dao.RolDAO;
import com.foodcore.dao.TerminalDAO;
import com.foodcore.dao.TokenBlacklistDAO;
import com.foodcore.dao.UsuarioDAO;
import com.foodcore.dao.impl.AuditoriaDAOImpl;
import com.foodcore.dao.impl.ConfiguracionImpresoraDAOImpl;
import com.foodcore.dao.impl.JdbcOutboxRepository;
import com.foodcore.dao.impl.RolDAOImpl;
import com.foodcore.dao.impl.TerminalDAOImpl;
import com.foodcore.dao.impl.TokenBlacklistDAOImpl;
import com.foodcore.dao.impl.UsuarioDAOImpl;
import com.foodcore.events.OutboxRepository;
import com.foodcore.tx.TransactionManager;
import com.foodcore.tx.impl.JdbcTransactionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guardrail permanente de empaquetado SPI (PR-48): verifica que los 8 contratos resueltos
 * por {@link ServiceLoader} poseen descriptor en {@code META-INF/services}, constructor público
 * sin argumentos y resolución única en tiempo de ejecución.
 */
class SpiServiceLoaderResolutionTest {

    private static final Path SERVICES_DIR = Path.of("src", "main", "resources", "META-INF", "services");

    private static final Map<Class<?>, Class<?>> CONTRATOS_ESPERADOS = crearMapaContratos();

    private static Map<Class<?>, Class<?>> crearMapaContratos() {
        Map<Class<?>, Class<?>> mapa = new LinkedHashMap<>();
        mapa.put(AuditoriaDAO.class, AuditoriaDAOImpl.class);
        mapa.put(ConfiguracionImpresoraDAO.class, ConfiguracionImpresoraDAOImpl.class);
        mapa.put(RolDAO.class, RolDAOImpl.class);
        mapa.put(TerminalDAO.class, TerminalDAOImpl.class);
        mapa.put(TokenBlacklistDAO.class, TokenBlacklistDAOImpl.class);
        mapa.put(UsuarioDAO.class, UsuarioDAOImpl.class);
        mapa.put(OutboxRepository.class, JdbcOutboxRepository.class);
        mapa.put(TransactionManager.class, JdbcTransactionManager.class);
        return Map.copyOf(mapa);
    }

    @Test
    @DisplayName("META-INF/services contiene exactamente los 8 descriptores SPI esperados")
    void carpetaMetaInfServicesContieneLosOchoContratos() throws IOException {
        assertTrue(Files.isDirectory(SERVICES_DIR), "Debe existir src/main/resources/META-INF/services");
        Set<String> archivosReales;
        try (Stream<Path> files = Files.list(SERVICES_DIR)) {
            archivosReales = files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .collect(Collectors.toSet());
        }
        Set<String> esperados = CONTRATOS_ESPERADOS.keySet().stream()
                .map(Class::getName)
                .collect(Collectors.toSet());
        assertEquals(esperados, archivosReales);
    }

    @Test
    @DisplayName("ServiceLoader resuelve la implementación esperada y los descriptores son instanciables")
    void serviceLoaderResuelveYValidaLosOchoContratosSpi() throws Exception {
        for (Map.Entry<Class<?>, Class<?>> entry : CONTRATOS_ESPERADOS.entrySet()) {
            Class<?> contrato = entry.getKey();
            Class<?> implEsperada = entry.getValue();

            Path descriptor = SERVICES_DIR.resolve(contrato.getName());
            assertTrue(Files.isRegularFile(descriptor), "Falta descriptor SPI: " + descriptor);
            List<String> lineas = Files.readAllLines(descriptor, StandardCharsets.UTF_8).stream()
                    .map(String::trim)
                    .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                    .toList();
            assertEquals(List.of(implEsperada.getName()), lineas,
                    "Contenido inesperado en descriptor " + descriptor);

            Class<?> implCargada = Class.forName(lineas.get(0));
            assertTrue(Modifier.isPublic(implCargada.getModifiers()),
                    "Implementación SPI debe ser pública: " + implCargada.getName());
            assertTrue(contrato.isAssignableFrom(implCargada),
                    implCargada.getName() + " debe implementar " + contrato.getName());
            Constructor<?> ctorSinArgs = implCargada.getDeclaredConstructor();
            assertTrue(Modifier.isPublic(ctorSinArgs.getModifiers()),
                    "Constructor sin argumentos debe ser público: " + implCargada.getName());

            List<?> proveedores = ServiceLoader.load(contrato).stream()
                    .map(ServiceLoader.Provider::get)
                    .toList();
            assertEquals(1, proveedores.size(),
                    "Se esperaba exactamente 1 proveedor SPI para " + contrato.getName());
            assertEquals(implEsperada, proveedores.get(0).getClass(),
                    "Implementación resuelta inesperada para " + contrato.getName());
        }
    }
}
