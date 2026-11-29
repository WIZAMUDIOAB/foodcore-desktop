package com.foodcore.controller;

import com.foodcore.model.Pedido;
import com.foodcore.model.ReservaMesa;
import com.foodcore.service.ReservasService;
import com.foodcore.service.SalonService;
import com.foodcore.support.JavaFxTestSupport;
import com.foodcore.service.ImpresoraTermicaService;
import javafx.application.Platform;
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

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica que {@link SalonMesasController} cargue mesas y reservas próximas en una única consulta
 * batch fuera de FXAT, sin N+1 sobre {@code buscarReservaProximaParaMesa} (PR-09 / F-CONC-006).
 */
class SalonMesasAsyncUnitTest {

    @BeforeAll
    static void iniciarFx() throws Exception {
        JavaFxTestSupport.iniciarToolkit();
    }

    @Test
    @DisplayName("PR-09: cargarMesas consulta reservas en lote 1 sola vez fuera de FXAT (sin N+1)")
    void cargaMesasYReservasEnBatchFueraDeFxat() throws Exception {
        AtomicInteger llamadasBatch = new AtomicInteger();
        AtomicInteger llamadasPorMesaN1 = new AtomicInteger();
        AtomicBoolean batchEnFxat = new AtomicBoolean(true);

        SalonService fakeSalon = new SalonService(null) {
            @Override
            public List<Pedido> listarPedidosActivosConConexion() {
                return List.of();
            }
        };

        ReservasService fakeReservas = new ReservasService(null) {
            @Override
            public Optional<ReservaMesa> buscarReservaProximaParaMesa(String numeroMesa, int minutosMargen) {
                llamadasPorMesaN1.incrementAndGet();
                throw new AssertionError("No debe invocar consulta N+1 por mesa: " + numeroMesa);
            }

            @Override
            public Map<String, ReservaMesa> listarReservasProximasPorMesa(int minutosMargen) {
                llamadasBatch.incrementAndGet();
                batchEnFxat.set(Platform.isFxApplicationThread());
                ReservaMesa res = new ReservaMesa();
                res.setNumeroMesa("03");
                res.setHora(LocalTime.of(19, 30));
                return Map.of("03", res);
            }
        };

        AtomicReference<SalonMesasController> ctrlRef = new AtomicReference<>();
        JavaFxTestSupport.runOnFxThreadAndWait(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/foodcore/view/SalonMesasView.fxml"));
                loader.setControllerFactory(type ->
                        new SalonMesasController(fakeSalon, fakeReservas, new ImpresoraTermicaService()));
                Parent root = loader.load();
                new Scene(root, 1024, 720);
                ctrlRef.set(loader.getController());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        FlowPane flow = ctrlRef.get().getFlowMesas();
        JavaFxTestSupport.awaitCondition(
                () -> llamadasBatch.get() >= 1
                        && flow != null
                        && flow.getChildren().size() == 12
                        && contieneBadgeReservada(flow),
                5L,
                "SalonMesasController debe renderizar las 12 mesas con la reserva batch de Mesa 03");

        assertEquals(1, llamadasBatch.get(), "Debe ejecutar exactamente 1 consulta batch de reservas");
        assertEquals(0, llamadasPorMesaN1.get(), "No debe realizar consultas N+1 por mesa");
        assertTrue(!batchEnFxat.get(), "La carga de reservas batch debe ejecutarse fuera de FXAT");
    }

    private static boolean contieneBadgeReservada(FlowPane flow) {
        for (var node : flow.getChildren()) {
            if (node instanceof Button btn && btn.getGraphic() instanceof VBox box) {
                for (var child : box.getChildren()) {
                    if (child instanceof Label lbl && lbl.getText() != null
                            && lbl.getText().contains("RESERVADA 19:30")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
