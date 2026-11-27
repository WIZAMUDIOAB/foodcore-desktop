# MATRIZ MAESTRA DE HALLAZGOS — FoodCore ERP

Estados permitidos: `PENDIENTE`, `EN ANÁLISIS`, `EN IMPLEMENTACIÓN`, `IMPLEMENTADO`, `VALIDADO`, `YA REMEDIADO`, `NO REPRODUCIBLE`, `BLOQUEADO`.

## Ola 3 — Bloqueos P0 y P1 Asociados Directos

| ID | Prioridad | Hallazgo | Estado | Solución | Tests | Evidencia | Riesgo residual |
|---|---|---|---|---|---|---|---|
| F-FIN-001 | P0 | Parseo/serialización monetaria con `double` en `CobroApiController` | VALIDADO | PR-01 (`ca04ab0`): creado `JsonMoneyParser` y migrado `CobroApiController` a `BigDecimal` escala 2 | `CobroApiControllerPrecisionTest`, `RestControllersDecompositionTest` | `CobroApiController.java`, `JsonMoneyParser.java` | Bajo |
| F-FIN-002 | P0 | Persistencia offline con `getDouble`/`setDouble`/`.doubleValue()` en `SyncWorker` | VALIDADO | PR-02 (`8b1e5b0`): creado `SqliteMoneyCodec`, columnas monetarias `TEXT` en `LocalDatabaseManager`, refactor `SyncWorker` | `SyncWorkerPrecisionAndErrorTest`, `SyncWorkerIdempotencyIT` | `SyncWorker.java`, `SqliteMoneyCodec.java`, `LocalDatabaseManager.java` | Bajo |
| F-FIN-003 | P1 | Serialización JSON de precios/subtotales con `doubleValue` en `ApiPedidoJsonMapper` | VALIDADO | PR-03 (`ca04ab0`): eliminado `doubleValue` en serialización JSON usando nodos `BigDecimal` | `ApiPedidoJsonMapperPrecisionTest` | `ApiPedidoJsonMapper.java` | Bajo |
| F-FIN-007 | P0 | `horasTrabajadas` y `horasExtra` en `double` en `Asistencia` | VALIDADO | PR-04 (`bb04738`): campos, getters y setters migrados a `BigDecimal` (`HALF_UP`, escala 2) | `AsistenciaPrecisionBigDecimalTest`, `AsistenciaDAOImplIT` | `Asistencia.java` | Bajo |
| F-FIN-008 | P0 | Cálculo de horas (`60.0`) y Excel POI con `double` en `AsistenciaService` | VALIDADO | PR-04 (`bb04738`): cálculo exacto `BigDecimal` y creación de `ExcelMoneyCellWriter.writeMoney` | `AsistenciaPrecisionBigDecimalTest`, `SpecFoodcoreV20Subfase4BTest` | `AsistenciaService.java`, `ExcelMoneyCellWriter.java` | Bajo |
| F-FIN-009 | P0 | Contrato JDBC `AsistenciaDAO`/`AsistenciaDAOImpl` en `double` | VALIDADO | PR-04 (`bb04738`): firmas JDBC y `PreparedStatement`/`ResultSet` en `BigDecimal` | `AsistenciaDAOImplIT`, `HardeningFinanceIntegrityTest` | `AsistenciaDAO.java`, `AsistenciaDAOImpl.java` | Bajo |
| F-FIN-010 | P1 | Suma de horas con `mapToDouble` en `AsistenciaController` | VALIDADO | PR-04 (`bb04738`): suma acumulada con `BigDecimal.add` | `AsistenciaPrecisionBigDecimalTest`, `ControllerThreadingArchitectureTest` | `AsistenciaController.java` | Bajo |
| F-FIN-011 | P1 | Boletas calculadas con `double horasExtrasMes` en `MiHorarioController` | VALIDADO | PR-04 (`bb04738`): parámetro y suma de boleta mensual en `BigDecimal` | `AsistenciaPrecisionBigDecimalTest` | `MiHorarioController.java` | Bajo |
| F-ERR-002 | P0 | `catch` vacío + fallback silencioso `idEntidad = 1` en `HistorialPreciosController` | VALIDADO | PR-05 (`e74c7e9`) + PR-06 (`ae97c37`): lookup explícito en `CatalogoPreciosData` y logging/error sin `idEntidad = 1` | `HistorialPreciosControllerErrorTest` | `HistorialPreciosController.java` | Bajo |
| F-ERR-007 | P0 | `catch (SQLException ignored)` en detalles/modificadores en `PedidoDAOImpl` | VALIDADO | PR-05 (`e74c7e9`): uso de `ResultSetColumnHelper` y propagación real de errores SQL | `ResultSetColumnHelperTest`, `OpsAvanzadasVariantesModificadoresIT` | `PedidoDAOImpl.java`, `ResultSetColumnHelper.java` | Bajo |
| F-ERR-029 | P0 | `catch (SQLException ignored)` asume `COMPLETADO` en `VentaDAOImpl` | VALIDADO | PR-05 (`e74c7e9`): lectura segura de columna opcional con `ResultSetColumnHelper` sin inventar estado | `ResultSetColumnHelperTest`, `VentaDAOImplTest` | `VentaDAOImpl.java` | Bajo |
| F-ERR-030 | P0 | `catch (SQLException ignored)` asume `descuento = 0` en `VentaDAOImpl` | VALIDADO | PR-05 (`e74c7e9`): lectura explícita mediante `ResultSetColumnHelper.getBigDecimalIfPresent` | `ResultSetColumnHelperTest`, `VentaDAOImplTest` | `VentaDAOImpl.java` | Bajo |
| F-ERR-031 | P0 | `catch (SQLException ignored)` oculta fallo de `idempotency_key` en `VentaDAOImpl` | VALIDADO | PR-05 (`e74c7e9`): uso de `ResultSetColumnHelper.getStringIfPresent` y propagación SQL | `ResultSetColumnHelperTest`, `VentaDAOImplTest` | `VentaDAOImpl.java` | Bajo |
| F-ERR-032 | P0 | `catch (SQLException e)` silencioso retorna `0` en `SyncWorker.contarPedidosPendientes` | VALIDADO | PR-02 (`8b1e5b0`): logging explícito + propagación de alerta mediante `SqliteOutboxRepository` | `SyncWorkerPrecisionAndErrorTest`, `SyncWorkerIdempotencyIT` | `SyncWorker.java`, `SqliteOutboxRepository.java` | Bajo |
| F-ERR-033 | P0 | `catch (Exception e)` silencioso retorna `0` en `SyncWorker.contarPedidosPendientes` | VALIDADO | PR-02 (`8b1e5b0`): eliminación de supresión silenciosa y notificación de error al listener | `SyncWorkerPrecisionAndErrorTest` | `SyncWorker.java` | Bajo |
| F-ERR-034 | P1 | `catch (Exception e)` silencioso sin log en `SyncWorker.verificarConectividadServidor` | VALIDADO | PR-02 (`8b1e5b0`): logging `WARNING` explícito con detalle de conectividad | `SyncWorkerPrecisionAndErrorTest` | `SyncWorker.java` | Bajo |
| F-ERR-042 | P0 | Fallback silencioso a catálogo demo ficticio en POS | VALIDADO | PR-05 (`e74c7e9`): catálogos demo acotados estrictamente a `ApiState.isDemoFallbackEnabled()` | `VentaCoordinatorsUnitTest`, `MozoOrderOfflineFallbackTest` | `VentaCatalogoPresenter.java`, `VentaPosMesasCatalogoHelper.java`, `MozoOrderController.java` | Bajo |
| F-ERR-043 | P0 | `catch (Exception)` amplio enruta `NegocioException` a outbox offline | VALIDADO | PR-05 (`e74c7e9`): `MozoOrderController.esErrorDeConectividad(Throwable)` separa errores de red de reglas de negocio | `MozoOrderOfflineFallbackTest` | `MozoOrderController.java` | Bajo |
| F-ARCH-036 | P0 | 37 usos SQL crudo mezclados en `SyncWorker` | VALIDADO | PR-02 (`8b1e5b0`): extraídos `SqliteOutboxRepository`, `SqliteTransactionTemplate` y `SqliteMoneyCodec` | `SyncWorkerPrecisionAndErrorTest`, `SyncWorkerIdempotencyIT` | `SyncWorker.java`, `SqliteOutboxRepository.java`, `SqliteTransactionTemplate.java` | Bajo |
| F-ARCH-041 | P0 | 28 fallbacks silenciosos `idUsuario = 1` / `idEntidad = 1` | VALIDADO | PR-06 (`ae97c37`): migración `V26__usuario_tecnico_sistema.sql` + `ActorContext` en 17+ archivos | `ActorContextValidationTest`, `FlywayMigrationTest` (416 Surefire + 76 Failsafe) | `V26__usuario_tecnico_sistema.sql`, `ActorContext.java` y 17 clases | Bajo |
| F-CONC-001 | P0 | 4 bloques `setAutoCommit(false)` manuales fuera de gestor transaccional en `SyncWorker` | VALIDADO | PR-02 (`8b1e5b0`): centralizado en `SqliteTransactionTemplate` con rollback y restauración garantizada | `SyncWorkerPrecisionAndErrorTest`, `SyncWorkerIdempotencyIT` | `SyncWorker.java`, `SqliteTransactionTemplate.java` | Bajo |
| F-CONC-002 | P0 | `setAutoCommit(false)/(true)` manual sin lock en `AnalisisMermasService` | VALIDADO | PR-07 (`d73b7d7`): centralizado en `TransactionManager` con `insumoDAO.lockearPorIds` | `AnalisisMermasConcurrencyIT`, `SpecFoodcoreV20Subfase4CTest` | `AnalisisMermasService.java`, `AppContainer.java` | Bajo |
| F-CONC-003 | P0 | `setAutoCommit(false)` manual sin retry deadlock en `DeliveryWebhookService` | VALIDADO | PR-08 (`c76440a`): centralizado en `TransactionManager` + recuperación concurrente `1062`/`23000` | `DeliveryWebhookIdempotencyIT`, `SpecFoodcoreV20Subfase4DTest` | `DeliveryWebhookService.java`, `AppContainer.java` | Bajo |
| F-CONC-006 | P0 | Consulta N+1 síncrona en FXAT dentro de `SalonMesasController.renderizarTarjetasMesas` | VALIDADO | PR-09 (`a41c3ac`): consulta batch `listarReservasProximasPorMesa` ejecutada en `UiAsyncExecutor` | `SalonMesasAsyncUnitTest`, `ControllerThreadingArchitectureTest` | `SalonMesasController.java`, `ReservasService.java`, `ReservaDAO.java`, `ReservaDAOImpl.java` | Bajo |
| F-CONC-007 | P0 | Rutas síncronas en `ArqueoCajaController` (apertura y gasto en FXAT) | VALIDADO | PR-10 (`1cb83d3`): apertura de turno, carga de categorías y registro de gasto migrados a `UiAsyncExecutor` con `AtomicBoolean` | `ArqueoCajaAsyncUnitTest`, `ControllerThreadingArchitectureTest` | `ArqueoCajaController.java` | Bajo |
| F-CONC-008 | P0 | Guarda atómica doble envío e idempotencyKey modal en `CobroModalController` | VALIDADO | PR-11 (`2968f43`): añadidos `AtomicBoolean cobroEnCurso` e `idempotencyKeyModal` estable por apertura/reintento | `CobroModalDoubleSubmitTest`, `VentaPOSViewTest` | `CobroModalController.java` | Bajo |
| F-CONC-009 | P0 | Llamadas JDBC síncronas en `MozoOrderController` (`cargarPedidoExistente`, `agregarPlato`) | VALIDADO | PR-12 (`a1fe213`): `cargarPedidoExistenteAsync`, `agregarPlatoAsync` y `AtomicBoolean envioComandaEnCurso` | `MozoOrderAsyncUnitTest`, `MozoOrderOfflineFallbackTest`, `SalonMesasController.java` | `MozoOrderController.java`, `SalonMesasController.java` | Bajo |
| F-CONC-016 | P0 | Threading FXAT en `HistorialPreciosController.handleGuardarAjuste` | YA REMEDIADO | Ya ejecutado vía `UiAsyncExecutor.ejecutarVoidAsync` | Suite UI existente | `HistorialPreciosController.java:206-232` | Bajo |
| F-CONC-025 | P0 | Idempotencia y concurrencia en `SyncWorker` | VALIDADO | PR-02 (`8b1e5b0`): `SqliteOutboxRepository` + clave idempotente y constructor privado controlado | `SyncWorkerIdempotencyIT`, `SyncWorkerPrecisionAndErrorTest` | `SyncWorker.java`, `SqliteOutboxRepository.java` | Bajo |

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
