package com.jeps.modules.question.service;

import java.nio.charset.StandardCharsets;

/** Checks the file signature rather than trusting a filename or client MIME type. */
final class QuestionAudioValidator {
    private QuestionAudioValidator() {}

    static void validate(byte[] data, String extension) {
        boolean valid = switch (extension.replace(".", "")) {
            case "mp3" -> data.length >= 10 && (at(data, 0, "ID3")
                    || ((data[0] & 0xff) == 0xff && (data[1] & 0xe0) == 0xe0
                    && (data[1] & 0x06) != 0 && (data[2] & 0xf0) != 0xf0));
            case "wav" -> data.length >= 12 && at(data, 0, "RIFF") && at(data, 8, "WAVE");
            case "ogg" -> data.length >= 27 && at(data, 0, "OggS") && data[4] == 0;
            case "m4a" -> data.length >= 12 && at(data, 4, "ftyp");
            case "aac" -> data.length >= 7 && (data[0] & 0xff) == 0xff && (data[1] & 0xf6) == 0xf0;
            case "webm" -> data.length >= 4 && (data[0] & 0xff) == 0x1a
                    && (data[1] & 0xff) == 0x45 && (data[2] & 0xff) == 0xdf && (data[3] & 0xff) == 0xa3;
            default -> false;
        };
        if (!valid) {
            throw new IllegalArgumentException("Nội dung file không đúng định dạng âm thanh đã khai báo.");
        }
    }

    private static boolean at(byte[] data, int offset, String signature) {
        byte[] expected = signature.getBytes(StandardCharsets.US_ASCII);
        if (offset + expected.length > data.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (data[offset + i] != expected[i]) return false;
        }
        return true;
    }
}
