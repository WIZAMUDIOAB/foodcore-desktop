# MATRIZ MAESTRA DE HALLAZGOS — FoodCore ERP

Estados permitidos: `PENDIENTE`, `EN ANÁLISIS`, `EN IMPLEMENTACIÓN`, `IMPLEMENTADO`, `VALIDADO`, `YA REMEDIADO`, `NO REPRODUCIBLE`, `BLOQUEADO`.

## Ola 3 — Bloqueos P0 y P1 Asociados Directos

| ID | Prioridad | Hallazgo | Estado | Solución | Tests | Evidencia | Riesgo residual |
|---|---|---|---|---|---|---|---|
| F-FIN-001 | P0 | Parseo/serialización monetaria con `double` en `CobroApiController` | PENDIENTE | — | — | `CobroApiController.java:54-57,85,131,205,264-268` | Alto |
| F-FIN-002 | P0 | Persistencia offline con `getDouble`/`setDouble`/`.doubleValue()` en `SyncWorker` | PENDIENTE | — | — | `SyncWorker.java:160,233-234,255-256` | Alto |
| F-FIN-003 | P1 | Serialización JSON de precios/subtotales con `doubleValue` en `ApiPedidoJsonMapper` | PENDIENTE | — | — | `ApiPedidoJsonMapper.java:53,67-68,90-91,113-114` | Medio |
| F-FIN-007 | P0 | `horasTrabajadas` y `horasExtra` en `double` en `Asistencia` | PENDIENTE | — | — | `Asistencia.java:16-17,126-139` | Alto |
| F-FIN-008 | P0 | Cálculo de horas (`60.0`) y Excel POI con `double` en `AsistenciaService` | PENDIENTE | — | — | `AsistenciaService.java:141-142,340-392` | Alto |
| F-FIN-009 | P0 | Contrato JDBC `AsistenciaDAO`/`AsistenciaDAOImpl` en `double` | PENDIENTE | — | — | `AsistenciaDAO.java:20`, `AsistenciaDAOImpl.java:78,84-85,240-241` | Alto |
| F-FIN-010 | P1 | Suma de horas con `mapToDouble` en `AsistenciaController` | PENDIENTE | — | — | `AsistenciaController.java:208` | Medio |
| F-FIN-011 | P1 | Boletas calculadas con `double horasExtrasMes` en `MiHorarioController` | PENDIENTE | — | — | `MiHorarioController.java:367-368,396` | Medio |
| F-ERR-002 | P0 | `catch` vacío + fallback silencioso `idEntidad = 1` en `HistorialPreciosController` | PENDIENTE | — | — | `HistorialPreciosController.java:208,221` | Alto |
| F-ERR-007 | P0 | `catch (SQLException ignored)` en detalles/modificadores en `PedidoDAOImpl` | PENDIENTE | — | — | `PedidoDAOImpl.java:479` | Alto |
| F-ERR-029 | P0 | `catch (SQLException ignored)` asume `COMPLETADO` en `VentaDAOImpl` | PENDIENTE | — | — | `VentaDAOImpl.java:283` | Alto |
| F-ERR-030 | P0 | `catch (SQLException ignored)` asume `descuento = 0` en `VentaDAOImpl` | PENDIENTE | — | — | `VentaDAOImpl.java:337` | Alto |
| F-ERR-031 | P0 | `catch (SQLException ignored)` oculta fallo de `idempotency_key` en `VentaDAOImpl` | PENDIENTE | — | — | `VentaDAOImpl.java:347` | Alto |
| F-ERR-032 | P0 | `catch (SQLException e)` silencioso retorna `0` en `SyncWorker.contarPedidosPendientes` | PENDIENTE | — | — | `SyncWorker.java:390` | Alto |
| F-ERR-033 | P0 | `catch (Exception e)` silencioso retorna `0` en `SyncWorker.contarPedidosPendientes` | PENDIENTE | — | — | `SyncWorker.java:397` | Alto |
| F-ERR-034 | P1 | `catch (Exception e)` silencioso sin log en `SyncWorker.verificarConectividadServidor` | PENDIENTE | — | — | `SyncWorker.java:521` | Medio |
| F-ERR-042 | P0 | Fallback silencioso a catálogo demo ficticio en POS | PENDIENTE | — | — | `VentaCatalogoPresenter.java:78-81`, `VentaPosMesasCatalogoHelper.java:215-226` | Alto |
| F-ERR-043 | P0 | `catch (Exception)` amplio enruta `NegocioException` a outbox offline | PENDIENTE | — | — | `MozoOrderController.java:545` | Alto |
| F-ARCH-036 | P0 | 37 usos SQL crudo mezclados en `SyncWorker` | PENDIENTE | — | — | `SyncWorker.java:16-455` | Alto |
| F-ARCH-041 | P0 | 28 fallbacks silenciosos `idUsuario = 1` / `idEntidad = 1` | PENDIENTE | — | — | 17 archivos `src/main/java` | Alto |
| F-CONC-001 | P0 | 4 bloques `setAutoCommit(false)` manuales fuera de gestor transaccional en `SyncWorker` | PENDIENTE | — | — | `SyncWorker.java:140,219,415,441` | Alto |
| F-CONC-002 | P0 | `setAutoCommit(false)/(true)` manual sin lock en `AnalisisMermasService` | PENDIENTE | — | — | `AnalisisMermasService.java:61,95` | Alto |
| F-CONC-003 | P0 | `setAutoCommit(false)` manual sin retry deadlock en `DeliveryWebhookService` | PENDIENTE | — | — | `DeliveryWebhookService.java:245,340` | Alto |
| F-CONC-006 | P0 | Consulta N+1 síncrona en FXAT dentro de `SalonMesasController.renderizarTarjetasMesas` | PENDIENTE | — | — | `SalonMesasController.java:184` | Alto |
| F-CONC-007 | P0 | Rutas síncronas en `ArqueoCajaController` (apertura y gasto en FXAT) | PENDIENTE | — | — | `ArqueoCajaController.java:366,388,439` | Alto |
| F-CONC-008 | P0 | Guarda atómica doble envío e idempotencyKey modal en `CobroModalController` | PENDIENTE | — | — | `CobroModalController.java:255-299` | Alto |
| F-CONC-009 | P0 | Llamadas JDBC síncronas en `MozoOrderController` (`cargarPedidoExistente`, `agregarPlato`) | PENDIENTE | — | — | `MozoOrderController.java:126,139,299` | Alto |
| F-CONC-016 | P0 | Threading FXAT en `HistorialPreciosController.handleGuardarAjuste` | YA REMEDIADO | Ya ejecutado vía `UiAsyncExecutor.ejecutarVoidAsync` | Suite UI existente | `HistorialPreciosController.java:206-232` | Bajo |
| F-CONC-025 | P0 | Idempotencia y concurrencia en `SyncWorker` | PENDIENTE | — | — | `SyncWorker.java:213-382` | Alto |

