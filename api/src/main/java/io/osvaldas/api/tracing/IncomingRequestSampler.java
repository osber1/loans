package io.osvaldas.api.tracing;

import java.util.List;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import io.opentelemetry.sdk.trace.samplers.SamplingResult;

public class IncomingRequestSampler implements Sampler {

    private final Sampler serverSpans = Sampler.parentBased(Sampler.alwaysOn());

    // Scheduler runs, queue polls and the like would each start a trace of their own
    private final Sampler otherSpans = Sampler.parentBased(Sampler.alwaysOff());

    @Override
    public SamplingResult shouldSample(Context parentContext, String traceId, String name, SpanKind spanKind,
                                       Attributes attributes, List<LinkData> parentLinks) {
        Sampler sampler = spanKind == SpanKind.SERVER ? serverSpans : otherSpans;
        return sampler.shouldSample(parentContext, traceId, name, spanKind, attributes, parentLinks);
    }

    @Override
    public String getDescription() {
        return "IncomingRequestSampler";
    }
}
