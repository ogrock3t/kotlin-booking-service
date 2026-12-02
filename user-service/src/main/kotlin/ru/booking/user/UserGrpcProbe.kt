package ru.booking.user

import io.grpc.health.v1.HealthCheckRequest
import io.grpc.health.v1.HealthCheckResponse.ServingStatus
import io.grpc.health.v1.HealthGrpc
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder
import ru.booking.contract.users.v1.UserCatalogGrpc
import java.io.File
import java.util.concurrent.TimeUnit

internal fun checkUserReadiness(): Boolean {
    val env = System.getenv()
    return runCatching {
        val ssl =
            GrpcSslContexts.forClient()
                .trustManager(File(env["USER_TLS_CA_FILE"] ?: ".local/user-security/ca.pem"))
                .keyManager(
                    File(env["USER_HEALTH_TLS_CERT_FILE"] ?: ".local/user-security/health.pem"),
                    File(env["USER_HEALTH_TLS_KEY_FILE"] ?: ".local/user-security/health-key.pem"),
                ).build()
        val channel =
            NettyChannelBuilder.forAddress(
                env["USER_HEALTH_HOST"] ?: "localhost",
                env["USER_GRPC_PORT"]?.toInt() ?: 9091,
            ).sslContext(ssl).build()
        try {
            val request = HealthCheckRequest.newBuilder().setService(UserCatalogGrpc.SERVICE_NAME).build()
            val stub =
                HealthGrpc.newBlockingStub(channel)
                    .withDeadlineAfter(env["USER_HEALTH_PROBE_TIMEOUT_MS"]?.toLong() ?: 2000, TimeUnit.MILLISECONDS)
            stub.check(request).status == ServingStatus.SERVING
        } finally {
            channel.shutdownNow()
        }
    }.getOrDefault(false)
}
