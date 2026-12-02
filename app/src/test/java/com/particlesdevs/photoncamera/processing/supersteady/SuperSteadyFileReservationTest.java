package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyFileReservationTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void reservationRejectsUnverifiedProvenanceAndKeepsOwnership()
            throws Exception {
        Path source = temporary.newFile("source.mp4").toPath();
        Path output = temporary.getRoot().toPath().resolve("SUPER_STEADY.mp4");
        SuperSteadyOutputPlan plan = SuperSteadyTestFixtures.plan8k30(
                SuperSteadyTestFixtures.guardrails());
        SuperSteadyFileReservation reservation =
                SuperSteadyFileReservation.reserveNew(
                        plan,
                        source,
                        output,
                        temporary.getRoot().toPath(),
                        90,
                        false);
        assertTrue(Files.exists(output));
        assertTrue(Files.exists(reservation.encoderTarget().manifestTemporary));
        assertEquals(0, Files.size(output));

        Files.write(
                reservation.encoderTarget().temporary,
                "video".getBytes(StandardCharsets.UTF_8));
        Files.write(
                reservation.encoderTarget().manifestTemporary,
                "manifest".getBytes(StandardCharsets.UTF_8));
        assertThrows(
                SuperSteadyException.class,
                () -> new SuperSteadyExport.Provenance(
                        plan.saved(),
                        plan.capability().producerProof(),
                        plan.capability().outputSize(),
                        2,
                        1,
                        0,
                        33_333_333L,
                        33_333_333L,
                        0.1,
                        0.1));
        SuperSteadyException collision = assertThrows(
                SuperSteadyException.class,
                () -> SuperSteadyFileReservation.reserveNew(
                        plan,
                        source,
                        output,
                        temporary.getRoot().toPath(),
                        90,
                        false));
        assertEquals(SuperSteadyException.Code.OUTPUT_EXISTS, collision.code());
        reservation.abort();
        reservation.close();
        assertFalse(Files.exists(output));
        assertFalse(Files.exists(reservation.encoderTarget().manifestOutput));
    }

    @Test public void abortRemovesEveryReservedPlaceholderAndTemporary()
            throws Exception {
        Path source = temporary.newFile("source.mp4").toPath();
        Path output = temporary.getRoot().toPath().resolve("CANCELLED.mp4");
        SuperSteadyOutputPlan plan = SuperSteadyTestFixtures.plan8k30(
                SuperSteadyTestFixtures.guardrails());
        SuperSteadyFileReservation reservation =
                SuperSteadyFileReservation.reserveNew(
                        plan,
                        source,
                        output,
                        temporary.getRoot().toPath(),
                        0,
                        false);

        reservation.abort();
        reservation.close();

        assertFalse(Files.exists(output));
        assertFalse(Files.exists(reservation.encoderTarget().temporary));
        assertFalse(Files.exists(reservation.encoderTarget().manifestOutput));
        assertFalse(Files.exists(reservation.encoderTarget().manifestTemporary));
    }
}
