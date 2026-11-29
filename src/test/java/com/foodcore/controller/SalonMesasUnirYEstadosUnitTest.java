package com.foodcore.controller;

import com.foodcore.model.MesaUnion;
import com.foodcore.model.Pedido;
import com.foodcore.model.ReservaMesa;
import com.foodcore.security.AutorizacionService;
import com.foodcore.service.ImpresoraTermicaService;
import com.foodcore.service.PromocionService;
import com.foodcore.service.ReservasService;
import com.foodcore.service.SalonService;
import com.foodcore.support.JavaFxTestSupport;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SalonMesasUnirYEstadosUnitTest {

    @BeforeAll
    static void iniciarFx() {
        JavaFxTestSupport.iniciarToolkit();
    }

    @Test
    @DisplayName("Renderiza mesa unida secundaria, mesa sentada y mesa reservada con sus estados exactos")
    void renderizaMesasUnidasYSentadasComoOcupadasYReservada() throws Exception {
        Pedido pedidoMesa01 = new Pedido(55, 1, null, "01", "ABIERTO", new BigDecimal("65.00"));
        MesaUnion union01a02 = new MesaUnion(1L, 2L, 55);
        union01a02.setNumeroMesaPrincipal("01");
        union01a02.setNumeroMesaSecundaria("02");

        ReservaMesa reservaMesa04 = new ReservaMesa(4L, "Sofía Castro", "999000111",
                LocalDate.of(2026, 6, 15), LocalTime.of(20, 0), 4, "");
        reservaMesa04.setNumeroMesa("04");
        reservaMesa04.setEstado("CONFIRMADA");

        SalonService fakeSalon = new SalonService() {
            @Override
            public List<Pedido> listarPedidosActivosConConexion() {
                return List.of(pedidoMesa01);
            }

            @Override
            public List<MesaUnion> listarUnionesActivas() {
                return List.of(union01a02);
            }

            @Override
            public Map<String, String> obtenerEstadoTodasMesas() {
                return Map.of("01", "OCUPADA", "02", "OCUPADA", "03", "OCUPADA", "04", "RESERVADA");
            }

            @Override
            public Map<String, Integer> obtenerCapacidadesMesas() {
                return Map.of("01", 4, "02", 4, "03", 6, "04", 4);
            }
        };

        ReservasService fakeReservas = new ReservasService() {
            @Override
            public Map<String, ReservaMesa> listarReservasProximasPorMesa(int minutosMargen) {
                return Map.of("04", reservaMesa04);
            }

            @Override
            public Map<String, ReservaMesa> listarReservasVigentesHoyPorMesa() {
                return Map.of("04", reservaMesa04);
            }
        };

        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/SalonMesasView.fxml"));
                loader.setControllerFactory(type -> new SalonMesasController(
                        fakeSalon,
                        fakeReservas,
                        new ImpresoraTermicaService(new AutorizacionService(), null),
                        new PromocionService()));
                Parent root = loader.load();
                new Scene(root, 1366, 768);
                root.applyCss();
                root.layout();
                SalonMesasController ctrl = loader.getController();
                ctrl.cargarMesasSincrono();

                FlowPane flow = buscarPorId(root, "flowMesas", FlowPane.class);
                assertNotNull(flow);
                assertEquals(12, flow.getChildren().size());

                Button card01 = (Button) flow.getChildren().get(0);
                Button card02 = (Button) flow.getChildren().get(1);
                Button card03 = (Button) flow.getChildren().get(2);
                Button card04 = (Button) flow.getChildren().get(3);

                assertTrue(card01.getStyleClass().contains("mesa-card-ocupada"));
                assertTrue(textosEnTarjeta(card01).contains("OCUPADA"));
                assertTrue(textosEnTarjeta(card01).stream().anyMatch(t -> t.contains("+ Mesa 02")));

                assertTrue(card02.getStyleClass().contains("mesa-card-ocupada"));
                assertTrue(textosEnTarjeta(card02).contains("OCUPADA"));
                assertTrue(textosEnTarjeta(card02).contains("Unida a Mesa 01"));
                assertTrue(textosEnTarjeta(card02).contains("Cuenta: S/ 65.00"));

                assertTrue(card03.getStyleClass().contains("mesa-card-ocupada"));
                assertTrue(textosEnTarjeta(card03).contains("OCUPADA"));
                assertTrue(textosEnTarjeta(card03).stream().anyMatch(t -> t.contains("Comensales sentados")));

                assertTrue(card04.getStyleClass().contains("mesa-card-reservada"));
                assertTrue(textosEnTarjeta(card04).stream().anyMatch(t -> t.contains("RESERVADA")));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static List<String> textosEnTarjeta(Button card) {
        VBox box = (VBox) card.getGraphic();
        return box.getChildren().stream()
                .filter(Label.class::isInstance)
                .map(l -> ((Label) l).getText())
                .toList();
    }

    private static <T> T buscarPorId(javafx.scene.Node root, String id, Class<T> type) {
        if (root == null) {
            return null;
        }
        if (id.equals(root.getId()) && type.isInstance(root)) {
            return type.cast(root);
        }
        if (root instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) {
            T hit = buscarPorId(sp.getContent(), id, type);
            if (hit != null) {
                return hit;
            }
        }
        if (root instanceof Parent parent) {
            for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
                T hit = buscarPorId(child, id, type);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }
}
