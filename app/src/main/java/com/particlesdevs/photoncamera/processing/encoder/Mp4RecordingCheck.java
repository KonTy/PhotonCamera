package com.particlesdevs.photoncamera.processing.encoder;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Read-only check for ordinary non-fragmented camera MP4s. Skip media payloads,
 * including 64-bit mdat boxes; never buffer a movie or a complete sample table. */
public final class Mp4RecordingCheck {
    private Mp4RecordingCheck() {}

    private record Box(long data, long end, int type) {
        long at(long offset, long bytes) throws IOException {
            if (offset < 0 || bytes < 0 || end - data - offset < bytes) throw new IOException("Truncated MP4 box");
            return data + offset;
        }
    }

    private static final class Reader {
        final RandomAccessFile file;
        int budget = 4096;

        Reader(RandomAccessFile file) { this.file = file; }

        Box next(long pos, long end) throws IOException {
            if (--budget < 0 || end - pos < 8) throw new IOException("Invalid MP4 structure");
            file.seek(pos);
            long size = Integer.toUnsignedLong(file.readInt());
            int type = file.readInt();
            if (size == 1) {
                if (end - pos < 16) throw new IOException("Truncated MP4 size");
                size = file.readLong();
            } else if (size == 0) size = end - pos;
            long data = file.getFilePointer();
            if (size < data - pos || size > end - pos) throw new IOException("Incomplete MP4 box");
            return new Box(data, pos + size, type);
        }

        Box child(Box parent, String name, boolean required) throws IOException {
            int type = 0;
            for (int i = 0; i < 4; i++) type = type << 8 | name.charAt(i);
            for (long pos = parent.data; pos < parent.end;) {
                Box b = next(pos, parent.end);
                if (b.type == type) return b;
                pos = b.end;
            }
            if (required) throw new IOException("Missing " + name);
            return null;
        }

        long u32(Box b, long offset) throws IOException {
            file.seek(b.at(offset, 4));
            return Integer.toUnsignedLong(file.readInt());
        }

        boolean wide(Box b) throws IOException {
            long version = u32(b, 0) >>> 24;
            if (version > 1) throw new IOException("Unknown MP4 version");
            return version == 1;
        }

        double duration(Box header) throws IOException {
            boolean wide = wide(header);
            long scale = u32(header, wide ? 20 : 12);
            long ticks = wide ? file.readLong() : Integer.toUnsignedLong(file.readInt());
            if (scale == 0 || ticks <= 0) throw new IOException("Invalid recording duration");
            return (double) ticks / scale;
        }

        void check(boolean expectAudio, long elapsedMs) throws IOException {
            Box root = new Box(0, file.length(), 0);
            Box movie = child(root, "moov", true);
            child(root, "mdat", true).at(0, 1);
            Box header = child(movie, "mvhd", true);
            double duration = duration(header);
            long scale = u32(header, wide(header) ? 20 : 12);
            double video = 0, audio = 0;
            for (long pos = movie.data; pos < movie.end;) {
                Box track = next(pos, movie.end);
                pos = track.end;
                if (track.type != 0x7472616b) continue; // trak
                Box media = child(track, "mdia", true);
                long handler = u32(child(media, "hdlr", true), 8);
                boolean picture = handler == 0x76696465; // vide
                if (!picture && handler != 0x736f756e) continue; // soun
                Box edits = child(track, "edts", false);
                if (edits != null) {
                    Box list = child(edits, "elst", true);
                    boolean wide = wide(list);
                    if (u32(list, 4) > 0) {
                        file.seek(list.at(8, wide ? 16 : 8));
                        long delay = wide ? file.readLong() : Integer.toUnsignedLong(file.readInt());
                        long start = wide ? file.readLong() : file.readInt();
                        if (start == -1 && delay > scale / 2) throw new IOException("Delayed "
                                + (picture ? "video" : "audio") + " start: " + delay / (double) scale + " s");
                    }
                }
                Box table = child(child(media, "minf", true), "stbl", true);
                long samples = u32(child(table, "stsz", true), 8);
                if (samples == 0) throw new IOException("Empty recording track");
                double seconds = duration(child(media, "mdhd", true));
                if (picture) {
                    video = seconds;
                    if (samples / seconds > 1000) throw new IOException("Collapsed video timestamps");
                } else audio = seconds;
            }
            if (video == 0 || (expectAudio && audio == 0)) throw new IOException("Missing video or audio track");
            if (audio > 0 && Math.abs(video - audio) > .5) throw new IOException("Audio/video duration mismatch");
            if (Math.abs(duration - video) > .75) throw new IOException("Invalid movie timeline");
            if (elapsedMs > 0 && Math.abs(duration - elapsedMs / 1000d) > Math.max(2, elapsedMs * .00002))
                throw new IOException("Recording duration differs from elapsed time");
        }
    }

    public static void verify(File file, boolean expectAudio, long elapsedMs) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            new Reader(input).check(expectAudio, elapsedMs);
        }
    }
}
