package com.particlesdevs.photoncamera.processing.panorama;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Builds the Google GPano XMP packet and inserts it as an APP1 segment into a JPEG. */
public final class XmpGPano {
    private static final byte[] XMP_ID = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII);

    private XmpGPano() {}

    /** Packet from measured geometry; null when the placement is not self-consistent. No compass claim is made. */
    public static String buildExactPacket(int outW, int outH, int fullW, int fullH, int left, int top) {
        if (outW <= 0 || outH <= 0 || fullW < outW || fullH < outH
                || left < 0 || top < 0 || left + outW > fullW || top + outH > fullH)
            throw new IllegalArgumentException("inconsistent panorama geometry");
        return String.format(Locale.US,
            "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>"
            + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\""
            + " GPano:UsePanoramaViewer=\"True\" GPano:ProjectionType=\"equirectangular\""
            + " GPano:CroppedAreaImageWidthPixels=\"%d\" GPano:CroppedAreaImageHeightPixels=\"%d\""
            + " GPano:FullPanoWidthPixels=\"%d\" GPano:FullPanoHeightPixels=\"%d\""
            + " GPano:CroppedAreaLeftPixels=\"%d\" GPano:CroppedAreaTopPixels=\"%d\"/></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>",
            outW, outH, fullW, fullH, left, top);
    }

    /**
     * @param outW,outH   stitched (cropped) image size in pixels
     * @param hfovDeg     horizontal field of view of the whole sweep
     * @param poseHeading compass heading of the image centre (deg)
     */
    public static String buildPacket(int outW, int outH, double hfovDeg, double poseHeading, double centerPitchDeg) {
        int fullW = (int) Math.round(outW * 360.0 / hfovDeg);
        int fullH = fullW / 2;
        int left = Math.max(0, (fullW - outW) / 2);
        int top = (int) Math.round(fullH / 2.0 - outH / 2.0 - fullH * centerPitchDeg / 180.0);
        top = Math.max(0, Math.min(top, fullH - outH));
        return String.format(Locale.US,
            "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>"
            + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\""
            + " GPano:UsePanoramaViewer=\"True\" GPano:ProjectionType=\"equirectangular\""
            + " GPano:CroppedAreaImageWidthPixels=\"%d\" GPano:CroppedAreaImageHeightPixels=\"%d\""
            + " GPano:FullPanoWidthPixels=\"%d\" GPano:FullPanoHeightPixels=\"%d\""
            + " GPano:CroppedAreaLeftPixels=\"%d\" GPano:CroppedAreaTopPixels=\"%d\""
            + " GPano:PoseHeadingDegrees=\"%.1f\"/></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>",
            outW, outH, fullW, fullH, left, top, poseHeading);
    }

    /** Inserts the packet after SOI (and after an existing EXIF APP1 if first). */
    public static byte[] insert(byte[] jpeg, String packet) {
        if (jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8)
            throw new IllegalArgumentException("not a JPEG");
        byte[] xml = packet.getBytes(StandardCharsets.UTF_8);
        int len = 2 + XMP_ID.length + xml.length;
        if (len > 0xFFFF) throw new IllegalArgumentException("XMP too large");
        int pos = 2;
        if ((jpeg[2] & 0xFF) == 0xFF && (jpeg[3] & 0xFF) == 0xE1 && startsWithExif(jpeg, 6)) {
            pos = 4 + (((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF));
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream(jpeg.length + len + 2);
        o.write(jpeg, 0, pos);
        o.write(0xFF); o.write(0xE1); o.write(len >> 8); o.write(len & 0xFF);
        o.write(XMP_ID, 0, XMP_ID.length);
        o.write(xml, 0, xml.length);
        o.write(jpeg, pos, jpeg.length - pos);
        return o.toByteArray();
    }

    private static boolean startsWithExif(byte[] b, int off) {
        return b.length > off + 4 && b[off] == 'E' && b[off + 1] == 'x' && b[off + 2] == 'i' && b[off + 3] == 'f';
    }
}
