package com.jeps.modules.question.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** Validate resolved references without fetching files or contacting remote hosts. */
public final class QuestionAudioUrl {
    static final String INVALID_MESSAGE = "Đường dẫn audio không hợp lệ. Hãy tải lên file nghe, "
            + "import ZIP kèm audio hoặc dùng đường dẫn bắt đầu bằng /, https:// hoặc http://.";

    private static final Pattern STORED = Pattern.compile(
            "/audio/questions/[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");

    private QuestionAudioUrl() {}

    public static boolean isValid(String raw) {
        if (raw == null) return false;
        String url = raw.trim();
        if (url.startsWith("/audio/questions/")) return STORED.matcher(url).matches();
        if (url.startsWith("/")) {
            return !url.startsWith("//") && !url.contains("\\") && url.length() > 1
                    && !url.startsWith("/?") && !url.startsWith("/#");
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false;
        try {
            return new URI(url).getHost() != null;
        } catch (URISyntaxException invalid) {
            return false;
        }
    }
}
