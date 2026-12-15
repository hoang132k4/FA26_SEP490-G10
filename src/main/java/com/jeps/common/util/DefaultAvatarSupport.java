package com.jeps.common.util;

/**
 * Shared default avatar URL resolver for user display across JEPS.
 */
public final class DefaultAvatarSupport {

    public static final String DEFAULT_AVATAR_URL = "/images/default-avatar.png";

    private DefaultAvatarSupport() {
    }

    /**
     * Returns the user's configured avatar URL, or the default avatar when unset.
     */
    public static String resolveAvatarUrl(String avatarUrl) {
        if (avatarUrl == null || avatarUrl.isBlank()) {
            return DEFAULT_AVATAR_URL;
        }
        return avatarUrl.trim();
    }
}
