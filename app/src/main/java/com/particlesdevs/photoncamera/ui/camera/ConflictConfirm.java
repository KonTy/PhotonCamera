package com.particlesdevs.photoncamera.ui.camera;

/**
 * Hard rule: options are never disabled. A choice that conflicts with other settings asks first;
 * Yes applies it together with the compatible settings, No leaves everything unchanged.
 */
public final class ConflictConfirm {
    public interface Handler { void ask(String message, String yesLabel, Runnable yes); }

    private static volatile Handler handler;

    private ConflictConfirm() {}

    public static void setHandler(Handler h) { handler = h; }

    /** Without a UI handler the switch is applied directly. */
    public static void ask(String message, Runnable yes) { ask(message, null, yes); }

    public static void ask(String message, String yesLabel, Runnable yes) {
        Handler h = handler;
        if (h == null) yes.run(); else h.ask(message, yesLabel, yes);
    }
}
