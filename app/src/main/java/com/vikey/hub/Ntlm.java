package com.vikey.hub;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.io.ByteArrayOutputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** NTLMv2 cho dang nhap Exchange (HTTP): Type1/Type3, MIC, channel binding (EPA). Chi ASCII trong ma nguon. */
final class Ntlm {
    private Ntlm() { }

    static final int F_TYPE1 = 0x20088207;   // unicode, oem, target, ntlm, always sign, ext. session security, 128
    static final int F_TYPE3 = 0x22888205;   // unicode, target, ntlm, always sign, ext. session security, target info, version, 128

    // ---------------- MD4 (RFC 1320) ----------------
    static byte[] md4(byte[] in) {
        int len = in.length;
        int padLen = ((len + 8) / 64 + 1) * 64;
        byte[] m = new byte[padLen];
        System.arraycopy(in, 0, m, 0, len);
        m[len] = (byte) 0x80;
        long bits = (long) len * 8L;
        for (int i = 0; i < 8; i++) m[padLen - 8 + i] = (byte) (bits >>> (8 * i));
        int a = 0x67452301, b = 0xefcdab89, c = 0x98badcfe, d = 0x10325476;
        int[] x = new int[16];
        for (int off = 0; off < padLen; off += 64) {
            for (int i = 0; i < 16; i++) {
                x[i] = (m[off + i * 4] & 0xff) | ((m[off + i * 4 + 1] & 0xff) << 8)
                        | ((m[off + i * 4 + 2] & 0xff) << 16) | ((m[off + i * 4 + 3] & 0xff) << 24);
            }
            int aa = a, bb = b, cc = c, dd = d;
            int[] s1 = {3, 7, 11, 19};
            for (int i = 0; i < 16; i++) {
                int k = i;
                int f = (b & c) | (~b & d);
                int t = Integer.rotateLeft(a + f + x[k], s1[i % 4]);
                a = d; d = c; c = b; b = t;
            }
            int[] s2 = {3, 5, 9, 13};
            int[] k2 = {0, 4, 8, 12, 1, 5, 9, 13, 2, 6, 10, 14, 3, 7, 11, 15};
            for (int i = 0; i < 16; i++) {
                int f = (b & c) | (b & d) | (c & d);
                int t = Integer.rotateLeft(a + f + x[k2[i]] + 0x5a827999, s2[i % 4]);
                a = d; d = c; c = b; b = t;
            }
            int[] s3 = {3, 9, 11, 15};
            int[] k3 = {0, 8, 4, 12, 2, 10, 6, 14, 1, 9, 5, 13, 3, 11, 7, 15};
            for (int i = 0; i < 16; i++) {
                int f = b ^ c ^ d;
                int t = Integer.rotateLeft(a + f + x[k3[i]] + 0x6ed9eba1, s3[i % 4]);
                a = d; d = c; c = b; b = t;
            }
            a += aa; b += bb; c += cc; d += dd;
        }
        byte[] out = new byte[16];
        int[] v = {a, b, c, d};
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) out[i * 4 + j] = (byte) (v[i] >>> (8 * j));
        return out;
    }

    static byte[] hmacMd5(byte[] key, byte[]... parts) {
        try {
            Mac mac = Mac.getInstance("HmacMD5");
            mac.init(new SecretKeySpec(key, "HmacMD5"));
            for (byte[] p : parts) mac.update(p);
            return mac.doFinal();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static byte[] md5(byte[] b) {
        try { return MessageDigest.getInstance("MD5").digest(b); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static byte[] utf16(String s) { return s.getBytes(StandardCharsets.UTF_16LE); }

    static byte[] ntowfV2(String pass, String user, String domain) {
        byte[] nt = md4(utf16(pass));
        return hmacMd5(nt, utf16(user.toUpperCase(java.util.Locale.ROOT) + domain));
    }

    // ---------------- helpers ----------------
    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >>> 8); }
    private static void le32(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >>> (8 * i)); }
    private static int rd16(byte[] b, int o) { return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8); }
    private static int rd32(byte[] b, int o) { return rd16(b, o) | (rd16(b, o + 2) << 16); }
    private static final byte[] SIG = {'N', 'T', 'L', 'M', 'S', 'S', 'P', 0};

    /** Thong diep Type 1 (32 byte, khong domain / workstation). */
    static byte[] negotiate() {
        byte[] m = new byte[32];
        System.arraycopy(SIG, 0, m, 0, 8);
        le32(m, 8, 1);
        le32(m, 12, F_TYPE1);
        le16(m, 16, 0); le16(m, 18, 0); le32(m, 20, 32);
        le16(m, 24, 0); le16(m, 26, 0); le32(m, 28, 32);
        return m;
    }

    static final class Challenge {
        byte[] server = new byte[8];
        int flags;
        byte[] targetInfo = new byte[0];
    }

    static Challenge parseChallenge(byte[] t2) throws java.io.IOException {
        if (t2 == null || t2.length < 32) throw new java.io.IOException("ntlm-type2");
        for (int i = 0; i < 8; i++) if (t2[i] != SIG[i]) throw new java.io.IOException("ntlm-type2");
        if (rd32(t2, 8) != 2) throw new java.io.IOException("ntlm-type2");
        Challenge c = new Challenge();
        c.flags = rd32(t2, 20);
        System.arraycopy(t2, 24, c.server, 0, 8);
        if (t2.length >= 48) {
            int len = rd16(t2, 40), off = rd32(t2, 44);
            if (len > 0 && off >= 0 && off + len <= t2.length) {
                c.targetInfo = new byte[len];
                System.arraycopy(t2, off, c.targetInfo, 0, len);
            }
        }
        return c;
    }

    /** MD5 cua cau truc gss_channel_bindings cho "tls-server-end-point:" + hash chung chi may chu. */
    static byte[] channelBinding(byte[] certHash) {
        byte[] app = concat("tls-server-end-point:".getBytes(StandardCharsets.US_ASCII), certHash);
        byte[] st = new byte[20 + app.length];
        le32(st, 16, app.length);
        System.arraycopy(app, 0, st, 20, app.length);
        return md5(st);
    }

    static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] r = new byte[n];
        int o = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, r, o, p.length); o += p.length; }
        return r;
    }

    /** Ket qua tinh NTLMv2 (de kiem thu theo vi du cua MS-NLMP). */
    static final class V2 {
        byte[] ntProof, ntResponse, lmResponse, sessionBaseKey, blob;
    }

    static V2 v2(String user, String domain, String pass, byte[] serverChallenge, byte[] clientChallenge, byte[] time, byte[] avPairs) {
        byte[] key = ntowfV2(pass, user, domain);
        byte[] blob = new byte[28 + avPairs.length + 4];
        blob[0] = 1; blob[1] = 1;
        System.arraycopy(time, 0, blob, 8, 8);
        System.arraycopy(clientChallenge, 0, blob, 16, 8);
        System.arraycopy(avPairs, 0, blob, 28, avPairs.length);
        V2 r = new V2();
        r.blob = blob;
        r.ntProof = hmacMd5(key, serverChallenge, blob);
        r.ntResponse = concat(r.ntProof, blob);
        r.lmResponse = concat(hmacMd5(key, serverChallenge, clientChallenge), clientChallenge);
        r.sessionBaseKey = hmacMd5(key, r.ntProof);
        return r;
    }

    private static byte[] av(int id, byte[] val) {
        byte[] r = new byte[4 + val.length];
        le16(r, 0, id); le16(r, 2, val.length);
        System.arraycopy(val, 0, r, 4, val.length);
        return r;
    }

    static byte[] filetimeNow() {
        long ft = (System.currentTimeMillis() + 11644473600000L) * 10000L;
        byte[] t = new byte[8];
        for (int i = 0; i < 8; i++) t[i] = (byte) (ft >>> (8 * i));
        return t;
    }

    /**
     * Dung Type 3 tu Type 1 + Type 2. cbt = MD5 channel binding (hoac null), spn = "HTTP/host" (hoac null).
     * clientChallenge / time chi dung khi kiem thu (null = tu sinh).
     */
    static byte[] authenticate(byte[] type1, byte[] type2, String user, String domain, String pass, String workstation,
                               byte[] cbt, String spn, byte[] clientChallenge, byte[] time) throws java.io.IOException {
        Challenge ch = parseChallenge(type2);
        if (clientChallenge == null) { clientChallenge = new byte[8]; new SecureRandom().nextBytes(clientChallenge); }
        // doc cac AV pair cua may chu
        byte[] ti = ch.targetInfo;
        boolean hasTs = false;
        byte[] srvTime = null;
        ByteArrayOutputStream av = new ByteArrayOutputStream();
        boolean flagsDone = false;
        int p = 0;
        while (p + 4 <= ti.length) {
            int id = rd16(ti, p), len = rd16(ti, p + 2);
            if (id == 0 || p + 4 + len > ti.length) break;
            byte[] val = new byte[len];
            System.arraycopy(ti, p + 4, val, 0, len);
            if (id == 7 && len == 8) { hasTs = true; srvTime = val; }
            if (id == 6 && len == 4) { le32(val, 0, rd32(val, 0) | 2); flagsDone = true; }
            av.write(av(id, val), 0, 4 + len);
            p += 4 + len;
        }
        boolean mic = hasTs;
        if (mic && !flagsDone) { byte[] f = new byte[4]; le32(f, 0, 2); av.write(av(6, f), 0, 8); }
        if (spn != null) { byte[] s = utf16(spn); av.write(av(9, s), 0, 4 + s.length); }
        if (cbt != null) av.write(av(10, cbt), 0, 4 + cbt.length);
        av.write(new byte[4], 0, 4);   // MsvAvEOL
        byte[] avPairs = av.toByteArray();
        if (time == null) time = (srvTime != null) ? srvTime : filetimeNow();
        V2 v = v2(user, domain, pass, ch.server, clientChallenge, time, avPairs);

        byte[] dom = utf16(domain), usr = utf16(user), ws = utf16(workstation);
        int base = 88;
        int offDom = base, offUsr = offDom + dom.length, offWs = offUsr + usr.length;
        int offLm = offWs + ws.length, offNt = offLm + v.lmResponse.length, end = offNt + v.ntResponse.length;
        byte[] m = new byte[end];
        System.arraycopy(SIG, 0, m, 0, 8);
        le32(m, 8, 3);
        le16(m, 12, v.lmResponse.length); le16(m, 14, v.lmResponse.length); le32(m, 16, offLm);
        le16(m, 20, v.ntResponse.length); le16(m, 22, v.ntResponse.length); le32(m, 24, offNt);
        le16(m, 28, dom.length); le16(m, 30, dom.length); le32(m, 32, offDom);
        le16(m, 36, usr.length); le16(m, 38, usr.length); le32(m, 40, offUsr);
        le16(m, 44, ws.length); le16(m, 46, ws.length); le32(m, 48, offWs);
        le16(m, 52, 0); le16(m, 54, 0); le32(m, 56, end);
        le32(m, 60, F_TYPE3);
        m[64] = 6; m[65] = 1; le16(m, 66, 7601); m[71] = 15;   // phien ban gia: Windows 6.1 build 7601, NTLM rev 15
        System.arraycopy(dom, 0, m, offDom, dom.length);
        System.arraycopy(usr, 0, m, offUsr, usr.length);
        System.arraycopy(ws, 0, m, offWs, ws.length);
        System.arraycopy(v.lmResponse, 0, m, offLm, v.lmResponse.length);
        System.arraycopy(v.ntResponse, 0, m, offNt, v.ntResponse.length);
        if (mic) {
            byte[] sig = hmacMd5(v.sessionBaseKey, type1, type2, m);
            System.arraycopy(sig, 0, m, 72, 16);
        }
        return m;
    }
}
