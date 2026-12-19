package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Selects only explicitly represented combinations. It never guesses that an
 * advertised 8K surface is physically produced.
 */
public final class SuperSteadyPlanner {
    public static final class Request {
        private final String sessionId;
        private final String destinationKey;
        private final SuperSteadyCapability.Size outputSize;
        private final SuperSteadyCapability.Codec codec;
        private final int framesPerSecond;
        private final int bitrateBps;
        private final List<String> fallbackCombinationIds;

        public Request(
                String sessionId,
                String destinationKey,
                SuperSteadyCapability.Size outputSize,
                SuperSteadyCapability.Codec codec,
                int framesPerSecond,
                int bitrateBps,
                List<String> fallbackCombinationIds) {
            requireText(sessionId, "sessionId");
            requireText(destinationKey, "destinationKey");
            Objects.requireNonNull(outputSize, "outputSize");
            Objects.requireNonNull(codec, "codec");
            if (framesPerSecond <= 0 || bitrateBps <= 0) {
                throw new IllegalArgumentException("fps and bitrate must be positive");
            }
            this.sessionId = sessionId;
            this.destinationKey = destinationKey;
            this.outputSize = outputSize;
            this.codec = codec;
            this.framesPerSecond = framesPerSecond;
            this.bitrateBps = bitrateBps;
            this.fallbackCombinationIds = immutableCopy(fallbackCombinationIds);
        }

        public String sessionId() {
            return sessionId;
        }

        public String destinationKey() {
            return destinationKey;
        }

        public SuperSteadyCapability.Size outputSize() {
            return outputSize;
        }

        public SuperSteadyCapability.Codec codec() {
            return codec;
        }

        public int framesPerSecond() {
            return framesPerSecond;
        }

        public int bitrateBps() {
            return bitrateBps;
        }

        public List<String> fallbackCombinationIds() {
            return fallbackCombinationIds;
        }
    }

    private final SuperSteadyGuardrails guardrails;

    public SuperSteadyPlanner(SuperSteadyGuardrails guardrails) {
        this.guardrails = Objects.requireNonNull(guardrails, "guardrails");
    }

    public SuperSteadyOutputPlan plan(
            Request request, List<SuperSteadyCapability> deviceCapabilities) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(deviceCapabilities, "deviceCapabilities");

        List<SuperSteadyCapability> verified = verifiedCombinations(deviceCapabilities);
        SuperSteadyCapability selected = uniqueExactMatch(request, verified);
        boolean usedFallback = false;
        if (selected == null) {
            selected = selectFallback(request, verified);
            usedFallback = selected != null;
        }
        if (selected == null) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                    "no physical producer/encoder combination supports "
                            + request.outputSize + " " + request.codec
                            + " " + request.framesPerSecond + "fps; verified combinations: "
                            + summarize(verified));
        }

        SuperSteadyOutputPlan.Classification classification =
                selected.isGenuine8kTo4k()
                        ? SuperSteadyOutputPlan.Classification.GENUINE_8K_OVERSCAN_4K
                        : SuperSteadyOutputPlan.Classification.VERIFIED_EXACT_COMBINATION;
        int bitrate = Math.max(
                selected.minimumBitrateBps(),
                Math.min(request.bitrateBps, selected.maximumBitrateBps()));
        SuperSteadyOutputPlan plan = new SuperSteadyOutputPlan(
                request.sessionId,
                request.destinationKey,
                selected,
                classification,
                request.bitrateBps,
                bitrate);
        if (usedFallback && classification
                == SuperSteadyOutputPlan.Classification.GENUINE_8K_OVERSCAN_4K
                && !selected.outputSize().equals(request.outputSize)) {
            throw new AssertionError("fallback classification cannot change requested 4K identity");
        }
        return plan;
    }

    /** Exact, physical, independently verified combinations available on this device. */
    public List<SuperSteadyCapability> verifiedCombinations(
            List<SuperSteadyCapability> deviceCapabilities) {
        Objects.requireNonNull(deviceCapabilities, "deviceCapabilities");
        double minimumOverscan = guardrails.minimumRequiredOverscanRatio();
        List<SuperSteadyCapability> result = new ArrayList<>();
        for (SuperSteadyCapability capability : deviceCapabilities) {
            if (capability == null
                    || !capability.producerProof()
                    .verifiesPhysicalProduction(capability.sourceSize())) {
                continue;
            }
            double widthRatio = (double) capability.sourceSize().width
                    / capability.outputSize().width;
            double heightRatio = (double) capability.sourceSize().height
                    / capability.outputSize().height;
            if (widthRatio + 1e-12 >= minimumOverscan
                    && heightRatio + 1e-12 >= minimumOverscan) {
                result.add(capability);
            }
        }
        return Collections.unmodifiableList(result);
    }

    private SuperSteadyCapability uniqueExactMatch(
            Request request, List<SuperSteadyCapability> verified) {
        List<SuperSteadyCapability> matches = new ArrayList<>();
        for (SuperSteadyCapability capability : verified) {
            if (capability.supportsExact(
                    request.outputSize, request.codec, request.framesPerSecond)) {
                matches.add(capability);
            }
        }
        if (matches.size() > 1) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                    "more than one physical producer matches the requested exact combination: "
                            + summarize(matches));
        }
        return matches.isEmpty() ? null : matches.get(0);
    }

    private SuperSteadyCapability selectFallback(
            Request request, List<SuperSteadyCapability> verified) {
        for (String combinationId : request.fallbackCombinationIds) {
            for (SuperSteadyCapability capability : verified) {
                if (combinationId.equals(capability.combinationId())) {
                    return capability;
                }
            }
        }
        return null;
    }

    private static String summarize(List<SuperSteadyCapability> capabilities) {
        if (capabilities.isEmpty()) return "none";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < capabilities.size(); i++) {
            if (i != 0) out.append(", ");
            SuperSteadyCapability capability = capabilities.get(i);
            out.append(capability.combinationId())
                    .append(' ')
                    .append(capability.sourceSize())
                    .append("->")
                    .append(capability.outputSize())
                    .append(' ')
                    .append(capability.codec())
                    .append(' ')
                    .append(capability.framesPerSecond())
                    .append("fps");
        }
        return out.toString();
    }

    private static List<String> immutableCopy(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> copy = new ArrayList<>(values.size());
        for (String value : values) {
            requireText(value, "fallbackCombinationId");
            copy.add(value);
        }
        return Collections.unmodifiableList(copy);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }
}
