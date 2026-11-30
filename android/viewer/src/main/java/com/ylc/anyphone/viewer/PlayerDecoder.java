package com.ylc.anyphone.viewer;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** H.264 (AVCC) akisini MediaCodec ile cozup Surface'e cizer. */
public final class PlayerDecoder {

    private static final String TAG = "AnyPhoneViewer/Decoder";

    public interface Callback {
        void onDecoderError(String message);
    }

    private final Callback cb;
    private MediaCodec codec;
    private Surface surface;
    private boolean configured;
    private int width;
    private int height;
    private byte[] csd0;
    private byte[] csd1;

    public PlayerDecoder(Callback cb) {
        this.cb = cb;
    }

    public synchronized int getWidth() { return width; }

    public synchronized int getHeight() { return height; }

    public synchronized void setSurface(Surface s) {
        surface = s;
        if (configured && codec == null) startCodec();
    }

    /** avcC (AVCDecoderConfigurationRecord) ile decoder'i yapilandirir. */
    public synchronized void configure(int w, int h, byte[] avcC) {
        if (avcC == null || avcC.length < 8) {
            cb.onDecoderError("gecersiz avcC");
            return;
        }
        List<byte[]> sps = new ArrayList<>();
        List<byte[]> pps = new ArrayList<>();
        if (!parseAvcC(avcC, sps, pps) || sps.isEmpty() || pps.isEmpty()) {
            cb.onDecoderError("SPS/PPS bulunamadi");
            return;
        }
        width = w;
        height = h;
        csd0 = withStartCode(sps.get(0));
        csd1 = withStartCode(pps.get(0));
        configured = true;
        if (codec != null) {
            release();
        }
        if (surface != null) startCodec();
    }

    private void startCodec() {
        try {
            MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd0));
            fmt.setByteBuffer("csd-1", ByteBuffer.wrap(csd1));
            codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec.configure(fmt, surface, null, 0);
            codec.start();
            Log.i(TAG, "decoder basladi " + width + "x" + height);
        } catch (Exception e) {
            codec = null;
            cb.onDecoderError("decoder: " + e.getMessage());
        }
    }

    /** AVCC bicimli erisim birimini besler. */
    public synchronized void feed(byte[] avcc, long ptsUs, boolean key) {
        if (codec == null) return;
        try {
            byte[] annexb = toAnnexB(avcc);
            int idx = codec.dequeueInputBuffer(5000);
            if (idx >= 0) {
                ByteBuffer buf = codec.getInputBuffer(idx);
                if (buf != null && buf.capacity() >= annexb.length) {
                    buf.clear();
                    buf.put(annexb);
                    codec.queueInputBuffer(idx, 0, annexb.length, ptsUs, 0);
                } else {
                    codec.queueInputBuffer(idx, 0, 0, ptsUs, 0);
                }
            }
            drain();
        } catch (Exception e) {
            cb.onDecoderError("feed: " + e.getMessage());
        }
    }

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int idx = codec.dequeueOutputBuffer(info, 0);
            if (idx >= 0) {
                codec.releaseOutputBuffer(idx, info.size > 0);
            } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // yoksay
            } else {
                break;
            }
        }
    }

    public synchronized void release() {
        if (codec != null) {
            try { codec.stop(); } catch (Exception ignored) { }
            try { codec.release(); } catch (Exception ignored) { }
            codec = null;
        }
    }

    // ---- yardimcilar --------------------------------------------------------

    private static boolean parseAvcC(byte[] rec, List<byte[]> sps, List<byte[]> pps) {
        try {
            int p = 5;
            int numSps = rec[p++] & 0x1F;
            for (int i = 0; i < numSps; i++) {
                int len = ((rec[p] & 0xFF) << 8) | (rec[p + 1] & 0xFF);
                p += 2;
                sps.add(copy(rec, p, len));
                p += len;
            }
            int numPps = rec[p++] & 0xFF;
            for (int i = 0; i < numPps; i++) {
                int len = ((rec[p] & 0xFF) << 8) | (rec[p + 1] & 0xFF);
                p += 2;
                pps.add(copy(rec, p, len));
                p += len;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] withStartCode(byte[] nal) {
        byte[] out = new byte[nal.length + 4];
        out[0] = 0; out[1] = 0; out[2] = 0; out[3] = 1;
        System.arraycopy(nal, 0, out, 4, nal.length);
        return out;
    }

    /** 4 bayt uzunluk onekli NAL'leri Annex-B'ye cevirir. */
    private static byte[] toAnnexB(byte[] avcc) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(avcc.length + 16);
        int p = 0;
        while (p + 4 <= avcc.length) {
            int len = ((avcc[p] & 0xFF) << 24) | ((avcc[p + 1] & 0xFF) << 16)
                    | ((avcc[p + 2] & 0xFF) << 8) | (avcc[p + 3] & 0xFF);
            p += 4;
            if (len <= 0 || p + len > avcc.length) break;
            out.write(0); out.write(0); out.write(0); out.write(1);
            out.write(avcc, p, len);
            p += len;
        }
        return out.toByteArray();
    }

    private static byte[] copy(byte[] src, int from, int len) {
        byte[] out = new byte[len];
        System.arraycopy(src, from, out, 0, len);
        return out;
    }
}
