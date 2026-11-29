package com.foodcore.service;

import com.foodcore.dao.AuditoriaDAO;
import com.foodcore.dao.UsuarioDAO;
import com.foodcore.exception.CodigoError;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.Usuario;
import com.foodcore.model.dto.UsuarioResumenDTO;
import com.foodcore.security.EncriptadorPassword;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsuarioGestionServiceUnitTest {

    @AfterEach
    void limpiarSesion() {
        AuthService.logout();
    }

    @Test
    @DisplayName("Exige permiso USUARIO_GESTIONAR y valida política de clave y PIN antes de tocar DAO")
    void exigePermisoYValidaEntradas() {
        UsuarioGestionService service = crearService(List.of(), false, new AtomicReference<>(), new AtomicReference<>(),
                new AtomicReference<>(), new ArrayList<>());

        NegocioException sinSesion = assertThrows(NegocioException.class,
                () -> service.resetearPasswordForzandoCambio(2, "ClaveValida1!"));
        assertEquals(CodigoError.ACCESO_DENEGADO, sinSesion.getCodigoError());

        Usuario admin = new Usuario(1, 1, 1, "admin", "hash", true);
        admin.setNombreRol("ADMIN");
        AuthService.setUsuarioSesionActual(admin);

        NegocioException passDebil = assertThrows(NegocioException.class,
                () -> service.crearOActualizarUsuario(2, "caj1", "Cajero Uno", "CAJERO", "debil",
                        true, "12345678", new BigDecimal("1500.00"), "08:00-16:00"));
        assertEquals(CodigoError.VALIDACION_ENTRADA, passDebil.getCodigoError());

        NegocioException pinInvalido = assertThrows(NegocioException.class,
                () -> service.actualizarPinUsuario(2, "12ab"));
        assertEquals(CodigoError.VALIDACION_ENTRADA, pinInvalido.getCodigoError());
    }

    @Test
    @DisplayName("Delega listado, alta con BigDecimal, reseteo de clave, PIN hasheado y auditoría 2FA en DAOs")
    void delegaEnDaosYHasheaCredenciales() throws Exception {
        Usuario admin = new Usuario(10, 10, 1, "admin10", "hash", true);
        admin.setNombreRol("ADMIN");
        AuthService.setUsuarioSesionActual(admin);

        AtomicReference<String> passwordHashCap = new AtomicReference<>();
        AtomicReference<BigDecimal> sueldoCap = new AtomicReference<>();
        AtomicReference<String> pinHashCap = new AtomicReference<>();
        List<String> auditoriaAcciones = new ArrayList<>();

        UsuarioGestionService service = crearService(
                List.of(new UsuarioResumenDTO(5, "mozo1", "Carlos", "MOZO", false, true, true, false)),
                false,
                passwordHashCap,
                sueldoCap,
                pinHashCap,
                auditoriaAcciones
        );

        List<UsuarioGestionService.UsuarioResumen> listado = service.listarUsuarios();
        assertEquals(1, listado.size());
        assertEquals("mozo1", listado.get(0).username());

        service.crearOActualizarUsuario(3, "mozo2", "Ana", "MOZO", "Temporal123",
                true, "87654321", new BigDecimal("1850.556"), "09:00-17:00");
        assertTrue(passwordHashCap.get().startsWith("$2"));
        assertEquals(new BigDecimal("1850.56"), sueldoCap.get());

        service.actualizarPinUsuario(5, "2468");
        assertTrue(pinHashCap.get().startsWith("$2"));

        service.actualizarConfiguracion2FA(5, "mozo1", "JBSWY3DPEHPK3PXP", true, 10);
        assertEquals(List.of("ACTIVAR_2FA"), auditoriaAcciones);

        // Error JDBC al listar debe registrarse y propagarse explícitamente
        UsuarioGestionService serviceError = crearService(
                List.of(), true, passwordHashCap, sueldoCap, pinHashCap, auditoriaAcciones);
        assertThrows(IllegalStateException.class, serviceError::listarUsuarios);
    }

    private static UsuarioGestionService crearService(
            List<UsuarioResumenDTO> resumenes,
            boolean failListar,
            AtomicReference<String> passwordHashCap,
            AtomicReference<BigDecimal> sueldoCap,
            AtomicReference<String> pinHashCap,
            List<String> auditoriaAcciones) {

        UsuarioDAO usuarioDaoStub = (UsuarioDAO) Proxy.newProxyInstance(
                UsuarioDAO.class.getClassLoader(),
                new Class<?>[]{UsuarioDAO.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "listarResumenesUsuarios":
                            if (failListar) {
                                throw new SQLException("Fallo listado", "08001", 2002);
                            }
                            return resumenes;
                        case "resetearPasswordForzandoCambio":
                            passwordHashCap.set((String) args[2]);
                            return null;
                        case "crearOActualizarUsuario":
                            passwordHashCap.set((String) args[5]);
                            sueldoCap.set((BigDecimal) args[8]);
                            return null;
                        case "actualizarPinHashSeguro":
                            pinHashCap.set((String) args[2]);
                            return null;
                        case "actualizarConfiguracion2FA":
                            return true;
                        default:
                            return defaultForType(method.getReturnType());
                    }
                }
        );

        AuditoriaDAO auditoriaStub = (AuditoriaDAO) Proxy.newProxyInstance(
                AuditoriaDAO.class.getClassLoader(),
                new Class<?>[]{AuditoriaDAO.class},
                (proxy, method, args) -> {
                    if ("registrarEvento".equals(method.getName()) || "registrarEventoSeguro".equals(method.getName())) {
                        auditoriaAcciones.add((String) args[2]);
                        return null;
                    }
                    return defaultForType(method.getReturnType());
                }
        );

        Connection connStub = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> defaultForType(method.getReturnType())
        );

        return new UsuarioGestionService(usuarioDaoStub, auditoriaStub, new EncriptadorPassword(), () -> connStub);
    }

    private static Object defaultForType(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        return null;
    }
}
