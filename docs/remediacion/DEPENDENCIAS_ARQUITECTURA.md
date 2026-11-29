# DEPENDENCIAS Y ARQUITECTURA RESULTANTE — FoodCore ERP (`v5.8.0`)

**Rama verificada:** `develop`  
**Guardrails activos:** [PackageDependencyArchitectureTest.java](file:///C:/Users/HP/.gemini/antigravity/scratch/foodcore-erp-desktop/src/test/java/com/foodcore/architecture/PackageDependencyArchitectureTest.java), [ServiceSolidArchitectureTest.java](file:///C:/Users/HP/.gemini/antigravity/scratch/foodcore-erp-desktop/src/test/java/com/foodcore/service/ServiceSolidArchitectureTest.java), [ControllerThreadingArchitectureTest.java](file:///C:/Users/HP/.gemini/antigravity/scratch/foodcore-erp-desktop/src/test/java/com/foodcore/controller/ControllerThreadingArchitectureTest.java), [TestQualityArchitectureTest.java](file:///C:/Users/HP/.gemini/antigravity/scratch/foodcore-erp-desktop/src/test/java/com/foodcore/service/TestQualityArchitectureTest.java)

---

## 1. Comparativa Estructural: Línea Base vs Estado Final

| Dimensión Arquitectónica | Línea Base (`a8def5c`) | Estado Final (`develop`) | Mecanismo de Verificación |
|---|---|---|---|
| **Paquetes en `src/main/java`** | 28 paquetes (`1` SCC masivo de 25 paquetes) | **28 paquetes, `0` SCCs > 1 (`0` ciclos)** | Tarjan SCC en `PackageDependencyArchitectureTest` |
| **Ciclos elementales entre clases** | 12 ciclos (3 SCCs) | **`0` ciclos entre clases** | Verificado vía `ApiArchitectureCyclesTest` + grafo Tarjan |
| **SQL crudo (`PreparedStatement`) en `service/**`** | 17 clases en `service/**` | **`0` clases** | Guardrail AST `ningunServicioDebeEjecutarPreparedStatementDirecto()` |
| **SQL crudo en `api`, `api.security`, `events`, `security`** | 16 usos (`ReportesController`, `TokenBlacklistService`, `OutboxRepository`, `TerminalAuthService`) | **`0` clases** *(excepción documentada: `ActorContext.resolveSystemActorId`)* | Extraído a `ReporteDAO`, `TokenBlacklistDAO`, `JdbcOutboxRepository`, `TerminalDAO` + guardrail |
| **`setAutoCommit` manual fuera de gestores TX** | 5 clases (`SyncWorker`, `AnalisisMermas`, `DeliveryWebhook`, `DemoData`, `AusenciasVacaciones`) | **`0` clases** | Guardrail `ningunaClaseFueraDeGestoresTransaccionalesDebeInvocarSetAutoCommit()` |
| **`*DAOImpl` mal ubicadas en `com.foodcore.dao`** | 4 clases (`Categoria`, `Producto`, `Receta`, `Reporte`) | **`0` clases** (todas en `com.foodcore.dao.impl`) | Guardrail en `ServiceSolidArchitectureTest` |
| **Bloques `catch` vacíos o silenciosos** | 18 vacíos + 25 silenciosos críticos | **`0`** | `EmptyCatchBlock` endurecido en `config/checkstyle.xml` (`0` violaciones) |
| **Lifecycle y singletons mutables** | Singletons acoplados a `App` y cierre ad-hoc | **`AppContainer AutoCloseable`** con SPI `ServiceLoader` | `AppContainerTest` (`4/4`) + `PortReleaseShutdownTest` (`1/1`) |

---

## 2. Arquitectura Resultante en Capas (DAG Acíclico Verificado)

```mermaid
flowchart TB
    APP["com.foodcore (App, Launcher)"]
    CFG["com.foodcore.config (AppContainer AutoCloseable, FlywayMigrator)"]
    UI["com.foodcore.controller / controller.*"]
    API["com.foodcore.api / api.security"]
    NET["com.foodcore.net (ServidorSockets)"]
    OFF["com.foodcore.offline (SyncWorker, LocalDatabaseManager)"]
    SVC["com.foodcore.service / service.impl / service.venta / service.caja / service.finanzas / service.api"]
    SEC["com.foodcore.security (AutorizacionService, SesionManager, ActorContext)"]
    EVT["com.foodcore.events (OutboxRepository, OutboxDispatcher)"]
    TX["com.foodcore.tx / tx.impl (TransactionManager, JdbcTransactionManager)"]
    DAO["com.foodcore.dao / dao.impl"]
    MOD["com.foodcore.model / model.dto / model.enums"]
    UTL["com.foodcore.util / exception"]

    APP --> CFG & UI & API & NET & UTL
    CFG --> API & SVC & DAO & EVT & OFF & TX & SEC & UTL
    UI --> API & SVC & SEC & CFG & NET & OFF & MOD & UTL
    API --> SVC & DAO & SEC & TX & NET & MOD & UTL
    NET --> EVT & SEC & MOD & UTL
    OFF --> SVC & MOD & UTL
    SVC --> DAO & SEC & NET & TX & MOD & UTL
    SEC --> DAO & MOD & UTL
    DAO --> EVT & SEC & MOD & UTL
    EVT --> TX & MOD
    TX --> MOD & UTL
    MOD --> UTL
```

---

## 3. Catálogo de Ciclos Disueltos y Patrones Aplicados

| Hallazgos | Ciclo / Acoplamiento Original | PR (`Commit`) | Solución Arquitectónica Aplicada |
|---|---|---|---|
| `F-ARCH-001..003,006..008` | Ciclos internos entre `ApiServer`, `ApiTlsConfigurator` y `PublicMenuServerHelper` | PR-19 (`def597b`) | Extracción de constantes compartidas a `ApiConstants`. |
| `F-ARCH-004..005,009..010` | `ApiServer <-> TunnelService / SistemaMonitorService` (`service -> api`) | PR-20 (`00cf6ad`) | Puerto `LocalApiEndpointPort` + registro `LocalApiEndpointRegistry` en `com.foodcore.service`. |
| `F-ARCH-011` | `ComandaCardController <-> KitchenDisplayController` en KDS | PR-21 (`220b759`) | Extracción de constantes y formatos UI a `KdsUiConstants`. |
| `F-ARCH-012` | `AlertaService <-> SistemaMonitorService` | PR-22 (`817c0d1`) | Contrato inmutable `SystemHealthSnapshot` en `com.foodcore.model.dto`. |
| `F-ARCH-013, F-ARCH-039` | Referencias `model -> util`, `controller -> App`, `dao -> util`, singletons globales | PR-23 (`bf4d86a`), PR-25 (`70311f4`) | `UiHostContext`, `UnidadMedidaFormatter`, `DtoJsonMapper`, reubicación de helpers UI en `controller`, `ImpresoraTermicaService` en `service`, e instanciación perezosa gestionada por `AppContainer.close()`. |
| `F-ARCH-013,034,037,038` | SCC masivo de 25 paquetes (`events <-> dao.impl`, `security <-> api`, `util <-> controller`) | PR-26 (`49a7fd4`) | `ApiRuntimeState`, `RolNormalizer`, `ImagenPlatilloResolver`, `ResultadoPersonalizacion`, `ServidorSockets` en `com.foodcore.net`, `JavaFxVentaPosInteractionPort` en `com.foodcore.controller`, `OutboxRepository` interfaz + `JdbcOutboxRepository`, `TokenBlacklistDAO` y `TerminalDAO` resueltos vía SPI `ServiceLoader`. |

---

## 4. Proveedores SPI (`META-INF/services`) Activos

Para invertir dependencias entre capas sin acoplar implementaciones concretas ni crear ciclos de compilación, la resolución por defecto utiliza `java.util.ServiceLoader` sobre los 8 contratos registrados en `src/main/resources/META-INF/services/`:

1. `com.foodcore.dao.AuditoriaDAO` → `com.foodcore.dao.impl.AuditoriaDAOImpl`
2. `com.foodcore.dao.ConfiguracionImpresoraDAO` → `com.foodcore.dao.impl.ConfiguracionImpresoraDAOImpl`
3. `com.foodcore.dao.RolDAO` → `com.foodcore.dao.impl.RolDAOImpl`
4. `com.foodcore.dao.TerminalDAO` → `com.foodcore.dao.impl.TerminalDAOImpl`
5. `com.foodcore.dao.TokenBlacklistDAO` → `com.foodcore.dao.impl.TokenBlacklistDAOImpl`
6. `com.foodcore.dao.UsuarioDAO` → `com.foodcore.dao.impl.UsuarioDAOImpl`
7. `com.foodcore.events.OutboxRepository` → `com.foodcore.dao.impl.JdbcOutboxRepository`
8. `com.foodcore.tx.TransactionManager` → `com.foodcore.tx.impl.JdbcTransactionManager`

---

## 5. Grafo Verificado de Aristas entre Paquetes (`src/main/java`, 0 SCC > 1)

Resumen de dependencias directas vigentes (orden topológico por capa; cero aristas de retorno):

- `com.foodcore` → `api`, `api.security`, `config`, `controller`, `net`, `util`
- `com.foodcore.config` → `api`, `api.security`, `dao`, `dao.impl`, `events`, `net`, `offline`, `security`, `service`, `service.impl`, `tx`, `tx.impl`, `util`
- `com.foodcore.controller` → `api`, `api.security`, `config`, `controller.{config,dashboard,menu,reportes,venta}`, `exception`, `model`, `model.dto`, `model.enums`, `net`, `offline`, `security`, `service`, `util`
- `com.foodcore.api` → `api.security`, `dao`, `dao.impl`, `exception`, `model`, `model.dto`, `net`, `security`, `service`, `service.api`, `service.impl`, `tx.impl`, `util`
- `com.foodcore.service.impl` → `api.security`, `dao`, `dao.impl`, `exception`, `model`, `model.dto`, `model.enums`, `net`, `security`, `service`, `service.caja`, `service.venta`, `tx`, `tx.impl`, `util`
- `com.foodcore.service` → `dao`, `dao.impl`, `exception`, `model`, `model.dto`, `model.enums`, `net`, `security`, `service.finanzas`, `tx`, `tx.impl`, `util`
- `com.foodcore.dao.impl` → `dao`, `events`, `exception`, `model`, `model.dto`, `model.enums`, `security`, `util`
- `com.foodcore.events` → `model`, `tx`
- `com.foodcore.security` → `dao`, `exception`, `model`, `model.dto`, `model.enums`, `util`
- `com.foodcore.api.security` → `dao`, `util`
- `com.foodcore.tx.impl` → `exception`, `tx`, `util`
- `com.foodcore.dao` → `model`, `model.dto`, `model.enums`
- `com.foodcore.util` → `model` *(única arista saliente; `model -> util` eliminada)*
- `com.foodcore.exception`, `com.foodcore.model.enums` → `∅`
