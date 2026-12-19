import com.particlesdevs.photoncamera.processing.HdrRawMerge;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Host harness: runs the app's HdrRawMerge on bracket-frame DNGs pulled from the phone
 * (IMG_..._BRK0.dng = metered, BRK1.., written by the "Bracket frame DNGs" developer option).
 *
 * Usage: HdrMergeCli [--ghost] out.dng metered.dng other.dng...
 *        HdrMergeCli --selftest
 *
 * Inputs must be uncompressed 16-bit CFA DNGs (Android DngCreator output). The output is a copy of
 * the metered DNG with the merged pixels and patched BlackLevel/WhiteLevel, plus statistics.
 */
public final class HdrMergeCli {
    static final int TAG_WIDTH = 256, TAG_HEIGHT = 257, TAG_BPS = 258, TAG_COMPRESSION = 259,
            TAG_PHOTOMETRIC = 262, TAG_STRIP_OFFSETS = 273, TAG_STRIP_BYTES = 279, TAG_SUB_IFDS = 330,
            TAG_EXPOSURE = 33434, TAG_EXIF_IFD = 34665, TAG_ISO = 34855, TAG_BLACK = 50714,
            TAG_WHITE = 50717, TAG_NOISE = 51041;

    /** One IFD entry; valueOffset is where the value (or its pointer) lives in the file. */
    static final class Entry {
        int tag, type;
        long count, valueOffset;
    }

