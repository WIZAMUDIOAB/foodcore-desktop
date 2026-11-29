# BASELINE FORENSE — FoodCore ERP (`v5.8.0`)

**Fecha de captura:** `2026-11-26`  
**Rama Git base:** `develop` (`a8def5c Merge pull request #2 from WIZAMUDIOAB/refactor/solid-v5.8.0`)  
**Estado del árbol de trabajo al inicio:** Limpio (`nothing to commit, working tree clean`)  
**Veredicto inicial:** **NO-GO** (bloqueos P0 activos reproducidos)

---

## 1. Entorno y Toolchain Verificados

| Componente | Valor Real Medido |
|---|---|
| Sistema Operativo | Windows 11 (`amd64`) |
| Java Runtime / JDK | OpenJDK `21.0.9` LTS (Eclipse Adoptium) |
| Apache Maven | `3.9.6` (`mvnw.cmd`) |
| Base de Datos MySQL | `127.0.0.1:3306` accesible (`TcpTestSucceeded : True`) |
| Docker | `29.8.0` (nota: Testcontainers reportó `Could not find a valid Docker environment` en Failsafe y realizó fallback automático al esquema local `foodcore_test` vía `MySqlIntegrationTestSupport`) |
| Inventario Java | `404` en `src/main/java` + `122` en `src/test/java` + `1` en `src/main/jpms` = **527 archivos Java** |

---

## 2. Resultados Iniciales de Build, Pruebas y Quality Gates

| Validación | Comando Ejecutado | Resultado | Detalle |
|---|---|---|---|
| Compilación + Checkstyle + SpotBugs | `.\mvnw.cmd -B test-compile checkstyle:check spotbugs:check` | **PASS** (58.9 s) | `0` violaciones Checkstyle; `0` bugs SpotBugs (con `spotbugs-exclude.xml`) |
| Pruebas Unitarias + UI/E2E (Surefire) | `.\mvnw.cmd -B test` | **PASS** (19:07 min) | **396 tests**, `0` failures, `0` errors, `0` skipped |
| Pruebas de Integración (Failsafe) | `.\mvnw.cmd -B failsafe:integration-test failsafe:verify` | **PASS** (08:09 min total con JaCoCo) | **72 tests**, `0` failures, `0` errors, `0` skipped |
| Cobertura JaCoCo (`jacoco:check`) | `.\mvnw.cmd -B jacoco:report jacoco:check` | **PASS** | `523` clases analizadas; gates actuales cumplidos (solo `LINE`, sin reglas `BRANCH`) |

### Cobertura Real Medida en Línea Base (`target/site/jacoco/jacoco.xml`)

| Elemento / Paquete | LINE Cubierta | LINE % | BRANCH Cubierta | BRANCH % | Gate `pom.xml` |
|---|---:|---:|---:|---:|---:|
| **BUNDLE** | `23,053 / 34,605` | **66.62%** | `7,306 / 15,736` | **46.43%** | `63%` LINE |
| `com.foodcore.api` | — | **69.51%** | — | **55.77%** | `65%` LINE |
| `com.foodcore.api.security` | — | **81.61%** | — | **68.73%** | `80%` LINE |
| `com.foodcore.config` | — | **76.69%** | — | **57.50%** | `73%` LINE |
| `com.foodcore.controller` | — | **57.06%** | — | **37.34%** | Sin gate |
| `com.foodcore.controller.dashboard` | — | **78.11%** | — | **54.55%** | `74%` LINE |
| `com.foodcore.controller.menu` | — | **66.07%** | — | **50.00%** | `63%` LINE |
| `com.foodcore.controller.reportes` | — | **91.60%** | — | **76.47%** | `88%` LINE |
| `com.foodcore.controller.venta` | — | **63.17%** | — | **47.81%** | `60%` LINE |
| `com.foodcore.dao` | — | **50.67%** | — | **42.11%** | Sin gate (4 `*DAOImpl` aquí) |
| `com.foodcore.dao.impl` | — | **69.21%** | — | **43.12%** | `66%` LINE |
| `com.foodcore.events` | — | **0.96%** | — | **0.00%** | Sin gate |
| `com.foodcore.offline` | — | **69.14%** | — | **58.22%** | `66%` LINE |
| `com.foodcore.security` | — | **93.01%** | — | **73.93%** | `90%` LINE |
| `com.foodcore.service` | — | **71.16%** | — | **47.62%** | `68%` LINE |
| `com.foodcore.service.api` | — | **100.00%** | — | **94.08%** | `65%` LINE |
| `com.foodcore.service.caja` | — | **99.23%** | — | **77.78%** | `95%` LINE |
| `com.foodcore.service.finanzas` | — | **94.93%** | — | **78.70%** | `90%` LINE |
| `com.foodcore.service.impl` | — | **71.10%** | — | **51.11%** | `68%` LINE |
| `com.foodcore.service.venta` | — | **96.50%** | — | **70.27%** | `92%` LINE |
| `com.foodcore.tx.impl` | — | **87.78%** | — | **95.00%** | `54%` LINE |
| `com.foodcore.util` | — | **72.04%** | — | **50.50%** | Sin gate |

