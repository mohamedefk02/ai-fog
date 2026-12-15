package edu.ai_fog.security;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import edu.ai_fog.decision.CandidateEligibility;
import edu.ai_fog.decision.DecisionEngine;
import edu.ai_fog.decision.GlobalDecisionEngine;
import edu.ai_fog.decision.GlobalProblem;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/** Loopback-only mTLS decision API with an application-layer request firewall. */
public final class SecureDecisionGateway implements AutoCloseable {
    public static final String PATH = "/v1/decision";
    public static final String PLAN_PATH = "/v1/plan";
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final int MAX_PLAN_BODY_BYTES = 512 * 1024;
    private static final long MAX_DRAIN_BYTES = 4L * 1024 * 1024;
    private static final int MAX_REQUESTS_PER_MINUTE = 30;
    private static final Set<String> NODE_IDS = Set.of("fog-a", "fog-b", "fog-c", "cloud");

    private final HttpsServer server;
    private final DecisionEngine engine;
    private final GlobalDecisionEngine globalEngine;
    private final Path auditFile;
    private final Deque<Long> requestTimes = new ArrayDeque<>();

    public SecureDecisionGateway(int port, SSLContext tls, DecisionEngine engine, Path auditFile)
            throws IOException {
        this(port, tls, engine, null, auditFile);
    }

