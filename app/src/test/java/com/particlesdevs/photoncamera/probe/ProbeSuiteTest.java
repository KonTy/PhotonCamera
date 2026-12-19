package com.particlesdevs.photoncamera.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

public class ProbeSuiteTest {
    private interface Body { ProbeSuite.Outcome run(ProbeSuite.Token t) throws Exception; }

    private static ProbeSuite.Probe probe(String id, long deadline, Body body) {
        return new ProbeSuite.Probe() {
            public String id() { return id; }
            public String label() { return id; }
            public long deadlineMs() { return deadline; }
            public ProbeSuite.Outcome run(ProbeSuite.Token t) throws ProbeSuite.ProbeFailure {
                try { return body.run(t); }
                catch (ProbeSuite.ProbeFailure e) { throw e; }
                catch (Exception e) { throw new RuntimeException(e); }
            }
        };
    }

    private static ProbeSuite suite(ProbeSuite.Preflight pf) {
        return new ProbeSuite(pf, System::currentTimeMillis);
    }

    @Test public void statesPhasesAndOrder() {
        List<String> order = new ArrayList<>();
        Map<String, ProbeSuite.Result> r = suite(null).run(Arrays.asList(
                probe("a", 1000, t -> { order.add("a"); return new ProbeSuite.Outcome(ProbeSuite.State.VERIFIED, "ok"); }),
                probe("b", 1000, t -> { throw new ProbeSuite.ProbeFailure("configure", "bad"); }),
                probe("c", 1000, t -> { order.add("c"); return new ProbeSuite.Outcome(ProbeSuite.State.OPENED, "open only"); })), null);
        assertEquals(Arrays.asList("a", "c"), order);
        assertEquals(ProbeSuite.State.VERIFIED, r.get("a").state);
        assertEquals(ProbeSuite.State.FAILED, r.get("b").state);
        assertEquals("configure", r.get("b").phase);
        assertEquals(ProbeSuite.State.OPENED, r.get("c").state);
    }

    @Test public void deadlineFailsOnlyThatProbeAndCancelsToken() {
        AtomicReference<ProbeSuite.Token> seen = new AtomicReference<>();
        Map<String, ProbeSuite.Result> r = suite(null).run(Arrays.asList(
                probe("slow", 100, t -> { seen.set(t); Thread.sleep(5000); return null; }),
                probe("next", 1000, t -> new ProbeSuite.Outcome(ProbeSuite.State.VERIFIED, ""))), null);
        assertEquals("deadline", r.get("slow").phase);
        assertTrue(seen.get().isCancelled());
        assertEquals(ProbeSuite.State.VERIFIED, r.get("next").state);
    }

    @Test public void preflightSkipRunsNothing() {
        AtomicBoolean ran = new AtomicBoolean();
        Map<String, ProbeSuite.Result> r = suite(p -> "hot").run(Collections.singletonList(
                probe("a", 1000, t -> { ran.set(true); return null; })), null);
        assertTrue(!ran.get());
        assertEquals(ProbeSuite.State.UNVERIFIED, r.get("a").state);
        assertEquals("hot", r.get("a").detail);
    }

    @Test public void cancelPublishesNothingForInterruptedProbe() throws Exception {
        ProbeSuite s = suite(null);
        Map<String, ProbeSuite.Result> r = s.run(Arrays.asList(
                probe("a", 1000, t -> new ProbeSuite.Outcome(ProbeSuite.State.VERIFIED, "")),
                probe("b", 5000, t -> { while (!t.isCancelled()) Thread.sleep(5); return null; }),
                probe("c", 1000, t -> new ProbeSuite.Outcome(ProbeSuite.State.VERIFIED, ""))),
                new ProbeSuite.Listener() {
                    public void onStart(int i, int n, ProbeSuite.Probe p) {
                        if (i == 1) new Thread(() -> { try { Thread.sleep(50); } catch (Exception e) { } s.cancel(); }).start();
                    }
                    public void onResult(int i, int n, ProbeSuite.Result res) { }
                });
        assertEquals(Collections.singleton("a"), r.keySet());
    }

    @Test public void storeRoundTripsAndInvalidatesOnFingerprintChange() {
        String[] mem = new String[1];
        ProbeSuite.Store store = new ProbeSuite.Store(new ProbeSuite.Store.Backing() {
            public String read() { return mem[0]; }
            public void write(String v) { mem[0] = v; }
        });
        Map<String, ProbeSuite.Result> m = new java.util.LinkedHashMap<>();
        m.put("lens-2", new ProbeSuite.Result("lens-2", ProbeSuite.State.VERIFIED, "", "tab\there\nnl", 5, 7));
        store.save("fp1", m, Arrays.asList("hfr-240"));
        assertEquals("tab\there\nnl", store.load("fp1").get("lens-2").detail);
        assertEquals(ProbeSuite.State.VERIFIED, store.load("fp1").get("lens-2").state);
        assertEquals(Arrays.asList("hfr-240"), store.loadDisabled("fp1"));
        assertTrue(store.load("fp2").isEmpty());
        assertTrue(store.loadDisabled("fp2").isEmpty());
    }
}
