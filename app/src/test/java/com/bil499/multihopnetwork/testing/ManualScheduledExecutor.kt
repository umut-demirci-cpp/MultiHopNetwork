package com.bil499.multihopnetwork.testing

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.Delayed
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/*
 * Unit testler için elle ilerletilen zamanlayıcı.
 *
 * Gerçek zaman beklemez: advanceBy(ms) çağrılınca o süre içinde
 * zamanı gelen görevleri sırayla, aynı iş parçacığında çalıştırır.
 * Modüllere "now" olarak { executor.now } verilir; böylece saat ve
 * zamanlayıcı birlikte ilerler.
 *
 * execute() görevi hemen çalıştırır.
 */
class ManualScheduledExecutor : AbstractExecutorService(), ScheduledExecutorService {

    // Şu anki sahte zaman (ms).
    var now = 0L
        private set

    private val tasks = mutableListOf<Task>()
    private var nextOrder = 0L
    private var shutdown = false

    private inner class Task(
        var dueAt: Long,
        val period: Long,
        val action: () -> Unit
    ) : ScheduledFuture<Any?> {

        // Aynı anda gelen görevler eklenme sırasıyla çalışır.
        var order = nextOrder++
        var cancelled = false
        var done = false

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
            if (done || cancelled) {
                return false
            }
            cancelled = true
            tasks.remove(this)
            return true
        }

        override fun isCancelled() = cancelled
        override fun isDone() = done || cancelled
        override fun get(): Any? = null
        override fun get(timeout: Long, unit: TimeUnit): Any? = null

        override fun getDelay(unit: TimeUnit): Long =
            unit.convert(dueAt - now, TimeUnit.MILLISECONDS)

        override fun compareTo(other: Delayed): Int =
            getDelay(TimeUnit.MILLISECONDS)
                .compareTo(other.getDelay(TimeUnit.MILLISECONDS))
    }

    /*
     * Zamanı ms kadar ilerletir ve zamanı gelen görevleri çalıştırır.
     */
    fun advanceBy(ms: Long) {

        val target = now + ms

        while (true) {
            val next = tasks
                .filter { it.dueAt <= target }
                .minWithOrNull(compareBy<Task>({ it.dueAt }, { it.order }))
                ?: break

            now = next.dueAt
            tasks.remove(next)
            next.action()

            if (next.period > 0 && !next.cancelled) {
                next.dueAt += next.period
                next.order = nextOrder++
                tasks.add(next)
            } else {
                next.done = true
            }
        }

        now = target
    }

    // Bekleyen (iptal edilmemiş) görev sayısı.
    val pendingTaskCount: Int
        get() = tasks.size

    private fun add(delayMs: Long, periodMs: Long, action: () -> Unit): Task {
        val task = Task(now + delayMs, periodMs, action)
        tasks.add(task)
        return task
    }

    override fun execute(command: Runnable) {
        command.run()
    }

    override fun schedule(
        command: Runnable,
        delay: Long,
        unit: TimeUnit
    ): ScheduledFuture<*> = add(unit.toMillis(delay), 0) { command.run() }

    @Suppress("UNCHECKED_CAST")
    override fun <V> schedule(
        callable: Callable<V>,
        delay: Long,
        unit: TimeUnit
    ): ScheduledFuture<V> =
        add(unit.toMillis(delay), 0) { callable.call() } as ScheduledFuture<V>

    override fun scheduleAtFixedRate(
        command: Runnable,
        initialDelay: Long,
        period: Long,
        unit: TimeUnit
    ): ScheduledFuture<*> =
        add(unit.toMillis(initialDelay), unit.toMillis(period)) { command.run() }

    override fun scheduleWithFixedDelay(
        command: Runnable,
        initialDelay: Long,
        delay: Long,
        unit: TimeUnit
    ): ScheduledFuture<*> =
        add(unit.toMillis(initialDelay), unit.toMillis(delay)) { command.run() }

    override fun shutdown() {
        shutdown = true
        tasks.clear()
    }

    override fun shutdownNow(): MutableList<Runnable> {
        shutdown()
        return mutableListOf()
    }

    override fun isShutdown() = shutdown
    override fun isTerminated() = shutdown
    override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
}
