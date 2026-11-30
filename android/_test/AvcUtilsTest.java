import com.ylc.anyphone.AvcUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** AvcUtils icin bagimsiz dogrulama (Android gerektirmez). */
public final class AvcUtilsTest {

    private static int passed = 0;

    public static void main(String[] args) {
        testAnnexBToAvcc();
        testParameterSets();
        testAvcC();
        testMultipleNalsAndFourByteStartCode();
        System.out.println("TUM TESTLER GECTI (" + passed + " kontrol)");
    }

    private static void testAnnexBToAvcc() {
        byte[] sps = {(byte) 0x67, 0x42, (byte) 0xC0, 0x1E, (byte) 0x8C, 0x68, 0x05};
        byte[] pps = {(byte) 0x68, (byte) 0xCE, 0x38, (byte) 0x80};
        byte[] idr = {0x65, 0x01, 0x02, 0x03};

        byte[] annexb = concat(start3(), sps, start3(), pps, start3(), idr);
        byte[] avcc = AvcUtils.toAvcc(annexb);

        int expected = (4 + sps.length) + (4 + pps.length) + (4 + idr.length);
        check(avcc.length == expected, "AVCC toplam uzunluk (" + avcc.length + " == " + expected + ")");
        check(readInt(avcc, 0) == sps.length, "ilk NAL uzunlugu SPS");
        check(readInt(avcc, 4 + sps.length) == pps.length, "ikinci NAL uzunlugu PPS");
        int idrOffset = 4 + sps.length + 4 + pps.length;
        check(readInt(avcc, idrOffset) == idr.length, "ucuncu NAL uzunlugu IDR");
        check(avcc[idrOffset + 4] == 0x65, "IDR basligi korundu");
    }

    private static void testParameterSets() {
        // Not: NAL sonundaki 0x00 baytlari 4 baytlik baslangic kodunun parcasi sayilir,
        // gercek akista emulation-prevention (00 00 03) kullanildigi icin sorun degil.
        byte[] sps = {(byte) 0x67, 0x42, (byte) 0xC0, 0x1E, (byte) 0x8C};
        byte[] pps = {(byte) 0x68, (byte) 0xCE, 0x38, (byte) 0x80};
        byte[] annexb = concat(start3(), sps, start3(), pps);

        List<byte[]> s = new ArrayList<>();
        List<byte[]> p = new ArrayList<>();
        AvcUtils.collectParameterSets(annexb, s, p);

        check(s.size() == 1 && p.size() == 1, "SPS/PPS ayiklandi");
        check(Arrays.equals(s.get(0), sps), "SPS icerigi ayni");
        check(Arrays.equals(p.get(0), pps), "PPS icerigi ayni");
    }

    private static void testAvcC() {
        byte[] sps = {(byte) 0x67, 0x42, (byte) 0xC0, 0x1E, 0x00};
        byte[] pps = {(byte) 0x68, (byte) 0xCE, 0x38, (byte) 0x80};
        List<byte[]> s = new ArrayList<>();
        List<byte[]> p = new ArrayList<>();
        s.add(sps);
        p.add(pps);

        byte[] record = AvcUtils.buildAvcC(s, p);
        check(record != null, "avcC uretildi");
        check(record[0] == 1, "configurationVersion = 1");
        check(record[1] == 0x42, "profile = 0x42");
        check((record[2] & 0xFF) == 0xC0, "compatibility = 0xC0");
        check((record[3] & 0xFF) == 0x1E, "level = 0x1E");
        check((record[4] & 0xFF) == 0xFF, "lengthSizeMinusOne = 3");
        check((record[5] & 0xE0) == 0xE0 && (record[5] & 0x1F) == 1, "numSPS = 1");
        check(readShort(record, 6) == sps.length, "avcC SPS uzunlugu");
        int ppsCountOffset = 8 + sps.length;
        check(record[ppsCountOffset] == 1, "numPPS = 1");
        check(readShort(record, ppsCountOffset + 1) == pps.length, "avcC PPS uzunlugu");
        check("avc1.42C01E".equals(AvcUtils.codecString(s)), "codec dizesi: " + AvcUtils.codecString(s));
    }

    private static void testMultipleNalsAndFourByteStartCode() {
        byte[] a = {0x65, 0x09, 0x11};
        byte[] b = {0x41, 0x0A, 0x22, 0x33};
        // 4 baytlik baslangic kodu + arada 3 baytlik
        byte[] annexb = concat(new byte[]{0, 0, 0, 1}, a, new byte[]{0, 0, 1}, b);
        List<byte[]> nals = AvcUtils.splitAnnexB(annexb);
        check(nals.size() == 2, "4 baytlik baslangic kodu dogru islendi (" + nals.size() + " NAL)");
        check(Arrays.equals(nals.get(0), a), "ilk NAL dogru");
        check(Arrays.equals(nals.get(1), b), "ikinci NAL dogru");
    }

    // ---- yardimcilar --------------------------------------------------------

    private static void check(boolean cond, String label) {
        if (!cond) throw new AssertionError("BASARISIZ: " + label);
        passed++;
        System.out.println("  ok  " + label);
    }

    private static byte[] start3() {
        return new byte[]{0, 0, 1};
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static int readShort(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }
}
