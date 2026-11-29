package com.foodcore.service;

import com.foodcore.model.dto.SystemHealthSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guardrail estructural Tarjan SCC contra ciclos de clases (F-ARCH-001..012) y
 * verificación unitaria del contrato desacoplado {@link SystemHealthSnapshot} en {@link AlertaService}.
 */
class ApiArchitectureCyclesTest {

    private static final Pattern PKG_PATTERN = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern IMP_PATTERN =
            Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+)(\\.\\*)?\\s*;");
    private static final Pattern IDENT_PATTERN = Pattern.compile("\\b[A-Z][A-Za-z0-9_]*\\b");
    private static final Pattern FQN_PATTERN =
            Pattern.compile("\\b(com\\.foodcore(?:\\.[a-z0-9_]+)+\\.[A-Z][A-Za-z0-9_]*)\\b");

    @Test
    @DisplayName("Tarjan SCC detecta 0 componentes fuertemente conexos (>1 clase) en src/main/java")
    void ceroSccDeClasesEnMainJava() throws Exception {
        Path mainRoot = Path.of("src", "main", "java", "com", "foodcore");
        List<Path> files;
        try (var stream = Files.walk(mainRoot)) {
            files = stream.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }

        Map<String, String> classToPkg = new HashMap<>();
        Map<String, String> classToCleanSource = new HashMap<>();
        Map<String, List<String>> simpleToFqns = new HashMap<>();

        for (Path file : files) {
            String clean = stripComments(Files.readString(file));
            Matcher pm = PKG_PATTERN.matcher(clean);
            if (!pm.find()) {
                continue;
            }
            String pkg = pm.group(1);
            String cname = file.getFileName().toString().replace(".java", "");
            String fqn = pkg + "." + cname;
            classToPkg.put(fqn, pkg);
            classToCleanSource.put(fqn, clean);
            simpleToFqns.computeIfAbsent(cname, k -> new ArrayList<>()).add(fqn);
        }

        Set<String> allFqns = classToPkg.keySet();
        Map<String, Set<String>> graph = new HashMap<>();
        List<String> serviceToApiEdges = new ArrayList<>();

        for (Map.Entry<String, String> entry : classToCleanSource.entrySet()) {
            String fqn = entry.getKey();
            String pkg = classToPkg.get(fqn);
            String clean = entry.getValue();

            Set<String> imports = new HashSet<>();
            Set<String> wildcards = new HashSet<>();
            Matcher im = IMP_PATTERN.matcher(clean);
            while (im.find()) {
                String imp = im.group(1);
                if (im.group(2) != null) {
                    wildcards.add(imp);
                } else if (allFqns.contains(imp)) {
                    imports.add(imp);
                } else {
                    int dot = imp.lastIndexOf('.');
                    if (dot > 0) {
                        String enclosing = imp.substring(0, dot);
                        if (allFqns.contains(enclosing)) {
                            imports.add(enclosing);
                        }
                    }
                }
            }

            String body = PKG_PATTERN.matcher(clean).replaceAll("");
            body = IMP_PATTERN.matcher(body).replaceAll("");
            body = body.replaceAll("\"(?:\\\\.|[^\"\\\\])*\"", "\"\"");

            Set<String> deps = new HashSet<>(imports);
            Matcher idM = IDENT_PATTERN.matcher(body);
            while (idM.find()) {
                for (String cand : simpleToFqns.getOrDefault(idM.group(), List.of())) {
                    String candPkg = classToPkg.get(cand);
                    if (!cand.equals(fqn) && (candPkg.equals(pkg) || wildcards.contains(candPkg))) {
                        deps.add(cand);
                    }
                }
            }
            Matcher fqnM = FQN_PATTERN.matcher(body);
            while (fqnM.find()) {
                String cand = fqnM.group(1);
                if (allFqns.contains(cand) && !cand.equals(fqn)) {
                    deps.add(cand);
                }
            }
            graph.put(fqn, deps);

            if ("com.foodcore.service".equals(pkg) || pkg.startsWith("com.foodcore.service.")) {
                for (String dep : deps) {
                    if ("com.foodcore.api".equals(classToPkg.get(dep))) {
                        serviceToApiEdges.add(fqn + " -> " + dep);
                    }
                }
            }
        }

        assertTrue(serviceToApiEdges.isEmpty(),
                "No deben existir dependencias service -> com.foodcore.api: " + serviceToApiEdges);

        List<List<String>> sccs = findNonTrivialSccs(graph);
        assertTrue(sccs.isEmpty(),
                "Se detectaron SCCs de clases con ciclos en src/main/java: " + sccs);
    }

    @Test
    @DisplayName("AlertaService evalúa SystemHealthSnapshot sin acoplarse a SistemaMonitorService")
    void alertaServiceEvaluaSystemHealthSnapshotDesacoplado() {
        AtomicLong nowMs = new AtomicLong(1_000L);
        AtomicInteger sentCount = new AtomicInteger();
        AlertaService alertaService = new AlertaService(
                nowMs::get,
                (cfg, dest, subj, body) -> {
                    sentCount.incrementAndGet();
                    return true;
                });
        alertaService.actualizarConfiguracion(
                new AlertaService.ConfiguracionAlertaEmail(
                        "smtp.local", 587, "alerts@foodcore.pe", "secret", true, "ops@foodcore.pe", true),
                false);

        SystemHealthSnapshot downSnapshot = new SystemHealthSnapshot() {
            @Override
            public boolean mysqlUp() {
                return false;
            }

            @Override
            public double ramPorcentaje() {
                return 92.5;
            }

            @Override
            public long discoLibreBytes() {
                return 1_000_000_000L;
            }
        };

        List<AlertaService.AlertaEmitida> first = alertaService.evaluarSnapshot(downSnapshot);
        assertEquals(1, first.size());
        assertEquals(AlertaService.TipoAlerta.DISCO_BAJO, first.get(0).tipo());

        nowMs.set(70_000L);
        List<AlertaService.AlertaEmitida> afterMysqlThreshold = alertaService.evaluarSnapshot(downSnapshot);
        assertEquals(1, afterMysqlThreshold.size());
        assertEquals(AlertaService.TipoAlerta.MYSQL_CAIDO, afterMysqlThreshold.get(0).tipo());

        nowMs.set(320_000L);
        List<AlertaService.AlertaEmitida> afterRamThreshold = alertaService.evaluarSnapshot(downSnapshot);
        assertEquals(1, afterRamThreshold.size());
        assertEquals(AlertaService.TipoAlerta.RAM_ALTA, afterRamThreshold.get(0).tipo());
        assertEquals(3, sentCount.get());
    }

    private static List<List<String>> findNonTrivialSccs(Map<String, Set<String>> graph) {
        Map<String, Integer> indices = new HashMap<>();
        Map<String, Integer> lowlink = new HashMap<>();
        Set<String> onStack = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>();
        AtomicInteger index = new AtomicInteger();
        List<List<String>> result = new ArrayList<>();

        for (String node : graph.keySet().stream().sorted().toList()) {
            if (!indices.containsKey(node)) {
                strongConnect(node, graph, indices, lowlink, onStack, stack, index, result);
            }
        }
        return result;
    }

    private static void strongConnect(
            String v,
            Map<String, Set<String>> graph,
            Map<String, Integer> indices,
            Map<String, Integer> lowlink,
            Set<String> onStack,
            Deque<String> stack,
            AtomicInteger index,
            List<List<String>> result) {
        int vIdx = index.getAndIncrement();
        indices.put(v, vIdx);
        lowlink.put(v, vIdx);
        stack.push(v);
        onStack.add(v);

        for (String w : graph.getOrDefault(v, Set.of())) {
            if (!indices.containsKey(w)) {
                strongConnect(w, graph, indices, lowlink, onStack, stack, index, result);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.contains(w)) {
                lowlink.put(v, Math.min(lowlink.get(v), indices.get(w)));
            }
        }

        if (lowlink.get(v).equals(indices.get(v))) {
            List<String> component = new ArrayList<>();
            String w;
            do {
                w = stack.pop();
                onStack.remove(w);
                component.add(w);
            } while (!w.equals(v));
            if (component.size() > 1) {
                result.add(component);
            }
        }
    }

    private static String stripComments(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < n) {
                    char ch = text.charAt(i);
                    out.append(ch);
                    if (ch == '\\' && i + 1 < n) {
                        out.append(text.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    i++;
                    if (ch == quote) {
                        break;
                    }
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                i += 2;
                while (i < n) {
                    if (text.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    if (text.charAt(i) == '*' && i + 1 < n && text.charAt(i + 1) == '/') {
                        i += 2;
                        break;
                    }
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
