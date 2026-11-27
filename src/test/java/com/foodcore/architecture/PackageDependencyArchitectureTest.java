package com.foodcore.architecture;

import com.foodcore.api.security.ApiRuntimeState;
import com.foodcore.dao.TerminalDAO;
import com.foodcore.dao.TokenBlacklistDAO;
import com.foodcore.events.OutboxRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guardrail CI permanente (PR-26 / F-ARCH-013, F-ARCH-034, F-ARCH-037, F-ARCH-038):
 * verifica mediante el algoritmo de Tarjan que el grafo de dependencias entre paquetes de
 * {@code src/main/java} es estrictamente acíclico (cero SCC de tamaño > 1) y que ninguna capa
 * fuera de DAO ejecuta SQL JDBC directo en {@code api.security}, {@code events} o {@code security}.
 */
class PackageDependencyArchitectureTest {

    private static final Path MAIN_JAVA_ROOT = Path.of("src", "main", "java");
    private static final Pattern PACKAGE_PATTERN = Pattern.compile(
            "^\\s*package\\s+([a-zA-Z0-9_.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern IMPORT_PATTERN = Pattern.compile(
            "^\\s*import\\s+(?:static\\s+)?(com\\.foodcore(?:\\.[a-z][a-z0-9_]*)*)\\.[A-Z][\\w]*",
            Pattern.MULTILINE);

    @Test
    @DisplayName("El grafo completo de paquetes en src/main/java no tiene ciclos (0 SCCs de tamaño > 1)")
    void grafoDePaquetesDebeSerAciclico() throws IOException {
        Map<String, Set<String>> graph = construirGrafoPaquetes();
        List<List<String>> cycles = encontrarSccsConCiclo(graph);

        String detalle = cycles.stream()
                .map(scc -> scc.size() + ": " + String.join(" <-> ", scc))
                .collect(Collectors.joining(System.lineSeparator()));
        assertTrue(cycles.isEmpty(), "Se detectaron ciclos de paquetes:" + System.lineSeparator() + detalle);
    }

    @Test
    @DisplayName("Contratos SPI y ausencia de PreparedStatement en api.security, events y security")
    void capasDesacopladasNoEjecutanJdbcNiViolacionesDeContrato() throws IOException {
        assertTrue(ApiRuntimeState.class.isInterface());
        assertTrue(TokenBlacklistDAO.class.isInterface());
        assertTrue(TerminalDAO.class.isInterface());
        assertTrue(OutboxRepository.class.isInterface());

        for (String pkgDir : List.of("api/security", "events", "security")) {
            Path dir = MAIN_JAVA_ROOT.resolve("com/foodcore/" + pkgDir);
            List<String> violaciones = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path file : walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java")).toList()) {
                    if ("ActorContext.java".equals(file.getFileName().toString())) {
                        continue; // PR-06: resolución directa del actor técnico 'sistema' sobre Connection
                    }
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    if (content.contains("PreparedStatement")) {
                        violaciones.add(MAIN_JAVA_ROOT.relativize(file).toString());
                    }
                }
            }
            assertEquals(List.of(), violaciones,
                    "SQL directo (PreparedStatement) no permitido en com.foodcore." + pkgDir.replace('/', '.'));
        }
    }

    private static Map<String, Set<String>> construirGrafoPaquetes() throws IOException {
        Map<String, Set<String>> graph = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(MAIN_JAVA_ROOT)) {
            for (Path file : walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java")).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                Matcher pkgMatcher = PACKAGE_PATTERN.matcher(content);
                if (!pkgMatcher.find()) {
                    continue;
                }
                String pkg = pkgMatcher.group(1);
                Set<String> deps = graph.computeIfAbsent(pkg, ignored -> new TreeSet<>());
                Matcher impMatcher = IMPORT_PATTERN.matcher(content);
                while (impMatcher.find()) {
                    String target = impMatcher.group(1);
                    if (!target.equals(pkg)) {
                        deps.add(target);
                    }
                }
            }
        }
        assertFalse(graph.isEmpty(), "Debe existir al menos un paquete en src/main/java");
        return graph;
    }

    private static List<List<String>> encontrarSccsConCiclo(Map<String, Set<String>> graph) {
        Map<String, Integer> indices = new HashMap<>();
        Map<String, Integer> lowlink = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> onStack = new HashSet<>();
        List<List<String>> sccs = new ArrayList<>();
        int[] currentIndex = {0};

        for (String node : graph.keySet()) {
            if (!indices.containsKey(node)) {
                strongConnect(node, graph, indices, lowlink, stack, onStack, sccs, currentIndex);
            }
        }
        sccs.sort(Comparator.comparingInt(List<String>::size).reversed());
        return sccs;
    }

    private static void strongConnect(
            String v,
            Map<String, Set<String>> graph,
            Map<String, Integer> indices,
            Map<String, Integer> lowlink,
            Deque<String> stack,
            Set<String> onStack,
            List<List<String>> sccs,
            int[] currentIndex) {
        int idx = currentIndex[0]++;
        indices.put(v, idx);
        lowlink.put(v, idx);
        stack.push(v);
        onStack.add(v);

        for (String w : graph.getOrDefault(v, Set.of())) {
            if (!indices.containsKey(w)) {
                strongConnect(w, graph, indices, lowlink, stack, onStack, sccs, currentIndex);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.contains(w)) {
                lowlink.put(v, Math.min(lowlink.get(v), indices.get(w)));
            }
        }

        if (lowlink.get(v).equals(indices.get(v))) {
            List<String> component = new ArrayList<>();
            while (true) {
                String w = stack.pop();
                onStack.remove(w);
                component.add(w);
                if (w.equals(v)) {
                    break;
                }
            }
            if (component.size() > 1) {
                component.sort(String::compareTo);
                sccs.add(component);
            }
        }
    }
}
