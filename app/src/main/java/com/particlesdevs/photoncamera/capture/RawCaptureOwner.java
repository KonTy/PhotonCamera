package com.particlesdevs.photoncamera.capture;

import java.util.function.Consumer;

/** Process-wide microphone/writer lease; camera-client closure is not writer retirement. */
public final class RawCaptureOwner {
    public enum State { ARMED, STARTING, RECORDING, DRAINING, RETIRED, FAILED }

    private static final Object PROCESS = new Object();
    private static RawCaptureOwner current;
    private final Object startEnd = new Object();
    private final Consumer<RuntimeException> failure;
    private volatile State state = State.ARMED;
    private Object reader;
    private Runnable finish;
    private Runnable closeReader;

    private RawCaptureOwner(Consumer<RuntimeException> failure) {
        this.failure = failure;
    }

    public static RawCaptureOwner acquire(Consumer<RuntimeException> failure) {
        synchronized (PROCESS) {
            if (current != null) return null;
            current = new RawCaptureOwner(failure);
            return current;
        }
    }

    public static boolean busy() {
        synchronized (PROCESS) {
            return current != null;
        }
    }

    public State state() { return state; }

    public boolean bind(Object reader, Runnable finish) {
        synchronized (PROCESS) {
            if (state != State.ARMED || this.finish != null) return false;
            this.reader = reader;
            this.finish = finish;
            return true;
        }
    }

    public boolean ownsReader(Object reader) {
        synchronized (PROCESS) {
            return this.reader == reader && state != State.RETIRED;
        }
    }

    public boolean start(Runnable start) {
        synchronized (startEnd) {
            if (!beginStart()) return false;
            return finishStart(start);
        }
    }

    public void startAsync(Runnable start, Runnable admitted, Consumer<RuntimeException> rejected) {
        if (!beginStart()) return;
        new Thread(() -> {
            try {
                synchronized (startEnd) {
                    if (state != State.STARTING || !finishStart(start)) return;
                }
                admitted.run();
            } catch (RuntimeException error) {
                rejected.accept(error);
            }
        }, "RawCaptureStart").start();
    }

    private boolean beginStart() {
        synchronized (PROCESS) {
            if (state != State.ARMED || finish == null) return false;
            state = State.STARTING;
            return true;
        }
    }

    private boolean finishStart(Runnable start) {
        try {
            start.run();
        } catch (LinkageError error) {
            retire();
            throw new IllegalStateException("RAW native backend is unavailable", error);
        } catch (RuntimeException error) {
            retire();
            throw error;
        }
        synchronized (PROCESS) {
            if (state != State.STARTING) return false;
            state = State.RECORDING;
            return true;
        }
    }

    public boolean deferReaderClose(Object reader, Runnable close) {
        synchronized (PROCESS) {
            if (this.reader != reader || state == State.RETIRED) return false;
            if (closeReader == null) closeReader = close;
            return true;
        }
    }

    public void retire() {
        synchronized (PROCESS) {
            if (state == State.DRAINING || state == State.RETIRED || state == State.FAILED) return;
            if (finish == null) {
                state = State.RETIRED;
                if (current == this) current = null;
                return;
            }
            state = State.DRAINING;
        }
        new Thread(this::drain, "RawCaptureDrain").start();
    }

    private void drain() {
        try {
            synchronized (startEnd) {
                Runnable end;
                synchronized (PROCESS) {
                    end = finish;
                }
                if (end != null) end.run();
                while (true) {
                    Runnable close;
                    synchronized (PROCESS) {
                        close = closeReader;
                        closeReader = null;
                        if (close == null) {
                            reader = null;
                            finish = null;
                            state = State.RETIRED;
                            if (current == this) current = null;
                            return;
                        }
                    }
                    close.run();
                }
            }
        } catch (RuntimeException | LinkageError error) {
            synchronized (PROCESS) {
                state = State.FAILED;
                finish = null;
            }
            failure.accept(error instanceof RuntimeException ? (RuntimeException) error
                    : new IllegalStateException("RAW native retirement is unavailable", error));
        }
    }
}
