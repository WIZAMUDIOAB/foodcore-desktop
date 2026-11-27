# RESULTADOS REALES DE PRUEBAS Y VALIDACIONES

## Fase 0 — Línea Base (`a8def5c`, `2026-11-26`)

1. **`.\mvnw.cmd -B test-compile checkstyle:check spotbugs:check`**
   - Resultado: **BUILD SUCCESS** (58.944 s)
   - Checkstyle: `0` violaciones
   - SpotBugs + FindSecBugs: `0` bugs (`BugInstance size is 0`, `Error size is 0`)

2. **`.\mvnw.cmd -B test` (Surefire)**
   - Resultado: **BUILD SUCCESS** (19:07 min)
   - Ejecutadas: **396**, Fallos: **0**, Errores: **0**, Omitidas: **0**

3. **`.\mvnw.cmd -B failsafe:integration-test failsafe:verify jacoco:report jacoco:check` (Failsafe + JaCoCo)**
   - Resultado: **BUILD SUCCESS** (08:09 min)
   - Ejecutadas: **72**, Fallos: **0**, Errores: **0**, Omitidas: **0**
   - Infraestructura MySQL: Testcontainers reportó Docker no accesible en el daemon local para el cliente Java y utilizó automáticamente el esquema local `jdbc:mysql://127.0.0.1:3306/foodcore_test` vía `MySqlIntegrationTestSupport`.
   - JaCoCo: `523` clases analizadas, **BUNDLE LINE = 66.62%** (`23,053 / 34,605`), **BUNDLE BRANCH = 46.43%** (`7,306 / 15,736`), **INSTRUCTION = 67.55%**. Todas las reglas de `pom.xml` cumplidas.

---

## Ola 3 — Cierre de Bloqueos P0 (`2ef30ba`, `2026-11-26`)

1. **`.\mvnw.cmd -B clean verify`**
   - Resultado: **BUILD SUCCESS** (`23:41 min`, finalizado `2026-11-26T19:56:02-05:00`)
   - **Surefire (Unitarias + UI/E2E):** Ejecutadas **416**, Fallos: **0**, Errores: **0**, Omitidas: **0**
   - **Failsafe (Integración MySQL/SQLite + Concurrencia):** Ejecutadas **76**, Fallos: **0**, Errores: **0**, Omitidas: **0**
   - **Checkstyle:** `0` violaciones (`You have 0 Checkstyle violations.`)
   - **SpotBugs + FindSecBugs:** `0` bugs (`BugInstance size is 0`, `Error size is 0`)
   - **OWASP Dependency-Check (`12.1.0`):** PASS (NVD feed y CISA KEV actualizados, `failBuildOnCVSS=7` superado)
   - **JaCoCo (`target/site/jacoco/jacoco.xml`):** `532` clases analizadas, todas las reglas de `pom.xml` cumplidas:
     - **BUNDLE INSTRUCTION:** `73.73%` (`117,832 / 159,813`, vs `67.55%` línea base: **+6.18 pp**)
     - **BUNDLE LINE:** `72.90%` (`25,570 / 35,077`, vs `66.62%` línea base: **+6.28 pp**)
     - **BUNDLE BRANCH:** `51.76%` (`8,280 / 15,996`, vs `46.43%` línea base: **+5.33 pp**)
     - Paquetes clave: `com.foodcore.tx.impl` `91.11% LINE / 95.00% BRANCH`, `com.foodcore.offline` `81.40% LINE / 61.65% BRANCH`, `com.foodcore.security` `93.18% LINE / 72.63% BRANCH`, `com.foodcore.service` `75.97% LINE / 51.86% BRANCH`, `com.foodcore.service.impl` `80.32% LINE / 62.26% BRANCH`, `com.foodcore.dao.impl` `83.61% LINE / 55.58% BRANCH`, `com.foodcore.controller.venta` `68.14% LINE / 53.21% BRANCH`, `com.foodcore.api` `69.92% LINE / 56.50% BRANCH`.

---

## Ola 4 y Ola 5 — Validación Integral Final (`ef12880`, `2026-11-27`)

1. **`.\mvnw.cmd -B clean verify`**
   - Resultado: **BUILD SUCCESS** (`28:32 min`, finalizado `2026-11-27T08:56:05-05:00`)
   - **Maven Enforcer (`3.5.0`):** PASS (`RequireJavaVersion [21,)` verificado)
   - **Surefire (Unitarias + Arquitectura + UI/E2E):** Ejecutadas **499**, Fallos: **0**, Errores: **0**, Omitidas: **0** (+103 pruebas vs línea base)
   - **Failsafe (Integración MySQL/SQLite + Concurrencia):** Ejecutadas **76**, Fallos: **0**, Errores: **0**, Omitidas: **0** (+4 ITs vs línea base)
   - **Checkstyle (`3.3.1`):** `0` violaciones (`You have 0 Checkstyle violations.`, incluye `EmptyCatchBlock` endurecido)
   - **SpotBugs (`4.8.5.0`) + FindSecBugs (`1.13.0`):** `0` bugs (`BugInstance size is 0`, `Error size is 0`)
   - **OWASP Dependency-Check (`12.1.0`):** PASS (`failBuildOnCVSS=7` superado)
   - **JaCoCo (`target/site/jacoco/jacoco.xml`, `573` clases analizadas):** Todas las 21 reglas (`LINE` + `BRANCH`) de `pom.xml` cumplidas:
     - **BUNDLE INSTRUCTION:** `75.38%` (`124,137 / 164,684`, vs `67.55%` línea base: **+7.83 pp**)
     - **BUNDLE LINE:** `74.57%` (`26,888 / 36,057`, vs `66.62%` línea base: **+7.95 pp**, gate `0.72`)
     - **BUNDLE BRANCH:** `52.74%` (`8,706 / 16,506`, vs `46.43%` línea base: **+6.31 pp**, gate `0.50`)