    public SecureDecisionGateway(int port, SSLContext tls, DecisionEngine engine,
                                 GlobalDecisionEngine globalEngine, Path auditFile) throws IOException {
        this.engine = engine;
        this.globalEngine = globalEngine;
        this.auditFile = auditFile;
        this.server = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16);
        this.server.setHttpsConfigurator(new HttpsConfigurator(tls) {
            @Override public void configure(HttpsParameters parameters) {
                SSLParameters ssl = getSSLContext().getDefaultSSLParameters();
                ssl.setNeedClientAuth(true);
                ssl.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                parameters.setSSLParameters(ssl);
            }
        });
        server.createContext(PATH, exchange -> handleRequest((HttpsExchange) exchange,
                PATH, MAX_BODY_BYTES, this::processDecision));
        server.createContext(PLAN_PATH, exchange -> handleRequest((HttpsExchange) exchange,
                PLAN_PATH, MAX_PLAN_BODY_BYTES, this::processPlan));
        server.setExecutor(Executors.newFixedThreadPool(4, task -> {
            Thread thread = new Thread(task, "ai-fog-security-gateway");
            thread.setDaemon(true);
            return thread;
        }));
    }

    public void start() { server.start(); }
    public int port() { return server.getAddress().getPort(); }
    @Override public void close() { server.stop(0); }

    private void handleRequest(HttpsExchange exchange, String expectedPath, int maxBodyBytes,
                               BodyProcessor processor) throws IOException {
        String event = "rejected";
        String detail = "request_denied";
        int status = 400;
        JSONObject response = new JSONObject();
        try {
            if (!exchange.getRemoteAddress().getAddress().isLoopbackAddress()) {
                status = 403; detail = "non_loopback_peer";
                throw new RequestError(status, detail);
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                status = 405; detail = "method_not_allowed";
                throw new RequestError(status, detail);
            }
            if (!expectedPath.equals(exchange.getRequestURI().getPath())) {
                status = 404; detail = "path_not_allowed";
                throw new RequestError(status, detail);
            }
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
                status = 415; detail = "content_type_not_allowed";
                throw new RequestError(status, detail);
            }
            if (!underRateLimit()) {
                status = 429; detail = "rate_limit";
                throw new RequestError(status, detail);
            }
            String body = readBounded(exchange, maxBodyBytes);
            response = processor.process(body);
            status = 200;
            event = "accepted";
            detail = "decision_processed";
        } catch (RequestError error) {
            status = error.status;
            detail = error.getMessage();
            response = new JSONObject();
            response.put("error", detail);
        } catch (Exception error) {
            status = 400;
            detail = "invalid_request";
            response = new JSONObject();
            response.put("error", detail);
        } finally {
            audit(exchange, event, detail);
            send(exchange, status, response);
        }
    }

    private JSONObject processDecision(String body) throws Exception {
        DecisionInput input = inspect(body);
        DecisionEngine.DecisionResult result = engine.choose(input.task, input.candidates, input.actions);
        JSONObject response = new JSONObject();
        response.put("selected_node", result == null ? "" : safe(result.selectedNode(), 32));
        response.put("reason", result == null ? "provider_no_response" : safe(result.reason(), 240));
        response.put("model", result == null ? "gateway-error" : safe(result.model(), 80));
        response.put("response_ms", result == null ? 0 : result.responseTimeMs());
        response.put("valid", result != null && result.valid() && input.actions.contains(result.selectedNode()));
        return response;
    }

    private JSONObject processPlan(String body) throws Exception {
        if (globalEngine == null) throw new RequestError(503, "plan_endpoint_disabled");
        GlobalProblem problem = inspectPlan(body);
        GlobalDecisionEngine.Result result = globalEngine.choose(problem);
        if (result == null) throw new RequestError(502, "provider_no_response");
        GlobalProblem.Option selected = problem.options().stream()
                .filter(option -> option.id().equals(result.selectedOption()))
                .findFirst().orElse(null);
        boolean valid = result.valid() && selected != null
                && selected.assignment().equals(result.assignment());
        JSONObject response = new JSONObject();
        response.put("selected_option", safe(result.selectedOption(), 256));
        response.put("assignment", new JSONObject(result.assignment()));
        response.put("reason", safe(result.reason(), 240));
        response.put("model", safe(result.model(), 80));
        response.put("response_ms", result.responseTimeMs());
        response.put("valid", valid);
        return response;
    }

    private DecisionInput inspect(String body) throws Exception {
        Object parsed = new JSONParser().parse(body);
        if (!(parsed instanceof Map<?, ?> root) || !root.keySet().equals(Set.of("task", "candidates", "valid_actions")))
            throw new RequestError(400, "schema_fields");
        Map<?, ?> rawTask = object(root.get("task"), "task");
        Set<String> taskKeys = Set.of("id", "cpu_length", "required_mips", "ram_mb", "data_bytes", "deadline_ms", "sensitive", "source_node");
        if (!rawTask.keySet().equals(taskKeys)) throw new RequestError(400, "task_schema");
        String id = boundedString(rawTask.get("id"), 1, 64, "task_id");
        String source = boundedString(rawTask.get("source_node"), 1, 16, "source_node");
        if (!NODE_IDS.contains(source)) throw new RequestError(400, "source_node_allowlist");
        DecisionEngine.TaskState task = new DecisionEngine.TaskState(id,
                integer(rawTask.get("cpu_length"), 1, 10_000_000_000L, "cpu_length"),
                decimal(rawTask.get("required_mips"), 1, 1_000_000, "required_mips"),
                (int) integer(rawTask.get("ram_mb"), 1, 1_000_000, "ram_mb"),
                integer(rawTask.get("data_bytes"), 0, 1_000_000_000L, "data_bytes"),
                integer(rawTask.get("deadline_ms"), 1, 3_600_000, "deadline_ms"),
                bool(rawTask.get("sensitive"), "sensitive"), source);

        if (!(root.get("candidates") instanceof JSONArray rawCandidates) || rawCandidates.isEmpty() || rawCandidates.size() > 4)
            throw new RequestError(400, "candidate_count");
        List<DecisionEngine.Candidate> candidates = new ArrayList<>();
        List<String> expectedActions = new ArrayList<>();
        for (Object raw : rawCandidates) {
            Map<?, ?> candidate = object(raw, "candidate");
            Set<String> keys = Set.of("id", "available_mips", "available_ram_mb", "estimated_completion_ms", "latency_ms", "bandwidth_bytes_per_second", "trusted", "available", "failure_risk");
            if (!candidate.keySet().equals(keys)) throw new RequestError(400, "candidate_schema");
            String node = boundedString(candidate.get("id"), 1, 16, "candidate_id");
            if (!NODE_IDS.contains(node) || expectedActions.contains(node)) throw new RequestError(400, "candidate_allowlist");
            double availableMips = decimal(candidate.get("available_mips"), 0, 1_000_000, "available_mips");
            long availableRam = integer(candidate.get("available_ram_mb"), 0, 1_000_000, "available_ram_mb");
            double suppliedEstimate = decimal(candidate.get("estimated_completion_ms"), 0, 3_600_000, "estimated_completion_ms");
            double latencyMs = decimal(candidate.get("latency_ms"), 0, 3_600_000, "latency_ms");
            double bandwidth = decimal(candidate.get("bandwidth_bytes_per_second"), 1, Double.MAX_VALUE, "bandwidth");
            double failureRisk = decimal(candidate.get("failure_risk"), 0.0, 1.0, "failure_risk");
            double estimate = latencyMs + task.dataBytes() / bandwidth * 1_000.0
                    + (task.cpuLength() / (long) task.requiredMips()) * 1_000.0;
            if (Math.abs(suppliedEstimate - estimate) > Math.max(0.5, estimate * 0.01))
                throw new RequestError(400, "completion_estimate_mismatch");
            DecisionEngine.Candidate c = new DecisionEngine.Candidate(node, availableMips, availableRam,
                    estimate, latencyMs, bandwidth,
                    bool(candidate.get("trusted"), "trusted"), bool(candidate.get("available"), "available"),
                    failureRisk);
            if (!CandidateEligibility.eligible(task, c)) throw new RequestError(403, "candidate_ineligible");
            candidates.add(c);
            expectedActions.add(node);
        }
        expectedActions.add("defer");
        if (!(root.get("valid_actions") instanceof JSONArray actions) || !expectedActions.equals(actions))
            throw new RequestError(400, "action_allowlist_mismatch");
        return new DecisionInput(task, candidates, expectedActions);
    }

    private GlobalProblem inspectPlan(String body) throws Exception {
        Object parsed = new JSONParser().parse(body);
        if (!(parsed instanceof Map<?, ?> root)
                || !root.keySet().equals(Set.of("tasks", "nodes", "options")))
            throw new RequestError(400, "plan_schema_fields");
        List<GlobalProblem.Task> tasks = parsePlanTasks(root.get("tasks"));
        List<GlobalProblem.Node> nodes = parsePlanNodes(root.get("nodes"));
        List<GlobalProblem.Option> options = parsePlanOptions(root.get("options"), tasks, nodes);
        return new GlobalProblem(tasks, nodes, options);
    }

    private List<GlobalProblem.Task> parsePlanTasks(Object raw) throws RequestError {
        if (!(raw instanceof JSONArray array) || array.isEmpty() || array.size() > 16)
            throw new RequestError(400, "plan_task_count");
        List<GlobalProblem.Task> tasks = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (Object item : array) {
            Map<?, ?> task = object(item, "plan_task");
            if (!task.keySet().equals(Set.of("id", "required_mips", "ram_mb", "deadline_ms", "sensitive", "source_node")))
                throw new RequestError(400, "plan_task_schema");
            String id = planId(task.get("id"), "plan_task_id");
            if (!ids.add(id)) throw new RequestError(400, "duplicate_plan_task_id");
            String source = boundedString(task.get("source_node"), 1, 16, "source_node");
            if (!NODE_IDS.contains(source)) throw new RequestError(400, "source_node_allowlist");
            tasks.add(new GlobalProblem.Task(id,
                    (int) integer(task.get("required_mips"), 1, 1_000_000, "required_mips"),
                    (int) integer(task.get("ram_mb"), 1, 1_000_000, "ram_mb"),
                    integer(task.get("deadline_ms"), 1, 3_600_000, "deadline_ms"),
                    bool(task.get("sensitive"), "sensitive"), source));
        }
        return tasks;
    }

    private List<GlobalProblem.Node> parsePlanNodes(Object raw) throws RequestError {
        if (!(raw instanceof JSONArray array) || array.isEmpty() || array.size() > 4)
            throw new RequestError(400, "plan_node_count");
        List<GlobalProblem.Node> nodes = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (Object item : array) {
            Map<?, ?> node = object(item, "plan_node");
            if (!node.keySet().equals(Set.of("id", "total_mips", "total_ram_mb", "trusted", "available", "failure_risk")))
                throw new RequestError(400, "plan_node_schema");
            String id = boundedString(node.get("id"), 1, 16, "node_id");
            if (!NODE_IDS.contains(id) || !ids.add(id)) throw new RequestError(400, "node_allowlist");
            nodes.add(new GlobalProblem.Node(id,
                    decimal(node.get("total_mips"), 1, 1_000_000, "total_mips"),
                    integer(node.get("total_ram_mb"), 1, 1_000_000, "total_ram_mb"),
                    bool(node.get("trusted"), "trusted"),
                    bool(node.get("available"), "available"),
                    decimal(node.get("failure_risk"), 0.0, 1.0, "failure_risk")));
        }
        return nodes;
    }

    private List<GlobalProblem.Option> parsePlanOptions(Object raw, List<GlobalProblem.Task> tasks,
                                                         List<GlobalProblem.Node> nodes) throws RequestError {
        if (!(raw instanceof JSONArray array) || array.isEmpty() || array.size() > 512)
            throw new RequestError(400, "plan_option_count");
        Set<String> taskIds = new LinkedHashSet<>();
        for (GlobalProblem.Task task : tasks) taskIds.add(task.id());
        Map<String, GlobalProblem.Node> nodeById = new LinkedHashMap<>();
        for (GlobalProblem.Node node : nodes) nodeById.put(node.id(), node);
        List<GlobalProblem.Option> options = new ArrayList<>();
        Set<String> optionIds = new LinkedHashSet<>();
        for (Object item : array) {
            Map<?, ?> option = object(item, "plan_option");
            if (!option.keySet().equals(Set.of("id", "assignment", "estimates_ms")))
                throw new RequestError(400, "plan_option_schema");
            String id = planOptionId(option.get("id"));
            if (!optionIds.add(id)) throw new RequestError(400, "duplicate_option_id");
            Map<?, ?> assignment = object(option.get("assignment"), "assignment");
            Map<?, ?> estimates = object(option.get("estimates_ms"), "estimates_ms");
            if (!assignment.keySet().equals(taskIds) || !estimates.keySet().equals(taskIds))
                throw new RequestError(400, "option_task_coverage");
            Map<String, String> assignmentMap = new LinkedHashMap<>();
            Map<String, Double> estimateMap = new LinkedHashMap<>();
            Map<String, Double> usedMips = new LinkedHashMap<>();
            Map<String, Long> usedRam = new LinkedHashMap<>();
            for (GlobalProblem.Task task : tasks) {
                String nodeId = boundedString(assignment.get(task.id()), 1, 16, "assigned_node");
                GlobalProblem.Node node = nodeById.get(nodeId);
                if (node == null) throw new RequestError(403, "option_node_allowlist");
                if (!node.available()) throw new RequestError(403, "option_node_unavailable");
                if (task.sensitive() && !node.trusted()) throw new RequestError(403, "option_node_untrusted");
                double estimate = decimal(estimates.get(task.id()), 0, 3_600_000, "option_estimate");
                if (estimate > task.deadlineMs()) throw new RequestError(403, "option_deadline_miss");
                assignmentMap.put(task.id(), nodeId);
                estimateMap.put(task.id(), estimate);
                usedMips.merge(nodeId, (double) task.requiredMips(), Double::sum);
                usedRam.merge(nodeId, (long) task.ramMb(), Long::sum);
            }
            for (Map.Entry<String, Double> entry : usedMips.entrySet()) {
                GlobalProblem.Node node = nodeById.get(entry.getKey());
                if (node == null || entry.getValue() > node.totalMips() + 1e-6)
                    throw new RequestError(403, "option_cpu_capacity");
            }
            for (Map.Entry<String, Long> entry : usedRam.entrySet()) {
                GlobalProblem.Node node = nodeById.get(entry.getKey());
                if (node == null || entry.getValue() > node.totalRamMb())
                    throw new RequestError(403, "option_ram_capacity");
            }
            options.add(new GlobalProblem.Option(id, assignmentMap, estimateMap));
        }
        return options;
    }

    private boolean underRateLimit() {
        synchronized (requestTimes) {
            long now = System.nanoTime();
            while (!requestTimes.isEmpty() && now - requestTimes.peekFirst() > 60_000_000_000L) requestTimes.removeFirst();
            if (requestTimes.size() >= MAX_REQUESTS_PER_MINUTE) return false;
            requestTimes.addLast(now);
            return true;
        }
    }

    private static String readBounded(HttpsExchange exchange, int maxBytes) throws IOException, RequestError {
        String length = exchange.getRequestHeaders().getFirst("Content-Length");
        long declared = -1;
        if (length != null) {
            try { declared = Long.parseLong(length); }
            catch (NumberFormatException e) { throw new RequestError(400, "invalid_content_length"); }
            if (declared > maxBytes) {
                drain(exchange, declared);
                throw new RequestError(413, "body_too_large");
            }
        }
        byte[] bytes = exchange.getRequestBody().readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            drain(exchange, declared > 0 ? declared - bytes.length : MAX_DRAIN_BYTES);
            throw new RequestError(413, "body_too_large");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Consumes a rejected request body up to a bounded amount so the client can finish sending and
     * read the 413 response instead of seeing a connection reset. Bodies above the drain cap are
     * still rejected; the connection is simply closed after the cap.
     */
    private static void drain(HttpsExchange exchange, long remaining) throws IOException {
        long limit = Math.min(Math.max(remaining, 0), MAX_DRAIN_BYTES);
        byte[] buffer = new byte[8192];
        long total = 0;
        while (total < limit) {
            int read = exchange.getRequestBody().read(buffer, 0, (int) Math.min(buffer.length, limit - total));
            if (read < 0) break;
            total += read;
        }
    }

    private void audit(HttpsExchange exchange, String event, String detail) {
        try {
            Files.createDirectories(auditFile.toAbsolutePath().getParent());
            boolean header = !Files.exists(auditFile) || Files.size(auditFile) == 0;
            String peer = "unknown";
            try { peer = exchange.getSSLSession().getPeerPrincipal().getName(); }
            catch (Exception ignored) { }
            peer = safe(peer, 160).replace(',', '_');
            String line = (header ? "timestamp,event,detail,peer,remote_address\n" : "")
                    + Instant.now() + "," + event + "," + detail + "," + peer + ","
                    + exchange.getRemoteAddress().getAddress().getHostAddress() + "\n";
            Files.writeString(auditFile, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    private static void send(HttpsExchange exchange, int status, JSONObject body) throws IOException {
        byte[] bytes = body.toJSONString().getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static Map<?, ?> object(Object value, String field) throws RequestError {
        if (value instanceof Map<?, ?> map) return map;
        throw new RequestError(400, field + "_object_required");
    }
    private static String boundedString(Object value, int min, int max, String field) throws RequestError {
        if (!(value instanceof String s) || s.length() < min || s.length() > max || s.chars().anyMatch(c -> c < 32))
            throw new RequestError(400, field + "_invalid");
        return s;
    }
    private static String planId(Object value, String field) throws RequestError {
        String id = boundedString(value, 1, 64, field);
        if (!id.matches("[A-Za-z0-9._-]+")) throw new RequestError(400, field + "_charset");
        return id;
    }
    private static String planOptionId(Object value) throws RequestError {
        String id = boundedString(value, 1, 256, "option_id");
        if (!id.matches("[A-Za-z0-9._=;:-]+")) throw new RequestError(400, "option_id_charset");
        return id;
    }
    private static long integer(Object value, long min, long max, String field) throws RequestError {
        if (!(value instanceof Number n)) throw new RequestError(400, field + "_numeric_required");
        double d = n.doubleValue();
        long l = n.longValue();
        if (!Double.isFinite(d) || d != l || l < min || l > max) throw new RequestError(400, field + "_range");
        return l;
    }
    private static double decimal(Object value, double min, double max, String field) throws RequestError {
        if (!(value instanceof Number n)) throw new RequestError(400, field + "_numeric_required");
        double d = n.doubleValue();
        if (!Double.isFinite(d) || d < min || d > max) throw new RequestError(400, field + "_range");
        return d;
    }
    private static boolean bool(Object value, String field) throws RequestError {
        if (value instanceof Boolean b) return b;
        throw new RequestError(400, field + "_boolean_required");
    }
    private static String safe(String value, int limit) {
        if (value == null) return "";
        return value.replaceAll("[\\r\\n,]", "_").substring(0, Math.min(value.length(), limit));
    }

    @FunctionalInterface
    private interface BodyProcessor {
        JSONObject process(String body) throws Exception;
    }

    private record DecisionInput(DecisionEngine.TaskState task,
                                 List<DecisionEngine.Candidate> candidates, List<String> actions) { }
    private static final class RequestError extends Exception {
        final int status;
        RequestError(int status, String message) { super(message); this.status = status; }
    }
}