    static final class Raw {
        Path path;
        ByteOrder order;
        int width, height;
        long[] stripOffsets, stripBytes;
        Entry black, white;
        int blackLevel, whiteLevel;
        double exposure, iso;
        double[] noise;
        ShortBuffer pixels;
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--selftest")) {
            selfTest();
            return;
        }
        boolean ghost = args.length > 0 && args[0].equals("--ghost");
        int a = ghost ? 1 : 0;
        if (args.length - a < 3) {
            System.err.println("usage: HdrMergeCli [--ghost] out.dng metered.dng other.dng... | --selftest");
            System.exit(2);
        }
        Path out = Paths.get(args[a]);
        List<Raw> frames = new ArrayList<>();
        for (int i = a + 1; i < args.length; i++) frames.add(read(Paths.get(args[i])));
        merge(frames, out, ghost);
    }

    static void merge(List<Raw> frames, Path out, boolean ghost) throws IOException {
        Raw ref = frames.get(0);
        double metered = ref.exposure * ref.iso;
        double[] mult = new double[frames.size()];
        for (int i = 0; i < mult.length; i++) {
            Raw f = frames.get(i);
            if (f.width != ref.width || f.height != ref.height) throw new IOException("size mismatch: " + f.path);
            mult[i] = (f.exposure * f.iso) / metered;
            System.out.printf(Locale.US, "frame %d %s exp=%.6fs iso=%.0f x%.4f black=%d white=%d%n", i,
                    f.path.getFileName(), f.exposure, f.iso, mult[i], f.blackLevel, f.whiteLevel);
        }
        int w = ref.width, h = ref.height;
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(ref.blackLevel, ref.whiteLevel, mult);
        double[] model = HdrRawMerge.noiseModelDn(ref.noise, ref.blackLevel, ref.whiteLevel);
        if (ghost && model != null) plan.withNoise(model[0], model[1]);
        System.out.println("noise model " + (model == null ? "n/a" : model[0] + "," + model[1])
                + " ghost=" + (ghost && model != null));
        ShortBuffer merged = ShortBuffer.allocate(w * h);
        merged.put(ref.pixels.duplicate().clear());
        ByteBuffer weights = ByteBuffer.allocate(w * h);
        long t0 = System.nanoTime();
        HdrRawMerge.initReference(plan, merged, weights, w, h);
        for (int i = 1; i < frames.size(); i++) {
            Raw f = frames.get(i);
            HdrRawMerge.merge(plan, merged, weights, f.pixels, f.blackLevel, f.whiteLevel, mult[i], w, h);
        }
        System.out.printf(Locale.US, "merged %dx%d in %d ms scale=%.3f outBlack=%d%n", w, h,
                (System.nanoTime() - t0) / 1_000_000, plan.scale, plan.outBlack);
        for (int i = 0; i < frames.size(); i++) {
            double[] e = HdrRawMerge.edgeMeans(frames.get(i).pixels, w, h, Math.min(300, w / 4));
            System.out.printf(Locale.US, "frame %d right-edge mean=%.1f inner=%.1f%n", i, e[0], e[1]);
        }
        double[] e = HdrRawMerge.edgeMeans(merged, w, h, Math.min(300, w / 4));
        System.out.printf(Locale.US, "merged right-edge mean=%.1f inner=%.1f%n", e[0], e[1]);
        System.out.printf(Locale.US, "centre noise (same-colour, 64x64): metered %.4f merged %.4f%n",
                relNoise(ref.pixels, w, h, ref.blackLevel, 1), relNoise(merged, w, h, plan.outBlack, plan.scale));
        write(ref, out, merged, plan.outBlack, plan.outWhite);
        System.out.println("wrote " + out);
    }

    /** Relative std of the R sites in a central 64x64 block (flat-wall check). */
    static double relNoise(ShortBuffer s, int w, int h, int black, double scale) {
        int x0 = (w / 2) & ~1, y0 = (h / 2) & ~1;
        double sum = 0, sq = 0;
        int n = 0;
        for (int y = y0; y < y0 + 64 && y < h; y += 2) for (int x = x0; x < x0 + 64 && x < w; x += 2) {
            double v = ((s.get(y * w + x) & 0xffff) - black) / scale;
            sum += v;
            sq += v * v;
            n++;
        }
        double mean = sum / n;
        return Math.sqrt(Math.max(0, sq / n - mean * mean)) / Math.max(1e-9, Math.abs(mean));
    }

    // ---- minimal TIFF/DNG reading and in-place writing ----

    static Raw read(Path path) throws IOException {
        Raw r = new Raw();
        r.path = path;
        try (RandomAccessFile f = new RandomAccessFile(path.toFile(), "r"); FileChannel ch = f.getChannel()) {
            ByteBuffer head = ByteBuffer.allocate(8);
            ch.read(head, 0);
            r.order = head.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
            head.order(r.order);
            long ifd = head.getInt(4) & 0xffffffffL;
            List<Long> ifds = new ArrayList<>();
            ifds.add(ifd);
            Entry exif = null;
            for (int k = 0; k < ifds.size(); k++) {
                List<Entry> entries = entries(ch, r.order, ifds.get(k));
                Entry photometric = find(entries, TAG_PHOTOMETRIC);
                for (Entry e : entries) {
                    if (e.tag == TAG_SUB_IFDS) for (long v : longs(ch, r.order, e)) ifds.add(v);
                    if (e.tag == TAG_EXIF_IFD) exif = e;
                }
                if (photometric != null && longs(ch, r.order, photometric)[0] == 32803 && r.stripOffsets == null) {
                    r.width = (int) longs(ch, r.order, find(entries, TAG_WIDTH))[0];
                    r.height = (int) longs(ch, r.order, find(entries, TAG_HEIGHT))[0];
                    if (longs(ch, r.order, find(entries, TAG_BPS))[0] != 16
                            || longs(ch, r.order, find(entries, TAG_COMPRESSION))[0] != 1) {
                        throw new IOException("need uncompressed 16-bit CFA: " + path);
                    }
                    r.stripOffsets = longs(ch, r.order, find(entries, TAG_STRIP_OFFSETS));
                    r.stripBytes = longs(ch, r.order, find(entries, TAG_STRIP_BYTES));
                    r.black = find(entries, TAG_BLACK);
                    r.white = find(entries, TAG_WHITE);
                }
                tags(ch, r, entries);
            }
            if (exif != null) tags(ch, r, entries(ch, r.order, longs(ch, r.order, exif)[0]));
            if (r.stripOffsets == null) throw new IOException("no CFA image in " + path);
            if (r.black == null || r.white == null) throw new IOException("BlackLevel/WhiteLevel missing: " + path);
            r.blackLevel = (int) Math.round(mean(numbers(ch, r.order, r.black)));
            r.whiteLevel = (int) Math.round(numbers(ch, r.order, r.white)[0]);
            ByteBuffer data = ByteBuffer.allocate(r.width * r.height * 2).order(r.order);
            for (int s = 0; s < r.stripOffsets.length; s++) {
                ByteBuffer part = data.slice();
                part.limit((int) Math.min(part.remaining(), r.stripBytes[s]));
                long pos = r.stripOffsets[s];
                while (part.hasRemaining()) pos += ch.read(part, pos);
                data.position(data.position() + part.position());
            }
            data.clear();
            r.pixels = data.asShortBuffer();
        }
        if (r.exposure <= 0 || r.iso <= 0) throw new IOException("ExposureTime/ISO missing: " + path);
        return r;
    }

    private static void tags(FileChannel ch, Raw r, List<Entry> entries) throws IOException {
        for (Entry e : entries) {
            if (e.tag == TAG_EXPOSURE) r.exposure = numbers(ch, r.order, e)[0];
            if (e.tag == TAG_ISO) r.iso = numbers(ch, r.order, e)[0];
            if (e.tag == TAG_NOISE) r.noise = numbers(ch, r.order, e);
        }
    }

    static void write(Raw ref, Path out, ShortBuffer pixels, int black, int white) throws IOException {
        Files.copy(ref.path, out, StandardCopyOption.REPLACE_EXISTING);
        try (RandomAccessFile f = new RandomAccessFile(out.toFile(), "rw"); FileChannel ch = f.getChannel()) {
            ByteBuffer data = ByteBuffer.allocate(ref.width * ref.height * 2).order(ref.order);
            data.asShortBuffer().put(pixels.duplicate().clear());
            for (int s = 0; s < ref.stripOffsets.length; s++) {
                ByteBuffer part = data.slice();
                part.limit((int) Math.min(part.remaining(), ref.stripBytes[s]));
                long pos = ref.stripOffsets[s];
                int n = part.remaining();
                while (part.hasRemaining()) pos += ch.write(part, pos);
                data.position(data.position() + n);
            }
            patch(ch, ref.order, ref.black, black);
            patch(ch, ref.order, ref.white, white);
        }
    }

    /** Overwrites every value of a SHORT/LONG/RATIONAL entry with v. */
    private static void patch(FileChannel ch, ByteOrder order, Entry e, int v) throws IOException {
        int size = typeSize(e.type);
        long base = e.count * size <= 4 ? e.valueOffset : readU32(ch, order, e.valueOffset);
        for (long i = 0; i < e.count; i++) {
            ByteBuffer b = ByteBuffer.allocate(size).order(order);
            if (e.type == 3) b.putShort((short) v);
            else if (e.type == 4) b.putInt(v);
            else if (e.type == 5) { b.putInt(v); b.putInt(1); }
            else throw new IOException("cannot patch type " + e.type);
            b.flip();
            ch.write(b, base + i * size);
        }
    }

    private static List<Entry> entries(FileChannel ch, ByteOrder order, long ifd) throws IOException {
        ByteBuffer n = ByteBuffer.allocate(2).order(order);
        ch.read(n, ifd);
        int count = n.getShort(0) & 0xffff;
        ByteBuffer b = ByteBuffer.allocate(12 * count).order(order);
        ch.read(b, ifd + 2);
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Entry e = new Entry();
            e.tag = b.getShort(12 * i) & 0xffff;
            e.type = b.getShort(12 * i + 2) & 0xffff;
            e.count = b.getInt(12 * i + 4) & 0xffffffffL;
            e.valueOffset = ifd + 2 + 12L * i + 8;
            out.add(e);
        }
        return out;
    }

    private static Entry find(List<Entry> entries, int tag) throws IOException {
        for (Entry e : entries) if (e.tag == tag) return e;
        return null;
    }

    private static int typeSize(int type) {
        switch (type) {
            case 3: return 2;
            case 4: case 9: case 11: case 13: return 4;
            case 5: case 10: case 12: return 8;
            default: return 1;
        }
    }

    private static long readU32(FileChannel ch, ByteOrder order, long pos) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(4).order(order);
        ch.read(b, pos);
        return b.getInt(0) & 0xffffffffL;
    }

    private static long[] longs(FileChannel ch, ByteOrder order, Entry e) throws IOException {
        double[] d = numbers(ch, order, e);
        long[] out = new long[d.length];
        for (int i = 0; i < d.length; i++) out[i] = (long) d[i];
        return out;
    }

    private static double[] numbers(FileChannel ch, ByteOrder order, Entry e) throws IOException {
        int size = typeSize(e.type);
        long bytes = e.count * size;
        long base = bytes <= 4 ? e.valueOffset : readU32(ch, order, e.valueOffset);
        ByteBuffer b = ByteBuffer.allocate((int) bytes).order(order);
        ch.read(b, base);
        double[] out = new double[(int) e.count];
        for (int i = 0; i < out.length; i++) {
            int p = i * size;
            switch (e.type) {
                case 1: case 7: out[i] = b.get(p) & 0xff; break;
                case 3: out[i] = b.getShort(p) & 0xffff; break;
                case 4: case 13: out[i] = b.getInt(p) & 0xffffffffL; break;
                case 9: out[i] = b.getInt(p); break;
                case 5: out[i] = (b.getInt(p) & 0xffffffffL) / (double) Math.max(1, b.getInt(p + 4) & 0xffffffffL); break;
                case 10: out[i] = b.getInt(p) / (double) (b.getInt(p + 4) == 0 ? 1 : b.getInt(p + 4)); break;
                case 11: out[i] = b.getFloat(p); break;
                case 12: out[i] = b.getDouble(p); break;
                default: throw new IOException("unsupported TIFF type " + e.type);
            }
        }
        return out;
    }

    private static double mean(double[] v) {
        double s = 0;
        for (double d : v) s += d;
        return s / Math.max(1, v.length);
    }

    // ---- self test: synthetic bracket written as minimal DNGs, merged back ----

    static void selfTest() throws IOException {
        int w = 256, h = 192, black = 64, white = 1023;
        double[] ev = {1, 0.25, 4};
        double[] exposure = {0.025, 0.00625, 0.1};
        Path dir = Files.createTempDirectory("hdrmerge");
        List<Raw> frames = new ArrayList<>();
        Random r = new Random(5);
        for (int i = 0; i < ev.length; i++) {
            short[] px = new short[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                double scene = (x > w - 40 ? 1500 : 90) * ev[i];
                double v = black + scene + r.nextGaussian() * Math.sqrt(4 * scene + 25);
                px[y * w + x] = (short) Math.max(0, Math.min(white, Math.round(v)));
            }
            Path p = dir.resolve("BRK" + i + ".dng");
            writeMinimal(p, w, h, px, black, white, exposure[i], 1000);
            frames.add(read(p));
        }
        Path out = dir.resolve("merged.dng");
        merge(frames, out, false);
        Raw merged = read(out);
        double metered = relNoise(frames.get(0).pixels, w, h, black, 1);
        double after = relNoise(merged.pixels, w, h, merged.blackLevel, 1);
        System.out.printf(Locale.US, "selftest noise metered %.4f merged %.4f -> %s%n", metered, after,
                after < metered * 0.75 ? "OK" : "FAIL");
        if (!(after < metered * 0.75)) System.exit(1);
    }

    /** Minimal little-endian CFA DNG-like TIFF: one strip, Black/WhiteLevel, ExposureTime, ISO. */
    static void writeMinimal(Path p, int w, int h, short[] px, int black, int white, double exposure, int iso)
            throws IOException {
        int entries = 11;
        int ifd = 8, extra = ifd + 2 + 12 * entries + 4;
        int data = extra + 8;
        ByteBuffer b = ByteBuffer.allocate(data + px.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(ifd);
        b.position(ifd);
        b.putShort((short) entries);
        entry(b, TAG_WIDTH, 4, 1, w);
        entry(b, TAG_HEIGHT, 4, 1, h);
        entry(b, TAG_BPS, 3, 1, 16);
        entry(b, TAG_COMPRESSION, 3, 1, 1);
        entry(b, TAG_PHOTOMETRIC, 3, 1, 32803);
        entry(b, TAG_STRIP_OFFSETS, 4, 1, data);
        entry(b, TAG_STRIP_BYTES, 4, 1, px.length * 2);
        entry(b, TAG_EXPOSURE, 5, 1, extra);
        entry(b, TAG_ISO, 3, 1, iso);
        entry(b, TAG_BLACK, 4, 1, black);
        entry(b, TAG_WHITE, 4, 1, white);
        b.putInt(0);
        b.position(extra);
        b.putInt((int) Math.round(exposure * 1_000_000)).putInt(1_000_000);
        b.position(data);
        for (short s : px) b.putShort(s);
        Files.write(p, b.array());
    }

    private static void entry(ByteBuffer b, int tag, int type, int count, int value) {
        b.putShort((short) tag).putShort((short) type).putInt(count);
        if (type == 3 && count == 1) b.putShort((short) value).putShort((short) 0);
        else b.putInt(value);
    }
}
