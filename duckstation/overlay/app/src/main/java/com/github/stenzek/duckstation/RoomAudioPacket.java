package com.github.stenzek.duckstation;

import java.security.*;
import java.security.spec.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.*;

// 40 ms of 16 kHz mono. Each direction has its own key.
final class RoomAudioPacket {
    static final int SAMPLES = 640;
    private final SecretKeySpec key;
    private final SecureRandom rng = new SecureRandom();

    static KeyPair generate() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    RoomAudioPacket(KeyPair local, byte[] remote, String code, String sender) throws Exception {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(local.getPrivate());
        ka.doPhase(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(remote)), true);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] prk = mac.doFinal(ka.generateSecret());
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(("room-voice-v1/" + code + "/" + sender).getBytes(StandardCharsets.UTF_8));
        key = new SecretKeySpec(mac.doFinal(new byte[]{1}), "AES");
    }

    byte[] encode(short[] samples) throws Exception {
        byte[] raw = new byte[SAMPLES];
        for (int i=0; i<SAMPLES; i++) {
            int v = samples[i], x = Math.min(32635, Math.abs(v)) + 132;
            int e = 24 - Integer.numberOfLeadingZeros(x);
            raw[i] = (byte)~((v < 0 ? 128 : 0) | (e << 4) | ((x >> (e+3)) & 15));
        }
        byte[] iv = new byte[12], out = new byte[SAMPLES+28];
        rng.nextBytes(iv);
        System.arraycopy(iv,0,out,0,12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));
        cipher.doFinal(raw,0,raw.length,out,12);
        return out;
    }

    short[] decode(byte[] packet) throws Exception {
        if (packet.length != SAMPLES+28) throw new IllegalArgumentException();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,packet,0,12));
        byte[] raw = cipher.doFinal(packet,12,packet.length-12);
        short[] out = new short[SAMPLES];
        for (int i=0; i<SAMPLES; i++) {
            int v = ~raw[i] & 255;
            int x = (((v & 15)*8 + 132) << ((v >> 4)&7)) - 132;
            out[i] = (short)((v & 128) == 0 ? x : -x);
        }
        return out;
    }
}