2. **Cobertura medida vs Gates JaCoCo configurados en `pom.xml`:**

| Ámbito | Medido `LINE` | Gate `LINE` | Medido `BRANCH` | Gate `BRANCH` |
|---|---:|---:|---:|---:|
| `BUNDLE` (`foodcore-desktop`) | 74.57% (`26,888 / 36,057`) | `0.72` | 52.74% (`8,706 / 16,506`) | `0.50` |
| `com.foodcore.security` | 93.27% (`416 / 446`) | `0.91` | 73.94% (`210 / 284`) | `0.71` |
| `com.foodcore.api.security` | 82.67% (`439 / 531`) | `0.81` | 70.49% (`258 / 366`) | `0.68` |
| `com.foodcore.config` | 80.54% (`240 / 298`) | `0.78` | 68.75% (`33 / 48`) | `0.66` |
| `com.foodcore.tx.impl` | 91.75% (`89 / 97`) | `0.88` | 95.00% (`19 / 20`) | `0.90` |
| `com.foodcore.offline` | 81.62% (`453 / 555`) | `0.79` | 62.15% (`133 / 214`) | `0.60` |
| `com.foodcore.service` | 84.77% (`4,187 / 4,939`) | `0.82` | 59.78% (`1,442 / 2,412`) | `0.57` |
| `com.foodcore.service.impl` | 80.53% (`943 / 1,171`) | `0.78` | 63.14% (`394 / 624`) | `0.61` |
| `com.foodcore.service.venta` | 97.28% (`501 / 515`) | `0.95` | 74.12% (`252 / 340`) | `0.72` |
| `com.foodcore.service.finanzas` | 95.86% (`255 / 266`) | `0.94` | 82.08% (`87 / 106`) | `0.80` |
| `com.foodcore.service.caja` | 99.23% (`129 / 130`) | `0.96` | 77.78% (`42 / 54`) | `0.75` |
| `com.foodcore.service.api` | 100.00% (`352 / 352`) | `0.96` | 94.08% (`143 / 152`) | `0.90` |
| `com.foodcore.dao.impl` | 82.54% (`4,431 / 5,368`) | `0.80` | 55.29% (`1,297 / 2,346`) | `0.53` |
| `com.foodcore.api` | 69.52% (`1,309 / 1,883`) | `0.67` | 56.20% (`467 / 831`) | `0.54` |
| `com.foodcore.controller.reportes` | 96.23% (`230 / 239`) | `0.94` | 79.41% (`81 / 102`) | `0.77` |
| `com.foodcore.controller.dashboard` | 78.11% (`132 / 169`) | `0.76` | 54.55% (`48 / 88`) | `0.52` |
| `com.foodcore.controller.menu` | 72.62% (`305 / 420`) | `0.70` | 54.64% (`153 / 280`) | `0.52` |
| `com.foodcore.controller.venta` | 71.13% (`1,074 / 1,510`) | `0.69` | 54.46% (`415 / 762`) | `0.52` |
| `com.foodcore.events` | 70.91% (`39 / 55`) | `0.68` | 56.25% (`9 / 16`) | `0.50` |
| `com.foodcore.util` | 79.15% (`972 / 1,228`) | `0.77` | 57.14% (`384 / 672`) | `0.54` |
| `com.foodcore.net` | 76.01% (`206 / 271`) | `0.74` | 59.56% (`81 / 136`) | `0.59` |

---

## Fase 4 — Concurrencia Venta+Anulación, Guardrail Reloj y Backup/Restore (`03588c6`, `2026-11-27`)

1. **`.\mvnw.cmd -B test "-Dtest=TestQualityArchitectureTest,PackageDependencyArchitectureTest,ServiceSolidArchitectureTest,ControllerThreadingArchitectureTest" failsafe:integration-test failsafe:verify "-Dit.test=VentaAnulacionConcurrencyIT,AnalisisMermasConcurrencyIT,VentaServiceConcurrencyTest" checkstyle:check spotbugs:check`**
   - Resultado: **BUILD SUCCESS** (`02:03 min`)
   - **Surefire (Guardrails arquitectura y determinismo):** **26** ejecutadas, **0** fallos, **0** errores, **0** omitidas (`TestQualityArchitectureTest` 3, `PackageDependencyArchitectureTest` 2, `ServiceSolidArchitectureTest` 14, `ControllerThreadingArchitectureTest` 7)
   - **Failsafe (Concurrencia ACID MySQL 8.0 InnoDB):** **5** ejecutadas, **0** fallos, **0** errores, **0** omitidas (`VentaAnulacionConcurrencyIT` 1, `AnalisisMermasConcurrencyIT` 1, `VentaServiceConcurrencyTest` 3)
   - **Checkstyle / SpotBugs:** `0` violaciones / `0` bugs

