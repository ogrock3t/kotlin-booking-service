package ru.booking.user

import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

@ConfigurationProperties("app.user")
@Validated
data class UserSettings(
    @field:Min(0) @field:Max(65535) val grpcPort: Int,
    @field:Positive val grpcShutdownTimeoutSeconds: Long,
    @field:Min(1) @field:Max(100) val pageSize: Int,
    @field:Positive val maxPageOffset: Long,
    @field:Positive val dbBudgetMillis: Int,
    @field:Positive val dbThreads: Int,
    @field:Positive val rpcThreads: Int,
    @field:Positive val rpcQueueSize: Int,
    @field:Positive val maxConcurrentCallsPerConnection: Int,
    @field:Positive val maxInboundMessageBytes: Int,
    @field:Positive val maxInboundMetadataBytes: Int,
    @field:Positive val keepAliveSeconds: Long,
    @field:Positive val keepAliveTimeoutSeconds: Long,
    @field:Positive val maxConnectionIdleSeconds: Long,
    @field:Positive val maxConnectionAgeSeconds: Long,
    @field:Positive val maxConnectionAgeGraceSeconds: Long,
    @field:Positive val healthIntervalMillis: Long,
    @field:Positive val invalidKeyAlertThreshold: Long,
    @field:Positive val invalidKeyAlertIntervalMillis: Long,
    val otlpTracesEndpoint: String,
    @field:NotBlank val pepperFile: String,
    @field:Valid val tls: Tls,
    val bootstrap: Bootstrap,
    val demoAdminEmail: String = "",
    val demoClientEmail: String = "",
) {
    data class Tls(
        @field:NotBlank val caFile: String,
        @field:NotBlank val certificateFile: String,
        @field:NotBlank val privateKeyFile: String,
        @field:NotBlank val bookingIdentity: String,
        @field:NotBlank val healthIdentity: String,
    ) {
        init {
            require(bookingIdentity != healthIdentity) { "The booking and health certificate identities must differ" }
        }
    }

    class Bootstrap(val name: String, val email: String, val apiKey: String, val rotateAdminKey: Boolean)
}
