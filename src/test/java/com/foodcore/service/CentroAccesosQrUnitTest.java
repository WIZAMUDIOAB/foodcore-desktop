package com.foodcore.service;

import com.foodcore.dao.ProductoDAO;
import com.foodcore.model.Producto;
import com.foodcore.service.MenuQrService.CanalAccesoMovil;
import com.foodcore.service.MenuQrService.ProtocoloLan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CentroAccesosQrUnitTest {

    @AfterEach
    void limpiarTunel() {
        TunnelService.limpiarEstadoParaPruebas();
    }

    @Test
    @DisplayName("Construye enlaces HTTP 8080 por defecto para los 4 canales y aisla el túnel solo al menú público")
    void construyeUrlsUnificadasParaTodosLosCanales() {
        TunnelService.establecerUrlPublicaManual("https://demo-foodcore.trycloudflare.com");

        assertEquals(
                "https://demo-foodcore.trycloudflare.com/api/public/menu-digital",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.MENU_CLIENTES, "192.168.18.25", ProtocoloLan.HTTP_8080, true));
        assertEquals(
                "http://192.168.18.25:8080/api/public/menu-digital",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.MENU_CLIENTES, "192.168.18.25", ProtocoloLan.HTTP_8080, false));
        assertEquals(
                "https://192.168.18.25:8443/api/public/menu-digital",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.MENU_CLIENTES, "192.168.18.25", ProtocoloLan.HTTPS_8443, false));

        // Los módulos operativos internos no usan Cloudflare Tunnel sino la IP LAN seleccionada
        assertEquals(
                "http://192.168.18.25:8080/mozo/",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.APP_MOZO, "192.168.18.25", ProtocoloLan.HTTP_8080, true));
        assertEquals(
                "http://192.168.18.25:8080/dashboard/",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.DASHBOARD_ADMIN, "192.168.18.25", ProtocoloLan.HTTP_8080, true));
        assertEquals(
                "https://192.168.18.25:8443/kds/",
                MenuQrService.construirUrlAcceso(CanalAccesoMovil.COCINA_KDS, "192.168.18.25", ProtocoloLan.HTTPS_8443, true));

        BufferedImage qr = new MenuQrService(stubProductos(List.of()))
                .generarCodigoQr("http://192.168.18.25:8080/mozo/", 240, 240);
        assertNotNull(qr);
        assertEquals(240, qr.getWidth());
    }

    @Test
    @DisplayName("Renderiza fotos reales de platillos en el menú digital y rechaza rutas inseguras")
    void renderizaFotosRealesEnMenuDigitalHtml() throws Exception {
        assertEquals("/uploads/platillos/lomo-saltado.jpg",
                MenuQrService.resolverUrlImagenPublica(crearProducto("Lomo Saltado", "uploads/platillos/lomo-saltado.jpg")));
        assertEquals("/uploads/platillos/ceviche.png",
                MenuQrService.resolverUrlImagenPublica(crearProducto("Ceviche", "ceviche.png")));
        assertEquals("",
                MenuQrService.resolverUrlImagenPublica(crearProducto("Inseguro", "../../etc/passwd.png")));

        Producto conFoto = crearProducto("Hamburguesa Royal", "/uploads/platillos/royal.webp");
        Producto sinFoto = crearProducto("Agua Mineral", "");

        MenuQrService service = new MenuQrService(stubProductos(List.of(conFoto, sinFoto)));
        String html = service.construirMenuDigitalHtmlDinamico();

        assertTrue(html.contains("<img class=\"dish-photo parallax-img\" src=\"/uploads/platillos/royal.webp\""));
        assertTrue(html.contains("<div class=\"dish-fallback parallax-img\""));
        assertFalse(html.contains("../../"));
    }

    private static Producto crearProducto(String nombre, String imagenUrl) {
        Producto p = new Producto();
        p.setIdProducto(1);
        p.setNombre(nombre);
        p.setDescripcion("Preparación especial");
        p.setPrecioVenta(new BigDecimal("25.00"));
        p.setImagenUrl(imagenUrl);
        p.setDisponible(true);
        return p;
    }

    private static ProductoDAO stubProductos(List<Producto> lista) {
        return (ProductoDAO) Proxy.newProxyInstance(
                ProductoDAO.class.getClassLoader(),
                new Class<?>[]{ProductoDAO.class},
                (proxy, method, args) -> List.class.isAssignableFrom(method.getReturnType()) ? lista : null);
    }
}