2. **Validación Operativa Backup y Restore MySQL (`foodcore_test`):**
   - `scripts/backup-auto.ps1 -DbName foodcore_test -BackupDir <TEMP>`: PASS (exit `0`), generado `foodcore_test_20261127_101936.sql.gz` (`18,090` bytes).
   - `scripts/restore-auto.ps1 -BackupFile <archivo.sql.gz> -DbName foodcore_test -ValidateOnly`: PASS (`[OK] Backup validado correctamente`, exit `0`).
   - `scripts/restore-auto.ps1 -BackupFile <archivo.sql.gz> -DbName foodcore_test -SkipServiceRestart`: PASS (`[OK] Restauracion completada exitosamente`, exit `0`).

---

## Cierre Pre-Release PR-48 — Validación Integral Definitiva (`develop`, `2026-11-27`)

1. **`.\mvnw.cmd -B clean verify` (corrida íntegra sin atajos sobre cambios finales de PR-48)**
   - Resultado: **BUILD SUCCESS** (`26:03 min`, finalizado `2026-11-27T11:11:10-05:00`)
   - **Maven Enforcer (`3.5.0`):** PASS (`RequireJavaVersion [21,)` verificado)
   - **Surefire (Unitarias + Arquitectura + SPI + UI/E2E):** Ejecutadas **502**, Fallos: **0**, Errores: **0**, Omitidas: **0** *(incluye `SpiServiceLoaderResolutionTest` 2/2, `TestQualityArchitectureTest` 3/3, `SpecFoodcoreV12Test` 3/3)*
   - **Failsafe (Integración MySQL/SQLite + Concurrencia ACID):** Ejecutadas **77**, Fallos: **0**, Errores: **0**, Omitidas: **0** *(incluye `VentaAnulacionConcurrencyIT` 1/1)*
   - **Checkstyle (`3.3.1`):** `0` violaciones (`You have 0 Checkstyle violations.`)
   - **SpotBugs (`4.8.5.0`) + FindSecBugs (`1.13.0`):** `0` bugs, `0` errores *(exclusiones `MS_EXPOSE_REP` re-validadas empíricamente en `config/spotbugs-exclude.xml`)*
   - **OWASP Dependency-Check (`12.1.0`):** PASS (`failBuildOnCVSS=7`)
   - **JaCoCo (`target/site/jacoco/jacoco.xml`, `573` clases analizadas, 21 reglas `LINE` + `BRANCH` cumplidas):**
     - **BUNDLE INSTRUCTION:** `75.33%` (`124,089 / 164,729`)
     - **BUNDLE LINE:** `74.54%` (`26,886 / 36,070`, gate `0.72`)
     - **BUNDLE BRANCH:** `52.73%` (`8,704 / 16,508`, gate `0.50`)

2. **Integridad SPI `META-INF/services/` en Shaded JAR (`target/foodcore-erp.jar`) y Empaquetado `-Prelease`:**
   - Salida verificada en `target/foodcore-erp.jar` (`ServicesResourceTransformer` activo en `maven-shade-plugin`):
     - `META-INF/services/com.foodcore.dao.AuditoriaDAO => com.foodcore.dao.impl.AuditoriaDAOImpl`
     - `META-INF/services/com.foodcore.dao.ConfiguracionImpresoraDAO => com.foodcore.dao.impl.ConfiguracionImpresoraDAOImpl`
     - `META-INF/services/com.foodcore.dao.RolDAO => com.foodcore.dao.impl.RolDAOImpl`
     - `META-INF/services/com.foodcore.dao.TerminalDAO => com.foodcore.dao.impl.TerminalDAOImpl`
     - `META-INF/services/com.foodcore.dao.TokenBlacklistDAO => com.foodcore.dao.impl.TokenBlacklistDAOImpl`
     - `META-INF/services/com.foodcore.dao.UsuarioDAO => com.foodcore.dao.impl.UsuarioDAOImpl`
     - `META-INF/services/com.foodcore.events.OutboxRepository => com.foodcore.dao.impl.JdbcOutboxRepository`
     - `META-INF/services/com.foodcore.tx.TransactionManager => com.foodcore.tx.impl.JdbcTransactionManager`
   - Validación `scripts/package-release.ps1` (exit `0`): generados `dist/FoodCoreERP-5.8.0-windows-portable.zip` (`118,693,430` bytes — fallback honesto al no haber WiX Toolset instalado), `dist/FoodCoreERP-5.8.0.deb` (`94,599,604` bytes vía WSL Debian) y `dist/SHA256SUMS.txt` (`195` bytes), preservando los 8 archivos `META-INF/services/com.foodcore.*` dentro de `target/jpackage-image/FoodCoreERP/app/foodcore-erp.jar`.
