package io.osvaldas.api.tracing

import static io.opentelemetry.sdk.trace.samplers.SamplingDecision.DROP
import static io.opentelemetry.sdk.trace.samplers.SamplingDecision.RECORD_AND_SAMPLE

import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import io.opentelemetry.context.Context
import spock.lang.Specification
import spock.lang.Subject

class IncomingRequestSamplerSpec extends Specification {

    static final String TRACE_ID = '0af7651916cd43dd8448eb211c80319c'

    static final String PARENT_SPAN_ID = 'b7ad6b7169203331'

    @Subject
    IncomingRequestSampler sampler = new IncomingRequestSampler()

    void 'should #decision a span of kind #kind without a parent'() {
        expect:
            sampler.shouldSample(Context.root(), TRACE_ID, 'span', kind, Attributes.empty(), []).decision == decision
        where:
            kind              || decision
            SpanKind.SERVER   || RECORD_AND_SAMPLE
            SpanKind.INTERNAL || DROP
            SpanKind.CLIENT   || DROP
            SpanKind.PRODUCER || DROP
            SpanKind.CONSUMER || DROP
    }

    void 'should #decision a span of kind #kind whose remote parent has sampled flag #flags'() {
        given:
            SpanContext parent = SpanContext.createFromRemoteParent(TRACE_ID, PARENT_SPAN_ID, flags, TraceState.default)
            Context context = Context.root().with(Span.wrap(parent))
        expect:
            sampler.shouldSample(context, TRACE_ID, 'span', kind, Attributes.empty(), []).decision == decision
        where:
            flags                   | kind            || decision
            TraceFlags.sampled      | SpanKind.SERVER || RECORD_AND_SAMPLE
            TraceFlags.sampled      | SpanKind.CLIENT || RECORD_AND_SAMPLE
            TraceFlags.default      | SpanKind.SERVER || DROP
            TraceFlags.default      | SpanKind.CLIENT || DROP
    }

}
