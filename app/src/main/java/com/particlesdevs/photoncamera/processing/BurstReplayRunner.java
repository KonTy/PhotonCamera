package com.particlesdevs.photoncamera.processing;

import android.graphics.Point;
import android.util.Pair;

import com.particlesdevs.photoncamera.processing.opengl.scripts.ESD4D;
import com.particlesdevs.photoncamera.processing.parameters.FrameNumberSelector;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.processing.render.NoiseModeler;
import com.particlesdevs.photoncamera.processing.render.Parameters;
import com.particlesdevs.photoncamera.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Capture-free merge replay. Hidden flag files/burst_replay (text "1".."5" = run count) makes the
 * app re-merge files/burst.bin with files/burst_params.bin through ESD4D on start-up, logging
 * "mergeDigest" per run and whether all runs agree. The flag is consumed so it runs once.
 */
public final class BurstReplayRunner {
    private static final String TAG = "BurstReplay";

    private BurstReplayRunner() {}

    public static void startIfRequested(File filesDir) {
        File flag = filesDir == null ? null : new File(filesDir, "burst_replay");
        if (flag == null || !flag.isFile()) return;
        String text = "";
        try {
            text = new String(java.nio.file.Files.readAllBytes(flag.toPath()));
        } catch (Throwable ignored) {
        }
        flag.delete();
        final int runs = BurstReplay.runCount(text);
        new Thread(() -> replay(filesDir, runs), "burst-replay").start();
    }

    static void replay(File dir, int runs) {
        long[] digests = new long[runs];
        BurstReplay.replaying = true;
        try {
            List<BurstReplay.Frame> frames;
            BurstReplay.MergeParams mp;
            try (java.io.InputStream in = new BufferedInputStream(new FileInputStream(new File(dir, "burst.bin")))) {
                frames = BurstReplay.read(in);
            }
            try (java.io.InputStream in = new BufferedInputStream(new FileInputStream(new File(dir, "burst_params.bin")))) {
                mp = BurstReplay.readParams(in);
            }
            Log.d(TAG, "replay frames=" + frames.size() + " runs=" + runs
                    + " inputDigest=" + Long.toHexString(BurstReplay.inputDigest(frames)));
            for (int r = 0; r < runs; r++) {
                digests[r] = mergeOnce(frames, mp);
                Log.d(TAG, "Stage[merge-digest] mergeDigest=" + Long.toHexString(digests[r])
                        + " run=" + (r + 1) + "/" + runs);
            }
            Log.d(TAG, "replay identical=" + BurstReplay.allEqual(digests) + " runs=" + runs);
        } catch (Throwable t) {
            Log.e(TAG, "replay failed", t);
        } finally {
            BurstReplay.replaying = false;
        }
    }

    private static long mergeOnce(List<BurstReplay.Frame> frames, BurstReplay.MergeParams mp) {
        ArrayList<ImageFrame> images = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) {
            BurstReplay.Frame f = frames.get(i);
            ByteBuffer direct = ByteBuffer.allocateDirect(f.raw.length).order(ByteOrder.LITTLE_ENDIAN);
            direct.put(f.raw).position(0);
            ImageFrame img = new ImageFrame(direct);
            img.timestamp = f.timestamp;
            img.width = f.width;
            img.height = f.height;
            img.packedBits = f.packedBits;
            img.number = i;
            img.pair = new IsoExpoSelector.ExpoPair(f.exposure, f.exposure, f.exposure, f.iso, f.iso, f.iso, f.iso);
            img.pair.layerMpy = f.layerMpy;
            img.pair.curlayer = IsoExpoSelector.ExpoPair.exposureLayer.Normal;
            images.add(img);
        }
        ESD4D esd = new ESD4D(new Point(mp.rawW, mp.rawH), images);
        esd.parameters = toParameters(mp);
        esd.parallelF16 = false;
        try {
            esd.Run();
        } finally {
            esd.close();
        }
        long digest = BurstReplay.digest(esd.Output);
        for (ImageFrame f : images) f.close();
        return digest;
    }

    @SuppressWarnings("unchecked")
    static Parameters toParameters(BurstReplay.MergeParams m) {
        Parameters p = new Parameters();
        p.rawSize = new Point(m.rawW, m.rawH);
        p.iso = m.iso;
        p.whiteLevel = m.whiteLevel;
        p.physicalID = m.physicalID;
        p.tile = m.tile;
        p.tilesX = m.tilesX;
        p.alignmentSize = new Point(m.alignW, m.alignH);
        p.cfaPattern = m.cfaPattern;
        p.exposureTime = m.exposureTime;
        p.blackLevel = m.blackLevel.clone();
        p.whitePoint = m.whitePoint.clone();
        Pair<Double, Double>[] in = new Pair[]{
                new Pair<>(m.noise[0], m.noise[1]), new Pair<>(m.noise[2], m.noise[3]),
                new Pair<>(m.noise[4], m.noise[5])};
        FrameNumberSelector.frameCount = m.frameCount;
        p.noiseModeler = new NoiseModeler(in, m.analogIso, m.sensitivityIso, m.cfaPattern, null);
        return p;
    }

    public static BurstReplay.MergeParams fromParameters(Parameters p) {
        BurstReplay.MergeParams m = new BurstReplay.MergeParams();
        m.rawW = p.rawSize.x;
        m.rawH = p.rawSize.y;
        m.iso = p.iso;
        m.whiteLevel = p.whiteLevel;
        m.physicalID = p.physicalID;
        m.tile = p.tile;
        m.tilesX = p.tilesX;
        m.alignW = p.alignmentSize.x;
        m.alignH = p.alignmentSize.y;
        m.cfaPattern = p.cfaPattern;
        m.exposureTime = p.exposureTime;
        m.blackLevel = p.blackLevel.clone();
        m.whitePoint = p.whitePoint.clone();
        m.analogIso = p.noiseModeler.AnalogueISO;
        m.sensitivityIso = p.noiseModeler.SensivityISO;
        m.frameCount = FrameNumberSelector.frameCount;
        for (int i = 0; i < 3; i++) {
            m.noise[2 * i] = p.noiseModeler.baseModel[i].first;
            m.noise[2 * i + 1] = p.noiseModeler.baseModel[i].second;
        }
        return m;
    }
}
