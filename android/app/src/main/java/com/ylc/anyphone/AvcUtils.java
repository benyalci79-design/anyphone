package com.ylc.anyphone;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Annex-B <-> AVCC (length-prefixed) donusumleri ve avcC kaydi olusturma. */
public final class AvcUtils {

    private AvcUtils() { }

    /** Annex-B akisini NAL unit'lerine ayirir (baslangic kodlari atilir). */
    public static List<byte[]> splitAnnexB(byte[] data) {
        List<byte[]> nals = new ArrayList<>();
        if (data == null) return nals;

        int n = data.length;
        int i = 0;
        int nalStart = -1;

        while (i + 2 < n) {
            if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                if (nalStart >= 0) {
                    int end = i;
                    // 4 baytlik baslangic kodunun fazladan sifirini kirp
                    while (end > nalStart && data[end - 1] == 0) end--;
                    if (end > nalStart) nals.add(copy(data, nalStart, end));
                }
                i += 3;
                nalStart = i;
            } else {
                i++;
            }
        }
        if (nalStart >= 0 && nalStart < n) {
            nals.add(copy(data, nalStart, n));
        }
        return nals;
    }

    /** Annex-B erisim birimini AVCC (4 bayt uzunluk onekli) bicimine cevirir. */
    public static byte[] toAvcc(byte[] annexb) {
        List<byte[]> nals = splitAnnexB(annexb);
        int total = 0;
        for (byte[] nal : nals) total += 4 + nal.length;

        byte[] out = new byte[total];
        int p = 0;
        for (byte[] nal : nals) {
            int len = nal.length;
            out[p++] = (byte) (len >>> 24);
            out[p++] = (byte) (len >>> 16);
            out[p++] = (byte) (len >>> 8);
            out[p++] = (byte) len;
            System.arraycopy(nal, 0, out, p, len);
            p += len;
        }
        return out;
    }

    /** MediaCodec'in codec-config buffer'inden SPS/PPS ayiklar. */
    public static void collectParameterSets(byte[] annexb, List<byte[]> sps, List<byte[]> pps) {
        for (byte[] nal : splitAnnexB(annexb)) {
            if (nal.length == 0) continue;
            int type = nal[0] & 0x1F;
            if (type == 7) {
                sps.clear();
                sps.add(nal);
            } else if (type == 8) {
                pps.clear();
                pps.add(nal);
            }
        }
    }

    /** AVCDecoderConfigurationRecord (avcC) olusturur. */
    public static byte[] buildAvcC(List<byte[]> sps, List<byte[]> pps) {
        if (sps.isEmpty() || pps.isEmpty()) return null;
        byte[] first = sps.get(0);
        if (first.length < 4) return null;

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(1);                              // configurationVersion
        bos.write(first[1] & 0xFF);                // AVCProfileIndication
        bos.write(first[2] & 0xFF);                // profile_compatibility
        bos.write(first[3] & 0xFF);                // AVCLevelIndication
        bos.write(0xFC | 3);                       // lengthSizeMinusOne = 3 (4 bayt)
        bos.write(0xE0 | (sps.size() & 0x1F));     // numOfSequenceParameterSets
        for (byte[] s : sps) {
            bos.write((s.length >>> 8) & 0xFF);
            bos.write(s.length & 0xFF);
            bos.write(s, 0, s.length);
        }
        bos.write(pps.size() & 0xFF);
        for (byte[] p : pps) {
            bos.write((p.length >>> 8) & 0xFF);
            bos.write(p.length & 0xFF);
            bos.write(p, 0, p.length);
        }
        return bos.toByteArray();
    }

    /** WebCodecs icin codec dizesi: avc1.PPCCLL */
    public static String codecString(List<byte[]> sps) {
        if (sps.isEmpty() || sps.get(0).length < 4) return "avc1.42E01E";
        byte[] s = sps.get(0);
        return String.format("avc1.%02X%02X%02X", s[1] & 0xFF, s[2] & 0xFF, s[3] & 0xFF);
    }

    private static byte[] copy(byte[] src, int from, int to) {
        byte[] out = new byte[to - from];
        System.arraycopy(src, from, out, 0, out.length);
        return out;
    }
}
