package com.particlesdevs.photoncamera.capture;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.particlesdevs.photoncamera.processing.NightStackResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persisted timelapse captures whose movie is not published yet, so a killed app loses neither the
 * frames nor the render. A job claimed by this process is not resumed a second time.
 */
public final class TimelapseJobStore {
    private static final String SUFFIX = ".job";
    private static final Set<String> claimed = ConcurrentHashMap.newKeySet();

    private static final class Frame {
        String path;
        long capturedAt;
        boolean aligned;
        int contributors;
        List<Long> timestamps;
        long exposureNs;
        int iso;
    }

    private static final class Job {
        boolean nightSky, hevc;
        int frameCount, width, height, fps, bitrate, attempts;
        long interval;
        String workspace;
        List<Frame> frames;
    }

    private TimelapseJobStore() {}

    public static boolean claim(String id) {
        return claimed.add(id);
    }

    public static void release(String id) {
        claimed.remove(id);
    }

    public static boolean claimed(String id) {
        return claimed.contains(id);
    }

    public static synchronized void save(Path dir, TimelapseCaptureSession session) throws IOException {
        Job job = new Job();
        TimelapseCaptureSpec spec = session.spec();
        job.nightSky = spec.nightSky();
        job.hevc = spec.hevc();
        job.frameCount = spec.frameCount();
        job.width = spec.outputWidth();
        job.height = spec.outputHeight();
        job.fps = spec.outputFps();
        job.bitrate = spec.bitrateBps();
        job.interval = spec.intervalMillis();
        job.attempts = session.renderAttempts();
        job.workspace = session.privateWorkspace() == null ? null : session.privateWorkspace().toString();
        job.frames = new ArrayList<>();
        List<Path> frames = session.frames();
        List<NightStackResult> stacks = session.nightStacks();
        List<Long> capturedAt = session.capturedAtMillis();
        for (int i = 0; i < frames.size(); i++) {
            Frame frame = new Frame();
            frame.path = frames.get(i).toString();
            frame.capturedAt = capturedAt.get(i);
            if (spec.nightSky()) {
                NightStackResult stack = stacks.get(i);
                frame.aligned = stack.aligned();
                frame.contributors = stack.contributors();
                frame.timestamps = stack.timestamps();
                frame.exposureNs = stack.exposureNs();
                frame.iso = stack.iso();
            }
            job.frames.add(frame);
        }
        Files.createDirectories(dir);
        Path temporary = dir.resolve(session.id() + ".tmp");
        Files.write(temporary, new Gson().toJson(job).getBytes(StandardCharsets.UTF_8));
        Files.move(temporary, dir.resolve(session.id() + SUFFIX),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    public static void delete(Path dir, String id) throws IOException {
        Files.deleteIfExists(dir.resolve(id + SUFFIX));
    }

    public static List<String> ids(Path dir) throws IOException {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*" + SUFFIX)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                out.add(name.substring(0, name.length() - SUFFIX.length()));
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** The captured part of a job, ended and ready to render; frames deleted meanwhile are dropped. */
    public static TimelapseCaptureSession load(Path dir, String id) throws IOException {
        Job job;
        try {
            job = new Gson().fromJson(new String(Files.readAllBytes(dir.resolve(id + SUFFIX)),
                    StandardCharsets.UTF_8), Job.class);
        } catch (JsonSyntaxException error) {
            throw new IOException("Unreadable timelapse job", error);
        }
        if (job == null || job.frames == null) throw new IOException("Incomplete timelapse job");
        TimelapseCaptureSpec spec = job.nightSky
                ? TimelapseCaptureSpec.nightSky(job.frameCount, job.interval, job.width, job.height,
                job.fps, job.bitrate, job.hevc)
                : TimelapseCaptureSpec.normal(job.frameCount, job.interval, job.width, job.height,
                job.fps, job.bitrate, job.hevc);
        TimelapseCaptureSession session = new TimelapseCaptureSession(spec,
                job.workspace == null ? null : java.nio.file.Paths.get(job.workspace), null, id);
        for (Frame frame : job.frames) {
            Path path = java.nio.file.Paths.get(frame.path);
            if (!Files.isRegularFile(path)) continue;
            session.accept(path, job.nightSky ? new NightStackResult(frame.aligned,
                    frame.contributors, frame.timestamps, frame.exposureNs, frame.iso) : null,
                    frame.capturedAt);
        }
        session.setRenderAttempts(job.attempts);
        session.interrupt();
        return session;
    }
}
