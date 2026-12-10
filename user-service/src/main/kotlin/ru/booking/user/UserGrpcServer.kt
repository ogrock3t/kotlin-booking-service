package ru.booking.user

import io.grpc.Server
import io.grpc.health.v1.HealthCheckResponse.ServingStatus
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import io.grpc.netty.shaded.io.netty.handler.ssl.ClientAuth
import io.grpc.protobuf.services.HealthStatusManager
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import ru.booking.contract.users.v1.UserCatalogGrpc
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@Component
class UserGrpcServer(
    private val settings: UserSettings,
    private val endpoint: UserGrpcEndpoint,
    private val interceptor: UserGrpcInterceptor,
    private val database: UserDatabase,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var running: Running? = null

    @Volatile
    private var listenPort = settings.grpcPort

    val port: Int
        get() = listenPort

    @Synchronized
    override fun start() {
        if (running != null) return
        val executor =
            ThreadPoolExecutor(
                settings.rpcThreads,
                settings.rpcThreads,
                0,
                TimeUnit.MILLISECONDS,
                ArrayBlockingQueue(settings.rpcQueueSize),
            )
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        val health = HealthStatusManager()
        setHealth(health, ServingStatus.NOT_SERVING)
        try {
            val tls = settings.tls
            val ssl =
                GrpcSslContexts.forServer(File(tls.certificateFile), File(tls.privateKeyFile))
                    .trustManager(File(tls.caFile))
                    .clientAuth(ClientAuth.REQUIRE)
                    .build()
            val server =
                NettyServerBuilder.forPort(listenPort)
                    .sslContext(ssl)
                    .executor(executor)
                    .maxInboundMessageSize(settings.maxInboundMessageBytes)
                    .maxInboundMetadataSize(settings.maxInboundMetadataBytes)
                    .maxConcurrentCallsPerConnection(settings.maxConcurrentCallsPerConnection)
                    .keepAliveTime(settings.keepAliveSeconds, TimeUnit.SECONDS)
                    .keepAliveTimeout(settings.keepAliveTimeoutSeconds, TimeUnit.SECONDS)
                    .maxConnectionIdle(settings.maxConnectionIdleSeconds, TimeUnit.SECONDS)
                    .maxConnectionAge(settings.maxConnectionAgeSeconds, TimeUnit.SECONDS)
                    .maxConnectionAgeGrace(settings.maxConnectionAgeGraceSeconds, TimeUnit.SECONDS)
                    .intercept(interceptor)
                    .addService(endpoint)
                    .addService(health.healthService)
                    .build().start()
            listenPort = server.port
            running = Running(server, health, executor, scheduler)
            scheduler.scheduleWithFixedDelay(
                {
                    val status = if (runCatching { database.ping() }.isSuccess) ServingStatus.SERVING else ServingStatus.NOT_SERVING
                    setHealth(health, status)
                },
                0,
                settings.healthIntervalMillis,
                TimeUnit.MILLISECONDS,
            )
            log.info("User gRPC server listening with mTLS on port {}", port)
        } catch (error: Exception) {
            running?.server?.shutdownNow()
            running = null
            executor.shutdownNow()
            scheduler.shutdownNow()
            throw error
        }
    }

    override fun isRunning(): Boolean = running != null

    fun awaitTermination() {
        running?.server?.awaitTermination()
    }

    @Synchronized
    override fun stop() {
        val current = running ?: return
        log.info("Stopping user gRPC server")
        current.health.enterTerminalState()
        current.scheduler.shutdownNow()
        current.server.shutdown()
        try {
            if (!current.server.awaitTermination(settings.grpcShutdownTimeoutSeconds, TimeUnit.SECONDS)) {
                log.warn("Forcing user gRPC shutdown after {} seconds", settings.grpcShutdownTimeoutSeconds)
                current.server.shutdownNow()
            }
        } catch (_: InterruptedException) {
            log.warn("Forcing interrupted user gRPC shutdown")
            current.server.shutdownNow()
            Thread.currentThread().interrupt()
        } finally {
            current.executor.shutdown()
            running = null
        }
    }

    private fun setHealth(
        health: HealthStatusManager,
        status: ServingStatus,
    ) {
        health.setStatus(HealthStatusManager.SERVICE_NAME_ALL_SERVICES, status)
        health.setStatus(UserCatalogGrpc.SERVICE_NAME, status)
    }

    private data class Running(
        val server: Server,
        val health: HealthStatusManager,
        val executor: ExecutorService,
        val scheduler: ScheduledExecutorService,
    )
}
