package ru.booking.user

import io.grpc.Context
import io.grpc.Contexts
import io.grpc.ForwardingServerCall
import io.grpc.ForwardingServerCallListener
import io.grpc.Grpc
import io.grpc.Metadata
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.Status
import io.grpc.health.v1.HealthGrpc
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.context.propagation.TextMapGetter
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.stereotype.Component
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLPeerUnverifiedException
import io.opentelemetry.context.Context as TraceContext

@Component
class UserGrpcInterceptor(
    private val settings: UserSettings,
    private val telemetry: OpenTelemetry,
) : ServerInterceptor {
    private val log = LoggerFactory.getLogger(javaClass)
    private val requestIdFormat = Regex("[A-Za-z0-9._-]{1,64}")
    private val rejectedKeys = AtomicLong()
    private val lastKeyWarning = AtomicLong()
    private val tracer = telemetry.getTracer("ru.booking.user.grpc")

    override fun <ReqT : Any?, RespT : Any?> interceptCall(
        call: ServerCall<ReqT, RespT>,
        headers: Metadata,
        next: ServerCallHandler<ReqT, RespT>,
    ): ServerCall.Listener<ReqT> {
        val method = call.methodDescriptor.bareMethodName
        val requestId = headers.get(requestIdHeader)?.takeIf(requestIdFormat::matches) ?: UUID.randomUUID().toString()
        val parent = telemetry.propagators.textMapPropagator.extract(TraceContext.current(), headers, metadataGetter)
        val span = tracer.spanBuilder(call.methodDescriptor.fullMethodName).setParent(parent).setSpanKind(SpanKind.SERVER).startSpan()
        val traceId = span.spanContext.traceId
        val completed = AtomicBoolean()

        fun record(status: Status) {
            if (!completed.compareAndSet(false, true)) return
            span.setAttribute("rpc.system", "grpc")
            span.setAttribute("rpc.grpc.status_code", status.code.value().toLong())
            if (!status.isOk) span.setStatus(StatusCode.ERROR)
            span.end()
            MDC.putCloseable("request_id", requestId).use {
                log.atDebug().addKeyValue("rpc", method).addKeyValue("status", status.code.name)
                    .addKeyValue("trace_id", traceId).log("User gRPC call finished")
            }
            if (method == "ResolveActor" && status.code == Status.Code.UNAUTHENTICATED) countRejectedKey()
        }
        val observed =
            object : ForwardingServerCall.SimpleForwardingServerCall<ReqT, RespT>(call) {
                override fun close(
                    status: Status,
                    trailers: Metadata,
                ) {
                    record(status)
                    trailers.put(requestIdHeader, requestId)
                    super.close(status, trailers)
                }
            }
        val identities = peerIdentities(call)
        val isHealth = call.methodDescriptor.serviceName == HealthGrpc.SERVICE_NAME
        val allowed = settings.tls.bookingIdentity in identities || (isHealth && settings.tls.healthIdentity in identities)
        if (!allowed) {
            observed.close(Status.PERMISSION_DENIED.withDescription("Client certificate is not authorized for this service"), Metadata())
            return object : ServerCall.Listener<ReqT>() {}
        }
        val context = Context.current().withValues(requestIdKey, requestId, traceIdKey, traceId)
        val listener = Contexts.interceptCall(context, observed, headers, next)
        return object : ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT>(listener) {
            override fun onCancel() {
                record(Contexts.statusFromCancelled(context) ?: Status.CANCELLED)
                super.onCancel()
            }
        }
    }

    private fun peerIdentities(call: ServerCall<*, *>): Set<String> =
        try {
            val certificate = call.attributes.get(Grpc.TRANSPORT_ATTR_SSL_SESSION)?.peerCertificates?.firstOrNull() as? X509Certificate
            certificate?.subjectAlternativeNames.orEmpty().mapNotNull { entry ->
                if (entry.firstOrNull() == DNS_SAN) entry.getOrNull(1) as? String else null
            }.toSet()
        } catch (_: SSLPeerUnverifiedException) {
            emptySet()
        }

    private fun countRejectedKey() {
        val rejected = rejectedKeys.incrementAndGet()
        val now = System.currentTimeMillis()
        val previous = lastKeyWarning.get()
        if (rejected >= settings.invalidKeyAlertThreshold && now - previous >= settings.invalidKeyAlertIntervalMillis &&
            lastKeyWarning.compareAndSet(previous, now)
        ) {
            log.warn("Rejected user keys since the previous alert: {}", rejectedKeys.getAndSet(0))
        }
    }

    companion object {
        val requestIdKey: Context.Key<String> = Context.key("request-id")
        val traceIdKey: Context.Key<String> = Context.key("trace-id")
        private val requestIdHeader = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER)
        private val metadataGetter =
            object : TextMapGetter<Metadata> {
                override fun keys(carrier: Metadata): Iterable<String> = carrier.keys()

                override fun get(
                    carrier: Metadata?,
                    key: String,
                ): String? =
                    carrier?.get(
                        Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER),
                    )
            }
        private const val DNS_SAN = 2
    }
}