---

## 3. Verificación Forense de Hallazgos vs Estado Real del Código

### Hallazgos verificados con matices importantes respecto a la auditoría:
1. **`F-CONC-007` (`ArqueoCajaController`):** `cargarDatosCaja()` ya utiliza `UiAsyncExecutor.ejecutarAsync(...)` (`L194-238`). Sin embargo, permanecen **síncronos en FXAT**: `handleAbrirTurnoCaja()` (`L366`), `handleAbrirModalGasto()` (`L388` si cache vacía) y el botón `btnGuardar` del modal de gasto (`L439`), además de carecer de descarte de snapshots obsoletos y bloqueo de doble click en apertura/cierre/gasto.
2. **`F-CONC-008` (`CobroModalController`):** `handleConfirmarCobro()` ya envuelve la venta en `UiAsyncExecutor.ejecutarVoidAsync(...)` (`L260-299`), pero carece de guarda atómica `AtomicBoolean` contra doble disparo antes del re-render y no asigna `idempotencyKey` estable por modal abierto.
3. **`F-CONC-016` (`HistorialPreciosController`):** La ruta `handleGuardarAjuste()` **ya está migrada a `UiAsyncExecutor.ejecutarVoidAsync(...)`** (`L206-232`) — el aspecto de threading FXAT se clasifica como **`YA REMEDIADO`**; sin embargo, el fallo silencioso `idEntidad = 1` + `catch (SQLException | RuntimeException ignored)` (`F-ERR-002`, `L208-223`) **sí se reproduce** y permanece P0.
4. **Fallbacks `idUsuario = 1` / `idEntidad = 1`:** Escaneo en `src/main/java` confirma **28 coincidencias** distribuidas en 17 archivos (más `MozoOrderController.java:524` con fallback `: 3`).
5. **`setAutoCommit` manuales:** Confirmadas **5 clases** fuera de `JdbcTransactionManager` (`SyncWorker`, `AnalisisMermasService`, `DeliveryWebhookService`, `DemoDataService`, `AusenciasVacacionesServiceImpl`).
6. **`FlywayMigrationTest`:** `FlywayMigrationTest.java:34-35` aserta exactamente `migrationsExecuted == 25` y `targetSchemaVersion == "25"`; cualquier migración `V26` (p. ej. usuario técnico de sistema) requerirá actualizar esa aserción o coordinación explícita.

---

## 4. Matriz Inicial de Línea Base (Bloqueos P0 y Controles Clave)

