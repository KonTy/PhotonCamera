package com.particlesdevs.photoncamera.processing.encoder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class Mp4RecordingCheckTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] ints(int... words) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        for (int w : words) out.writeInt(w);
        return bytes.toByteArray();
    }

    private static byte[] box(String type, byte[]... payload) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        int length = 8;
        for (byte[] part : payload) length += part.length;
        out.writeInt(length);
        out.writeBytes(type);
        for (byte[] part : payload) out.write(part);
        return bytes.toByteArray();
    }

    private static byte[] track(boolean video, int duration, int delay) throws IOException {
        return box("trak", box("edts", box("elst", ints(0, 2, delay, -1, 65536, duration, 0, 65536))),
                box("mdia", box("hdlr", ints(0, 0, video ? 0x76696465 : 0x736f756e)),
                        box("mdhd", ints(0, 0, 0, 1000, duration)), box("minf", box("stbl",
                                box("stsz", ints(0, 1, video ? 394 : 620))))));
    }

    private File movie(int videoMs, int delay, boolean audio) throws IOException {
        File f = tmp.newFile();
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(f.toPath()))) {
            out.writeInt(1); out.writeBytes("mdat"); out.writeLong(1040); out.write(new byte[1024]);
            out.write(box("moov", box("mvhd", ints(0, 0, 0, 1000, 13227 + delay)),
                    track(true, videoMs, 0), audio ? track(false, 13227, delay) : new byte[0]));
        }
        return f;
    }

    @Test public void distinguishesShortEditFromHoursOfEmptyAudio() throws Exception {
        Mp4RecordingCheck.verify(movie(13133, 21, true), true, 13250);
        IOException e = assertThrows(IOException.class,
                () -> Mp4RecordingCheck.verify(movie(13133, 7257477, true), true, 13250));
        assertTrue(e.getMessage().contains("Delayed audio"));
    }

    @Test public void rejectsCollapsedVideoMissingAudioTruncationAndShortFinalizedMovie() throws Exception {
        assertThrows(IOException.class, () -> Mp4RecordingCheck.verify(movie(39, 0, true), true, 13250));
        File silent = movie(13133, 0, false);
        assertThrows(IOException.class, () -> Mp4RecordingCheck.verify(silent, true, 13250));
        Mp4RecordingCheck.verify(silent, false, 13250);
        assertThrows(IOException.class, () -> Mp4RecordingCheck.verify(movie(13133, 0, true), true, 45000));
        Files.write(silent.toPath(), ints(1, 0, 42));
        assertThrows(IOException.class, () -> Mp4RecordingCheck.verify(silent, false, 13250));
    }
}
