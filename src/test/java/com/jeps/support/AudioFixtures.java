package com.jeps.support;

import java.nio.charset.StandardCharsets;

/** Small file headers for signature checks; these are not playback fixtures. */
public final class AudioFixtures {
    private AudioFixtures() {}

    public static byte[] header(String extension) {
        byte[] data = new byte[32];
        switch (extension) {
            case "mp3" -> { data[0] = (byte) 0xff; data[1] = (byte) 0xfb; data[2] = (byte) 0x90; }
            case "wav" -> { put(data, 0, "RIFF"); put(data, 8, "WAVE"); }
            case "ogg" -> put(data, 0, "OggS");
            case "m4a" -> { data[3] = 24; put(data, 4, "ftypM4A "); }
            case "aac" -> { data[0] = (byte) 0xff; data[1] = (byte) 0xf1; }
            case "webm" -> { data[0] = 0x1a; data[1] = 0x45; data[2] = (byte) 0xdf; data[3] = (byte) 0xa3; }
            default -> throw new IllegalArgumentException(extension);
        }
        return data;
    }

    private static void put(byte[] data, int offset, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, data, offset, bytes.length);
    }
}
