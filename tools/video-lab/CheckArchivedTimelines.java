import com.particlesdevs.photoncamera.processing.encoder.Mp4RecordingCheck;
import java.io.File;
import java.io.IOException;

/** Offline regression: read originals and reference repairs, never modify the archive.
 * Pass a directory in which Repaired/ mirrors only the known bad filenames. */
public final class CheckArchivedTimelines {
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected archive directory");
        File dir = new File(args[0]);
        File[] files = dir.listFiles((parent, name) -> name.endsWith(".mp4"));
        if (files == null || files.length == 0) throw new IOException("No MP4s in archive");
        int defects = 0;
        for (File original : files) {
            File repaired = new File(new File(dir, "Repaired"), original.getName());
            try {
                Mp4RecordingCheck.verify(original, true, 0);
                if (repaired.isFile()) throw new AssertionError("Missed damaged file: " + original);
            } catch (IOException failure) {
                if (!repaired.isFile()) throw new IOException("Unexpected failure: " + original, failure);
                System.out.println(original.getName() + ": " + failure.getMessage());
                Mp4RecordingCheck.verify(repaired, true, 0);
                defects++;
            }
        }
        if (defects == 0) throw new AssertionError("No reference repairs exercised");
        System.out.println("Checked " + files.length + " originals and " + defects + " repairs");
    }
}
