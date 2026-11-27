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
