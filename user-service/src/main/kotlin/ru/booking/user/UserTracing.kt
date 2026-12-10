package ru.booking.user

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.exporter.otlp.trace.OtlpGrpcSpanExporter
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class UserTracing {
    @Bean(destroyMethod = "close")
    fun userTelemetry(settings: UserSettings): OpenTelemetrySdk {
        val resource = Resource.getDefault().merge(Resource.create(Attributes.of(AttributeKey.stringKey("service.name"), "user-service")))
        val provider = SdkTracerProvider.builder().setResource(resource)
        if (settings.otlpTracesEndpoint.isNotBlank()) {
            val exporter = OtlpGrpcSpanExporter.builder().setEndpoint(settings.otlpTracesEndpoint).build()
            provider.addSpanProcessor(BatchSpanProcessor.builder(exporter).build())
        }
        return OpenTelemetrySdk.builder()
            .setTracerProvider(provider.build())
            .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
            .build()
    }
}
