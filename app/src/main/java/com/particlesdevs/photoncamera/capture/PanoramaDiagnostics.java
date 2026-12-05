package com.particlesdevs.photoncamera.capture;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Persistent panorama event log in the app files dir; survives logcat clears. */
public final class PanoramaDiagnostics {
    static final long MAX_BYTES = 128 * 1024L;
    private final File file;

    public PanoramaDiagnostics(File file) {
        this.file = file;
    }

    public synchronized void log(String event) {
        if (file == null) return;
        try {
            if (file.length() > MAX_BYTES) {
                File old = new File(file.getPath() + ".1");
                old.delete();
                file.renameTo(old);
            }
            try (PrintWriter out = new PrintWriter(new FileWriter(file, true))) {
                out.println(new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
                        .format(new Date()) + " " + event);
            }
        } catch (IOException ignored) {
        }
    }

    public static String summary(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    public static String describe(Throwable error) {
        StringBuilder text = new StringBuilder(String.valueOf(error));
        for (StackTraceElement frame : error.getStackTrace()) {
            text.append("\n    at ").append(frame);
            if (text.length() > 2000) break;
        }
        return text.toString();
    }
}
