package com.jeps.modules.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class SecretSanitizationConfigTest {

    @Autowired private Environment environment;

    @Test
    @DisplayName("FIX-NFR-010 (NFR-SC-013-TC01): application.yml and OAuthClientConfig contain zero hardcoded secrets or mail.debug=true")
    void trackedConfigContainsZeroHardcodedCredentialsOrMailDebug() throws Exception {
        String yml = Files.readString(Path.of("src/main/resources/application.yml"));
        String oauthJava = Files.readString(Path.of("src/main/java/com/jeps/common/config/OAuthClientConfig.java"));

        assertFalse(Pattern.compile("debug:\\s*true", Pattern.CASE_INSENSITIVE).matcher(yml).find(),
                "mail.debug must not default to true in application.yml");
        assertFalse(yml.contains("supabase.co") || yml.contains("pooler.supabase.com"),
                "Tracked application.yml must not hardcode production Supabase hosts");
        assertFalse(yml.contains("@gmail.com"),
                "Tracked application.yml must not hardcode personal email accounts");
        assertFalse(Pattern.compile("SPRING_DATASOURCE_PASSWORD:[^}]").matcher(yml).find(),
                "Tracked application.yml must not ship hardcoded DB password fallbacks");
        assertFalse(Pattern.compile("SPRING_MAIL_PASSWORD:[^}]").matcher(yml).find(),
                "Tracked application.yml must not ship hardcoded mail password fallbacks");
        assertFalse(Pattern.compile("LOCAL_SEPAY_WEBHOOK_SECRET:[^}]").matcher(yml).find(),
                "Tracked application.yml must not ship hardcoded SePay secret fallbacks");

        assertFalse(oauthJava.contains("googleusercontent.com") || oauthJava.contains("GOCSPX"),
                "OAuthClientConfig must not embed fallback Google client ID or secret");

        assertNotEquals("true", environment.getProperty("spring.mail.properties.mail.debug", "false"));
    }
}
