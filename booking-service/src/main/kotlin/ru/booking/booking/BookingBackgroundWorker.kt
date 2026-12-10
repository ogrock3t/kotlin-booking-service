package ru.booking.booking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.web.context.WebServerGracefulShutdownLifecycle
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import ru.booking.booking.history.BookingOutboxPublisher
import ru.booking.booking.room.RoomDeletionService
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Component
class BookingBackgroundWorker(
    private val outbox: BookingOutboxPublisher,
    private val deletions: RoomDeletionService,
    @Value("\${app.worker.outbox-poll-interval-ms}") private val outboxPollMillis: Long,
    @Value("\${app.worker.deletion-poll-interval-ms}") private val deletionPollMillis: Long,
    @Value("\${app.worker.retry-delay-ms}") private val retryDelayMillis: Long,
    @Value("\${app.worker.shutdown-timeout-ms}") private val shutdownTimeoutMillis: Long,
    @Value("\${app.worker.cancel-timeout-ms}") private val cancelTimeoutMillis: Long,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var running = false
    private var jobs = emptyList<Job>()

    override fun start() {
        running = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        jobs =
            listOf(
                scope.launch { work("publish booking events", outboxPollMillis.milliseconds, outbox::publishBatch) },
                scope.launch {
                    work("finish room deletions", deletionPollMillis.milliseconds) {
                        deletions.resumePending()
                        false
                    }
                },
            )
    }

    override fun isRunning(): Boolean = running

    override fun getPhase(): Int = WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE - 1

    override fun stop() {
        running = false
        runBlocking {
            if (withTimeoutOrNull(shutdownTimeoutMillis.milliseconds) { jobs.joinAll() } == null) {
                jobs.forEach { it.cancel() }
                withTimeoutOrNull(cancelTimeoutMillis.milliseconds) { jobs.joinAll() }
            }
        }
    }

    private suspend fun work(
        name: String,
        idleDelay: Duration,
        action: suspend () -> Boolean,
    ) {
        while (running) {
            try {
                val didWork = action()
                if (!didWork) {
                    delay(idleDelay)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.warn("Failed to {}; will retry", name, error)
                delay(retryDelayMillis.milliseconds)
            }
        }
    }
}