| ID | Hallazgo | Prioridad | Estado inicial | Evidencia verificada | Archivos |
|---|---|---|---|---|---|
| F-FIN-001 | Parseo/serialización monetaria en `double` en API Caja/Cobro | P0 | PENDIENTE | `.asDouble(Double.NaN)` L85,131,205; `.doubleValue()` L54-57,106,150-152,264-268 | `CobroApiController.java` |
| F-FIN-002 | Persistencia offline SQLite/MySQL con `getDouble`/`setDouble`/`.doubleValue()` | P0 | PENDIENTE | `getDouble`/`setDouble` L160; `.doubleValue()` L233-234,255-256; DDL `REAL` | `SyncWorker.java`, `LocalDatabaseManager.java` |
| F-FIN-003 | Serialización JSON de pedidos/productos en `double` | P1 | PENDIENTE | `.doubleValue()` L53,67-68,90-91,113-114 | `ApiPedidoJsonMapper.java` |
| F-FIN-007 | Campos `horasTrabajadas` y `horasExtra` en `double` | P0 | PENDIENTE | `private double horasTrabajadas; private double horasExtra;` L16-17 | `Asistencia.java` |
| F-FIN-008 | Cálculo de horas y exportación Excel planilla con `double` | P0 | PENDIENTE | `minutosTotales / 60.0` L141-142; `.doubleValue()` L340-392 | `AsistenciaService.java` |
| F-FIN-009 | Firma JDBC `AsistenciaDAO`/`Impl` en `double` | P0 | PENDIENTE | `registrarSalida(..., double, double)` L20 / `ps.setDouble` L84-85, `rs.getDouble` L240-241 | `AsistenciaDAO.java`, `AsistenciaDAOImpl.java` |
| F-FIN-010 | Acumulador UI de horas en `mapToDouble` | P1 | PENDIENTE | `mapToDouble(Asistencia::getHorasTrabajadas).sum()` L208 | `AsistenciaController.java` |
| F-FIN-011 | Boleta empleado recibe y suma `double` | P1 | PENDIENTE | `mapToDouble` L367-368; `cargarBoletasMensuales(..., double)` L396 | `MiHorarioController.java` |
| F-ERR-002 | `catch` vacío + fallback silencioso `idEntidad = 1` | P0 | PENDIENTE | `int idEntidad = 1;` L208 + `catch (SQLException \| RuntimeException ignored)` L221 | `HistorialPreciosController.java` |
| F-ERR-007 | `catch (SQLException ignored)` en detalles/modificadores de pedido | P0 | PENDIENTE | `catch (SQLException ignored)` L479 en `mapearDetallePedido` | `PedidoDAOImpl.java` |
| F-ERR-029..031 | 3 `catch (SQLException ignored)` silenciosos en `VentaDAOImpl` | P0 | PENDIENTE | L283 (`COMPLETADO`), L337 (`descuento=0`), L347 (`idempotencyKey=null`) | `VentaDAOImpl.java` |
| F-ERR-032..034 | 3 `catch` silenciosos sin log ni alerta en `SyncWorker` | P0/P1 | PENDIENTE | `return 0;` L390,397; `return false;` L521 | `SyncWorker.java` |
| F-ERR-042 | Fallback silencioso a catálogo demo ficticio en POS | P0 | PENDIENTE | `crearProductosDemostracion()` ante excepción L78-81 y helper L215-226 | `VentaCatalogoPresenter.java`, `VentaPosMesasCatalogoHelper.java` |
| F-ERR-043 | `catch (Exception)` amplio envía `NegocioException` a outbox offline | P0 | PENDIENTE | `catch (Exception exNet)` L545 + catálogo demo L203,216 | `MozoOrderController.java` |
| F-ARCH-036 | SQL crudo SQLite mezclado con worker offline | P0 | PENDIENTE | 37 usos `PreparedStatement` en `SyncWorker` | `SyncWorker.java` |
| F-ARCH-041 | 28 fallbacks silenciosos `idUsuario = 1` / `idEntidad = 1` | P0 | PENDIENTE | 28 hits en 17 archivos + `: 3` en `MozoOrderController:524` | 17 archivos `src/main/java` |
| F-CONC-001 | Transacciones manuales `setAutoCommit(false)` en `SyncWorker` | P0 | PENDIENTE | `setAutoCommit(false)` L140,219,415,441 | `SyncWorker.java` |
| F-CONC-002 | Transacción manual `setAutoCommit(false)/(true)` en mermas | P0 | PENDIENTE | `conn.setAutoCommit(false)` L61 / `true` L95 sin lock ni `TransactionManager` | `AnalisisMermasService.java` |
| F-CONC-003 | Transacción manual `setAutoCommit(false)` en webhooks delivery | P0 | PENDIENTE | `conn.setAutoCommit(false)` L245 sin `TransactionManager` ni retry deadlock | `DeliveryWebhookService.java` |
| F-CONC-006 | Consulta N+1 síncrona en `renderizarTarjetasMesas()` en FXAT | P0 | PENDIENTE | `reservasService.buscarReservaProximaParaMesa(numMesa, 60)` dentro de bucle L184 | `SalonMesasController.java` |
| F-CONC-007 | Operaciones síncronas de apertura/gasto y falta de secuencia en caja | P0 | PENDIENTE | `cargarDatosCaja` ya async; apertura L366 y modal gasto L388,439 síncronos | `ArqueoCajaController.java` |
| F-CONC-008 | Protección atómica contra doble cobro e idempotencyKey en modal | P0 | PENDIENTE | Ya usa `UiAsyncExecutor` L260; falta `AtomicBoolean` e `idempotencyKey` modal | `CobroModalController.java` |
| F-CONC-009 | Consultas JDBC síncronas en `cargarPedidoExistente` y `agregarPlato` | P0 | PENDIENTE | `pedidoService.listarDetallesPorPedido`/`calcularTotal` L126,139; `personalizacionService` L299 | `MozoOrderController.java` |
| F-CONC-016 | Threading async en `HistorialPreciosController.handleGuardarAjuste` | P0 | **YA REMEDIADO** | Ya envuelto en `UiAsyncExecutor.ejecutarVoidAsync(...)` L206-232 (queda `F-ERR-002`) | `HistorialPreciosController.java` |
| F-CONC-025 | Idempotencia y protección concurrente en `SyncWorker` | P0 | PENDIENTE | Sin `AtomicBoolean` ni validación garantizada de `idempotencyKey` previa | `SyncWorker.java` |
| F-ARCH-043..045, F-TEST-009, 022 | Controles v1.0 (`super.*`, `AuthService`, `idCaja=1`, `Thread.sleep`, `@Order`) | P2 | **NO REPRODUCIBLE** | Verificado por `ServiceSolidArchitectureTest` y `TestQualityArchitectureTest` en verde | Suites de arquitectura |
