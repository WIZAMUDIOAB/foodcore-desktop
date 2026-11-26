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