## Ola 4 — Arquitectura, Ciclos, SQL Crudo y Concurrencia Secundaria (P1)

| ID | Prioridad | Hallazgo | Estado | Solución | Tests | Evidencia | Riesgo residual |
|---|---|---|---|---|---|---|---|
| F-FIN-005 | P1 | KPIs financieros API en `.doubleValue()` (`api/ReportesController`) | PENDIENTE | — | — | `api/ReportesController.java:154,156,205,236,285` | Medio |
| F-FIN-013 | P1 | 12 `.doubleValue()` en `ExportacionContableService` | PENDIENTE | — | — | `ExportacionContableService.java:134-136,150-151` | Medio |
| F-ERR-003..006,008..009,011,019..024,026..028 | P1/P2 | `catch (SQLException ignored)` en DAOs (`Combo`, `Pedido`, `Usuario`, `Producto`, `Cliente`) | PENDIENTE | — | — | Ver Anexo B del checklist forense | Medio |
| F-ERR-016 | P1 | `catch (SQLException ignored)` restaurando `autoCommit` en `JdbcTransactionManager` | PENDIENTE | — | — | `JdbcTransactionManager.java:136` | Medio |
| F-ERR-035..039,041 | P1 | `catch` silenciosos en `CuentasPorPagarService`, `FidelizacionService`, `PromocionService`, `RolGestionService` | PENDIENTE | — | — | Ver Anexo B | Medio |
| F-ARCH-001..012 | P1 | 12 ciclos elementales de clases en 3 SCCs (`api`, `KDS`, `Alerta/Monitor`) | PENDIENTE | — | — | §6.1 del checklist forense | Medio |
| F-ARCH-013 | P1 | SCC masivo de 25 paquetes (12 pares bidireccionales directos) | PENDIENTE | — | — | §6.2 del checklist forense | Alto |
| F-ARCH-016..032 | P1/P2 | 17 servicios en `service/**` con `PreparedStatement` directo | PENDIENTE | — | — | §5.3 del checklist forense | Medio |
| F-ARCH-033,034,037,038 | P1/P2 | SQL crudo en `api/ReportesController`, `TokenBlacklistService`, `OutboxRepository`, `TerminalAuthService` | PENDIENTE | — | — | §5.3 del checklist forense | Medio |
| F-ARCH-039 | P1 | Campos estáticos mutables / singletons globales en 10 clases | PENDIENTE | — | — | §5.3 del checklist forense | Medio |
| F-ARCH-040 | P1 | 4 `*DAOImpl` mal ubicadas en `com.foodcore.dao` | PENDIENTE | — | — | `CategoriaDAOImpl`, `ProductoDAOImpl`, `RecetaDAOImpl`, `ReporteDAOImpl` | Medio |
| F-CONC-004..005 | P1 | `setAutoCommit(false)` manual en `DemoDataService` y `AusenciasVacacionesServiceImpl` | PENDIENTE | — | — | `DemoDataService.java:84,129`, `AusenciasVacacionesServiceImpl.java:131` | Medio |
| F-CONC-010..014,018..023 | P1 | Rutas síncronas en controladores secundarios y guardrail superficial | PENDIENTE | — | — | `ControllerThreadingArchitectureTest.java:181` y 22 controladores | Medio |
| F-TEST-002,008 | P1 | Gate `tx.impl` bajo (`0.54`) y guardrail method-level pendiente | PENDIENTE | — | — | `pom.xml:342`, `ControllerThreadingArchitectureTest.java:181` | Medio |

