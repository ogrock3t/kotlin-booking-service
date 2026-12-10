package ru.booking.user

import io.grpc.Context
import io.grpc.Contexts
import jakarta.annotation.PreDestroy
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceUtils
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionTimedOutException
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

@Component
class UserDatabase(
    transactionManager: PlatformTransactionManager,
    private val dataSource: DataSource,
    private val jdbc: JdbcClient,
    private val settings: UserSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val reads = TransactionTemplate(transactionManager).apply { isReadOnly = true }
    private val writes = TransactionTemplate(transactionManager)
    private val cancellations = Executors.newVirtualThreadPerTaskExecutor()

    fun <T> read(operation: () -> T): T = transact(reads, operation)

    fun <T> write(operation: () -> T): T = transact(writes, operation)

    fun ping() = read { jdbc.sql("SELECT 1 FROM users LIMIT 0").query(Int::class.java).list() }

    private fun <T> transact(
        template: TransactionTemplate,
        operation: () -> T,
    ): T {
        val context = Context.current()
        val started = System.nanoTime()

        fun remainingMillis(): Long {
            Contexts.statusFromCancelled(context)?.let { throw it.asRuntimeException() }
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            val localBudget = settings.dbBudgetMillis - elapsed
            val result = minOf(localBudget, context.deadline?.timeRemaining(TimeUnit.MILLISECONDS) ?: localBudget)
            if (result <= 0) throw TransactionTimedOutException("User database deadline exceeded")
            return result
        }

        remainingMillis()
        return checkNotNull(
            template.execute {
                val connection = DataSourceUtils.getConnection(dataSource).unwrap(PGConnection::class.java)
                val cancelQuery = CancelQuery(connection)
                context.addListener(cancelQuery, cancellations)
                TransactionSynchronizationManager.registerSynchronization(
                    object : TransactionSynchronization {
                        override fun beforeCommit(readOnly: Boolean) {
                            unregister()
                            remainingMillis()
                        }

                        override fun beforeCompletion() = unregister()

                        private fun unregister() {
                            context.removeListener(cancelQuery)
                            cancelQuery.finish()
                        }
                    },
                )
                jdbc.sql("SELECT set_config('statement_timeout', :timeout, true), set_config('transaction_timeout', :timeout, true)")
                    .param("timeout", "${remainingMillis()}ms")
                    .query().listOfRows()
                TransactionResult(operation())
            },
        ).value
    }

    @PreDestroy
    fun close() {
        cancellations.shutdown()
    }

    private inner class CancelQuery(private val connection: PGConnection) : Context.CancellationListener {
        private var running = true

        @Synchronized
        override fun cancelled(context: Context) {
            if (!running) return
            runCatching { connection.cancelQuery() }.onFailure { log.debug("PostgreSQL cancellation could not be delivered") }
        }

        @Synchronized
        fun finish() {
            running = false
        }
    }

    private data class TransactionResult<T>(val value: T)
}
