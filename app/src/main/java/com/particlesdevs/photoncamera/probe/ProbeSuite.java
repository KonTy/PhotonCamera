package com.particlesdevs.photoncamera.probe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sequential, cancellable, deadline-bound capability probes. Pure Java so the
 * state machine runs on the host; Android work lives in the {@link Probe}s.
 */
public final class ProbeSuite {
    /** Evidence ladder. Capabilities-only or open-only is never VERIFIED. */
    public enum State { ADVERTISED, OPENED, VERIFIED, UNVERIFIED, FAILED, UNSTABLE }

    public static final class Result {
        public final String id;
        public final State state;
        public final String phase;
        public final String detail;
        public final long timestampMs;
        public final long durationMs;

        public Result(String id, State state, String phase, String detail, long timestampMs, long durationMs) {
            this.id = id; this.state = state; this.phase = phase == null ? "" : phase;
            this.detail = detail == null ? "" : detail;
            this.timestampMs = timestampMs; this.durationMs = durationMs;
        }
    }

    /** Cooperative cancel/deadline token handed to a probe. */
    public static final class Token {
        private volatile boolean cancelled;
        public boolean isCancelled() { return cancelled; }
        void cancel() { cancelled = true; }
    }

    /** Thrown by a probe to report the exact phase that failed. */
    public static final class ProbeFailure extends Exception {
        public final String phase;
        public ProbeFailure(String phase, String message) { super(message); this.phase = phase; }
    }

    public interface Probe {
        String id();
        String label();
        long deadlineMs();
        /** Returns the evidence level reached; throws ProbeFailure on failure. */
        Outcome run(Token token) throws ProbeFailure;
    }

    public static final class Outcome {
        public final State state;
        public final String detail;
        public Outcome(State state, String detail) { this.state = state; this.detail = detail; }
    }

    /** Returns null when safe, or the reason the probe must be skipped. */
    public interface Preflight { String check(Probe probe); }

    public interface Listener {
        void onStart(int index, int total, Probe probe);
        void onResult(int index, int total, Result result);
    }

    public interface Clock { long now(); }

    private final Clock clock;
    private final Preflight preflight;
    private volatile Token current;
    private volatile boolean cancelled;

    public ProbeSuite(Preflight preflight, Clock clock) {
        this.preflight = preflight; this.clock = clock;
    }

    public void cancel() {
        cancelled = true;
        Token t = current;
        if (t != null) t.cancel();
    }

    /** Runs probes one at a time. A cancelled run publishes nothing for the interrupted probe. */
    public Map<String, Result> run(List<? extends Probe> probes, Listener listener) {
        Map<String, Result> out = new LinkedHashMap<>();
        ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "probe-suite");
            t.setDaemon(true);
            return t;
        });
        try {
            int total = probes.size();
            for (int i = 0; i < total && !cancelled; i++) {
                Probe p = probes.get(i);
                if (listener != null) listener.onStart(i, total, p);
                Result r = runOne(pool, p);
                if (r == null) break;
                out.put(p.id(), r);
                if (listener != null) listener.onResult(i, total, r);
            }
        } finally {
            pool.shutdownNow();
        }
        return out;
    }

    private Result runOne(ExecutorService pool, Probe p) {
        long start = clock.now();
        String skip = preflight == null ? null : preflight.check(p);
        if (skip != null) return new Result(p.id(), State.UNVERIFIED, "preflight", skip, start, 0);
        Token token = new Token();
        current = token;
        Future<Outcome> f = pool.submit(() -> p.run(token));
        try {
            Outcome o = f.get(p.deadlineMs(), TimeUnit.MILLISECONDS);
            if (cancelled) return null;
            return new Result(p.id(), o.state, "", o.detail, start, clock.now() - start);
        } catch (TimeoutException e) {
            token.cancel();
            f.cancel(true);
            if (cancelled) return null;
            return new Result(p.id(), State.FAILED, "deadline",
                    "no result within " + p.deadlineMs() + " ms", start, clock.now() - start);
        } catch (InterruptedException e) {
            token.cancel();
            f.cancel(true);
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            if (cancelled) return null;
            Throwable c = e.getCause();
            if (c instanceof ProbeFailure) {
                return new Result(p.id(), State.FAILED, ((ProbeFailure) c).phase, c.getMessage(),
                        start, clock.now() - start);
            }
            return new Result(p.id(), State.FAILED, "exception",
                    String.valueOf(c), start, clock.now() - start);
        } finally {
            current = null;
        }
    }

    /** Fingerprint + results persistence; any fingerprint change invalidates the stored results. */
    public static final class Store {
        public interface Backing { String read(); void write(String value); }

        private final Backing backing;
        public Store(Backing backing) { this.backing = backing; }

        public void save(String fingerprint, Map<String, Result> results, List<String> disabled) {
            StringBuilder sb = new StringBuilder("v1\t").append(esc(fingerprint)).append('\n');
            sb.append("D\t").append(esc(String.join(",", disabled))).append('\n');
            for (Result r : results.values()) {
                sb.append("R\t").append(esc(r.id)).append('\t').append(r.state.name()).append('\t')
                        .append(esc(r.phase)).append('\t').append(esc(r.detail)).append('\t')
                        .append(r.timestampMs).append('\t').append(r.durationMs).append('\n');
            }
            backing.write(sb.toString());
        }

        /** Stored results for exactly this fingerprint, else empty. */
        public Map<String, Result> load(String fingerprint) {
            Map<String, Result> out = new LinkedHashMap<>();
            String raw = backing.read();
            if (raw == null) return out;
            String[] lines = raw.split("\n");
            if (lines.length == 0) return out;
            String[] head = lines[0].split("\t", -1);
            if (head.length != 2 || !"v1".equals(head[0]) || !unesc(head[1]).equals(fingerprint)) return out;
            for (String line : lines) {
                String[] f = line.split("\t", -1);
                if (f.length != 7 || !"R".equals(f[0])) continue;
                try {
                    out.put(unesc(f[1]), new Result(unesc(f[1]), State.valueOf(f[2]), unesc(f[3]),
                            unesc(f[4]), Long.parseLong(f[5]), Long.parseLong(f[6])));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return out;
        }

        public List<String> loadDisabled(String fingerprint) {
            List<String> out = new ArrayList<>();
            String raw = backing.read();
            if (raw == null) return out;
            String[] lines = raw.split("\n");
            String[] head = lines[0].split("\t", -1);
            if (head.length != 2 || !unesc(head[1]).equals(fingerprint)) return out;
            for (String line : lines) {
                String[] f = line.split("\t", -1);
                if (f.length == 2 && "D".equals(f[0]) && !f[1].isEmpty())
                    for (String id : unesc(f[1]).split(",")) if (!id.isEmpty()) out.add(id);
            }
            return out;
        }

        private static String esc(String s) {
            return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
        }

        private static String unesc(String s) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
                } else b.append(c);
            }
            return b.toString();
        }
    }
}
