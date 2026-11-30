// AC-03,04 (T9.1): Thread-safe concurrent HTTP load runner and p50/p95/p99 latency recorder.
package com.foodrescue.backend.support

import org.junit.jupiter.api.Assertions.assertTrue
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

data class LoadSample(
    val group: String,
    val endpoint: String,
    val statusCode: Int,
    val durationMs: Long,
    val body: String = "",
    val error: String? = null
)

data class GroupStats(
    val group: String,
    val count: Int,
    val statusCounts: Map<Int, Int>,
    val minMs: Long,
    val p50Ms: Long,
    val p95Ms: Long,
    val p99Ms: Long,
    val maxMs: Long,
    val meanMs: Double
) {
    fun formatRow(): String =
        "| %-24s | %4d | %-18s | %5d | %5d | %5d | %5d | %5d | %6.1f |"
            .format(group, count, statusCounts.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }, minMs, p50Ms, p95Ms, p99Ms, maxMs, meanMs)
}

class ConcurrentLoadHarness(
    private val baseUrl: String,
    private val mapper: ObjectMapper
) {
    // Shared HTTP/1.1 keep-alive client avoids spawning 100+ OS selector threads / socket storms on localhost.
    private val http: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .executor(Executors.newFixedThreadPool(32))
        .build()

    fun httpCall(
        group: String,
        path: String,
        method: String = "GET",
        body: Any? = null,
        token: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): LoadSample {
        val builder = HttpRequest.newBuilder(URI("$baseUrl$path"))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/json")
        token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        val payload = when (body) {
            null -> null
            is String -> body
            else -> mapper.writeValueAsString(body)
        }
        builder.method(
            method,
            if (payload == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(payload)
        )
        val t0 = System.nanoTime()
        return try {
            val resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            LoadSample(group = group, endpoint = "$method $path", statusCode = resp.statusCode(), durationMs = elapsedMs, body = resp.body())
        } catch (ex: Exception) {
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            LoadSample(group = group, endpoint = "$method $path", statusCode = -1, durationMs = elapsedMs, error = ex.toString())
        }
    }

    fun runConcurrent(tasks: List<() -> LoadSample>, timeoutSeconds: Long = 120): List<LoadSample> {
        val startGate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(tasks.size)
        try {
            val futures = tasks.map { task ->
                pool.submit(Callable {
                    startGate.await()
                    task()
                })
            }
            startGate.countDown()
            return futures.map { it.get(timeoutSeconds, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    companion object {
        fun computeStats(group: String, samples: List<LoadSample>): GroupStats {
            require(samples.isNotEmpty()) { "No samples recorded for $group" }
            val sorted = samples.map { it.durationMs }.sorted()
            val n = sorted.size
            fun pct(p: Double): Long {
                val rank = ceil(p * n).toInt().coerceIn(1, n)
                return sorted[rank - 1]
            }
            return GroupStats(
                group = group,
                count = n,
                statusCounts = samples.groupingBy { it.statusCode }.eachCount(),
                minMs = sorted.first(),
                p50Ms = pct(0.50),
                p95Ms = pct(0.95),
                p99Ms = pct(0.99),
                maxMs = sorted.last(),
                meanMs = sorted.average()
            )
        }

        fun summarizeByGroup(samples: List<LoadSample>): Map<String, GroupStats> =
            samples.groupBy { it.group }.mapValues { (group, groupSamples) -> computeStats(group, groupSamples) }

        fun printReport(title: String, stats: Map<String, GroupStats>, aggregateGroups: Map<String, List<LoadSample>> = emptyMap()) {
            println("=== LOAD BENCHMARK: $title ===")
            println("| Group                    |    N | Statuses           |   Min |   p50 |   p95 |   p99 |   Max |   Mean |")
            println("|--------------------------|-----:|--------------------|------:|------:|------:|------:|------:|-------:|")
            stats.values.forEach { println(it.formatRow()) }
            aggregateGroups.forEach { (name, items) ->
                if (items.isNotEmpty()) {
                    println(computeStats(name, items).formatRow())
                }
            }
            println("=== END BENCHMARK ===")
        }

        fun assertAllStatusesIn(samples: List<LoadSample>, allowed: Set<Int>) {
            val bad = samples.filter { it.statusCode !in allowed }
            assertTrue(bad.isEmpty()) {
                "Unexpected HTTP statuses (${bad.size}): " +
                    bad.take(5).joinToString("; ") { "${it.group} -> ${it.statusCode} ${it.error ?: it.body.take(180)}" }
            }
        }

        fun assertP95AtMost(stats: GroupStats, maxAllowedMs: Long) {
            assertTrue(stats.p95Ms <= maxAllowedMs) {
                "Group '${stats.group}' p95=${stats.p95Ms}ms exceeded threshold ${maxAllowedMs}ms (max=${stats.maxMs}ms, mean=${"%.1f".format(stats.meanMs)}ms)"
            }
        }
    }
}