## Ola 5 — Cobertura, Reloj Determinista, Gates y Controles P2

| ID | Prioridad | Hallazgo | Estado | Solución | Tests | Evidencia | Riesgo residual |
|---|---|---|---|---|---|---|---|
| F-FIN-004,006,012,014..020 | P2 | Usos menores/secundarios de `double`/`.doubleValue()` en API/POI/Charts | PENDIENTE | — | — | §5.1 del checklist forense | Bajo |
| F-ERR-001,010,012..015,017..018,025,040 | P2 | `catch` vacíos/silenciosos menores | PENDIENTE | — | — | §5.2 del checklist forense | Bajo |
| F-ARCH-035,042 | P2 | Migración versionada SQLite y eliminación hook `ForTest` en `ConfiguracionFidelizacion` | PENDIENTE | — | — | `LocalDatabaseManager.java`, `ConfiguracionFidelizacion.java:72-86` | Bajo |
| F-ARCH-043..045, F-TEST-009,022 | P2 | Controles v1.0 (`super.*`, `AuthService`, `idCaja=1`, `Thread.sleep`, `@Order`) | NO REPRODUCIBLE | Verificados ausentes en código `v5.8.0` | `ServiceSolidArchitectureTest`, `TestQualityArchitectureTest` | 0 coincidencias en `src/` | Nulo |
| F-TEST-001,003..007 | P1/P2 | Enforcer Java 21, README, JaCoCo `BRANCH`, metas ampliadas y renombrado `*IT.java` | PENDIENTE | — | — | `pom.xml`, `README.md:10` | Bajo |
| F-TEST-010..014 | P1/P2 | 55 `LocalDate.now()` y 39 `LocalDateTime.now()` en tests | PENDIENTE | — | — | 19 y 17 archivos en `src/test/java` | Medio |
| F-TEST-023..039 | P1/P2 | 51 servicios concretos sin test dedicado (16 ZERO_TESTS + 35 indirectos) | PENDIENTE | — | — | Anexo E del checklist forense | Medio |
