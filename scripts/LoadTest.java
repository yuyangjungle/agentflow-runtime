import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LoadTest {

    private static final Pattern TASK_ID = Pattern.compile("\\\"taskId\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");
    private static final Pattern STATUS = Pattern.compile("\\\"status\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");

    record Accepted(String taskId, long startedNanos, double latencyMs) {}
    record Completed(String taskId, String status, double endToEndMs) {}

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://localhost:8080";
        String token = args.length > 1 ? args[1] : "load-test-token";
        int requests = args.length > 2 ? Integer.parseInt(args[2]) : 200;
        int concurrency = args.length > 3 ? Integer.parseInt(args[3]) : 20;
        int timeoutSeconds = args.length > 4 ? Integer.parseInt(args[4]) : 90;
        String runId = UUID.randomUUID().toString().substring(0, 8);
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        long testStarted = System.nanoTime();

        try {
            List<CompletableFuture<Accepted>> admissions = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                int sequence = i;
                admissions.add(CompletableFuture.supplyAsync(
                        () -> create(client, baseUrl, token, runId, sequence), executor));
            }
            List<Accepted> accepted = admissions.stream().map(CompletableFuture::join).toList();
            long admissionsFinished = System.nanoTime();

            List<CompletableFuture<Completed>> completions = accepted.stream()
                    .map(task -> CompletableFuture.supplyAsync(
                            () -> awaitTerminal(client, baseUrl, task, timeoutSeconds), executor))
                    .toList();
            List<Completed> completed = completions.stream().map(CompletableFuture::join).toList();
            long testFinished = System.nanoTime();

            List<Double> admissionLatencies = accepted.stream().map(Accepted::latencyMs).sorted().toList();
            List<Double> endToEndLatencies = completed.stream().map(Completed::endToEndMs).sorted().toList();
            long succeeded = completed.stream().filter(result -> "SUCCEEDED".equals(result.status())).count();
            long failed = completed.stream().filter(result -> "FAILED".equals(result.status())).count();
            double admissionSeconds = secondsBetween(testStarted, admissionsFinished);
            double totalSeconds = secondsBetween(testStarted, testFinished);

            System.out.printf(Locale.ROOT, """
                    {
                      "runId": "%s",
                      "requests": %d,
                      "concurrency": %d,
                      "succeeded": %d,
                      "failed": %d,
                      "admissionThroughputPerSecond": %.2f,
                      "completionThroughputPerSecond": %.2f,
                      "admissionLatencyMs": {"p50": %.2f, "p95": %.2f, "p99": %.2f, "max": %.2f},
                      "endToEndLatencyMs": {"p50": %.2f, "p95": %.2f, "p99": %.2f, "max": %.2f},
                      "totalDurationSeconds": %.2f
                    }
                    """, runId, requests, concurrency, succeeded, failed,
                    requests / admissionSeconds, requests / totalSeconds,
                    percentile(admissionLatencies, 0.50), percentile(admissionLatencies, 0.95),
                    percentile(admissionLatencies, 0.99), max(admissionLatencies),
                    percentile(endToEndLatencies, 0.50), percentile(endToEndLatencies, 0.95),
                    percentile(endToEndLatencies, 0.99), max(endToEndLatencies), totalSeconds);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static Accepted create(HttpClient client, String baseUrl, String token,
                                   String runId, int sequence) {
        long started = System.nanoTime();
        String body = """
                {"requestId":"load-%s-%d","userId":"load-test","goal":"calculate 17 * 23","timeoutSeconds":60}
                """.formatted(runId, sequence).trim();
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/tasks"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-AgentFlow-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 201) {
                throw new IllegalStateException("Create failed status=" + response.statusCode()
                        + " body=" + response.body());
            }
            return new Accepted(requiredMatch(TASK_ID, response.body(), "taskId"), started,
                    millisBetween(started, System.nanoTime()));
        } catch (Exception exception) {
            throw new IllegalStateException("Create request failed sequence=" + sequence, exception);
        }
    }

    private static Completed awaitTerminal(HttpClient client, String baseUrl, Accepted task,
                                           int timeoutSeconds) {
        long deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos();
        String latest = "UNKNOWN";
        while (System.nanoTime() < deadline) {
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create(baseUrl + "/api/v1/tasks/" + task.taskId()))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    latest = requiredMatch(STATUS, response.body(), "status");
                    if ("SUCCEEDED".equals(latest) || "FAILED".equals(latest) || "CANCELLED".equals(latest)) {
                        return new Completed(task.taskId(), latest,
                                millisBetween(task.startedNanos(), System.nanoTime()));
                    }
                }
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while polling task=" + task.taskId(), exception);
            } catch (Exception exception) {
                throw new IllegalStateException("Poll failed task=" + task.taskId(), exception);
            }
        }
        throw new IllegalStateException("Task timeout taskId=" + task.taskId() + " latest=" + latest);
    }

    private static String requiredMatch(Pattern pattern, String body, String field) {
        Matcher matcher = pattern.matcher(body);
        if (!matcher.find()) {
            throw new IllegalStateException("Missing " + field + " in response=" + body);
        }
        return matcher.group(1);
    }

    private static double percentile(List<Double> sorted, double quantile) {
        if (sorted.isEmpty()) return 0;
        int index = Math.min(sorted.size() - 1, (int) Math.ceil(quantile * sorted.size()) - 1);
        return sorted.get(Math.max(0, index));
    }

    private static double max(List<Double> values) {
        return values.isEmpty() ? 0 : Collections.max(values);
    }

    private static double millisBetween(long start, long end) {
        return (end - start) / 1_000_000.0;
    }

    private static double secondsBetween(long start, long end) {
        return (end - start) / 1_000_000_000.0;
    }
}
