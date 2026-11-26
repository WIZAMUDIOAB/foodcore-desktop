package com.foodcore.security;

import com.foodcore.model.Usuario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas unitarias de {@link ActorContext}: prohíbe fallback silencioso a {@code idUsuario=1}
 * y valida resolución del actor técnico {@code sistema} (PR-06 / F-ARCH-041).
 */
class ActorContextValidationTest {

    @AfterEach
    void limpiarSesion() {
        SesionManager.cerrarSesion();
    }

    @Test
    @DisplayName("Rechaza idUsuario <= 0 y sesiones nulas en lugar de caer a admin (id=1)")
    void rechazaIdInvalidoYSinSesion() {
        SesionManager.cerrarSesion();

        assertThrows(IllegalStateException.class, () -> ActorContext.requireUserId(0, "prueba"));
        assertThrows(IllegalStateException.class, () -> ActorContext.requireUserId(-5, "prueba"));
        assertThrows(IllegalStateException.class, () -> ActorContext.requireUserId(0L, "pruebaLong"));
        assertThrows(IllegalStateException.class, () -> ActorContext.requireSessionUserId("cobro"));
        assertEquals(OptionalInt.empty(), ActorContext.currentSessionUserId());

        assertEquals(7, ActorContext.requireUserId(7, "prueba"));
        assertEquals(9L, ActorContext.requireUserId(9L, "pruebaLong"));

        Usuario usr = new Usuario();
        usr.setIdUsuario(14);
        usr.setUsername("cajero.norte");
        SesionManager.setUsuarioActual(usr);

        assertEquals(14, ActorContext.requireSessionUserId("cobro"));
        assertEquals("cajero.norte", ActorContext.requireSessionUsername("cobro"));
    }

    @Test
    @DisplayName("Resuelve id_usuario del actor técnico 'sistema' desde BD y falla si no existe")
    void resuelveActorTecnicoSistema() throws SQLException {
        assertThrows(IllegalStateException.class, () -> ActorContext.resolveSystemActorId(null));

        Connection connConSistema = crearConnSistema(true, 99);
        assertEquals(99, ActorContext.resolveSystemActorId(connConSistema));

        Connection connSinSistema = crearConnSistema(false, 0);
        assertThrows(IllegalStateException.class, () -> ActorContext.resolveSystemActorId(connSinSistema));
    }

    private static Connection crearConnSistema(boolean existe, int id) {
        ResultSet rs = (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> existe;
                    case "getInt" -> id;
                    default -> null;
                });
        PreparedStatement ps = (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> "executeQuery".equals(method.getName()) ? rs : null);
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> "prepareStatement".equals(method.getName()) ? ps : null);
    }
}
