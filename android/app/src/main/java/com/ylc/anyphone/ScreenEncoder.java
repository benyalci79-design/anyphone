package com.ylc.anyphone;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Ekran goruntusunu H.264'e kodlar.
 * Girdi: MediaProjection'in yazdigi Surface. Cikti: AVCC bicimli erisim birimleri.
 */
public final class ScreenEncoder {

    private static final String MIME = MediaFormat.MIMETYPE_VIDEO_AVC;
    private static final long DEQUEUE_TIMEOUT_US = 10_000;

    public interface Sink {
        void onParameterSets(byte[] avcC, String codec, int width, int height);

        void onFrame(byte[] avcc, long ptsUs, boolean keyFrame);

        void onEncoderError(String message);
    }

    private final int width;
    private final int height;
    private final int bitrate;
    private final int fps;
    private final Sink sink;

    private final List<byte[]> sps = new ArrayList<>();
    private final List<byte[]> pps = new ArrayList<>();
    private volatile byte[] avcC;
    private volatile String codecString = "avc1.42E01E";

    private MediaCodec codec;
    private Surface inputSurface;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean configPublished;

    public ScreenEncoder(int width, int height, int bitrate, int fps, Sink sink) {
        this.width = width;
        this.height = height;
        this.bitrate = bitrate;
        this.fps = fps;
        this.sink = sink;
    }

    public int getWidth() { return width; }

    public int getHeight() { return height; }

    public byte[] getAvcC() { return avcC; }

    public String getCodecString() { return codecString; }

    /** Codec'i baslatir ve MediaProjection'in yazacagi Surface'i dondurur. */
    public Surface start() throws Exception {
        MediaFormat format = MediaFormat.createVideoFormat(MIME, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        // Ekran durgunken de kodlayici son kareyi tekrarlasin; aksi halde yeni baglanan
        // izleyici ekran degisene kadar bos/siyah gorur.
        format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 500_000);
        format.setInteger(MediaFormat.KEY_PRIORITY, 0); // 0 = gercek zaman

        codec = MediaCodec.createEncoderByType(MIME);
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        inputSurface = codec.createInputSurface();
        codec.start();

        running = true;
        thread = new Thread(this::loop, "anyphone-encoder");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        return inputSurface;
    }

    public void requestKeyFrame() {
        MediaCodec c = codec;
        if (c == null) return;
        try {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            c.setParameters(b);
        } catch (IllegalStateException ignored) {
            // codec kapanmis olabilir
        }
    }

    public void stop() {
        running = false;
        Thread t = thread;
        if (t != null) {
            try { t.join(1500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            thread = null;
        }
        if (codec != null) {
            try { codec.stop(); } catch (IllegalStateException ignored) { }
            try { codec.release(); } catch (Exception ignored) { }
            codec = null;
        }
        if (inputSurface != null) {
            try { inputSurface.release(); } catch (Exception ignored) { }
            inputSurface = null;
        }
    }

    private void loop() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (running) {
            MediaCodec c = codec;
            if (c == null) break;
            int index;
            try {
                index = c.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
            } catch (IllegalStateException e) {
                break;
            }

            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat out = c.getOutputFormat();
                ByteBuffer csd0 = out.getByteBuffer("csd-0");
                ByteBuffer csd1 = out.getByteBuffer("csd-1");
                if (csd0 != null) AvcUtils.collectParameterSets(toArray(csd0), sps, pps);
                if (csd1 != null) AvcUtils.collectParameterSets(toArray(csd1), sps, pps);
                publishConfig();
                continue;
            }
            if (index < 0) {
                continue; // TRY_AGAIN_LATER veya OUTPUT_BUFFERS_CHANGED
            }

            try {
                ByteBuffer buffer = c.getOutputBuffer(index);
                if (buffer == null) {
                    c.releaseOutputBuffer(index, false);
                    continue;
                }
                buffer.position(info.offset);
                buffer.limit(info.offset + info.size);
                byte[] raw = new byte[info.size];
                buffer.get(raw);

                boolean isConfig = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                boolean isKey = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;

                if (isConfig) {
                    AvcUtils.collectParameterSets(raw, sps, pps);
                    publishConfig();
                } else if (info.size > 0) {
                    byte[] avcc = AvcUtils.toAvcc(raw);
                    if (avcc.length > 0) {
                        try {
                            sink.onFrame(avcc, info.presentationTimeUs, isKey);
                        } catch (RuntimeException e) {
                            sink.onEncoderError("frame gonderilemedi: " + e.getMessage());
                        }
                    }
                }
                c.releaseOutputBuffer(index, false);
            } catch (IllegalStateException e) {
                break;
            }
        }
    }

    private void publishConfig() {
        if (sps.isEmpty() || pps.isEmpty()) return;
        byte[] record = AvcUtils.buildAvcC(sps, pps);
        if (record == null) return;
        avcC = record;
        codecString = AvcUtils.codecString(sps);
        if (!configPublished) {
            configPublished = true;
            sink.onParameterSets(record, codecString, width, height);
        }
    }

    private static byte[] toArray(ByteBuffer buffer) {
        ByteBuffer dup = buffer.duplicate();
        byte[] out = new byte[dup.remaining()];
        dup.get(out);
        return out;
    }
}
