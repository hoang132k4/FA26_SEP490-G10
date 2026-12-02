package com.jeps.common.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fail-fast production protection guard for local/NFR test execution.
 * Runs inside Spring EnvironmentPostProcessor BEFORE DataSource, HikariCP,
 * Hibernate, ForeignKeyFixRunner, or NotificationDataInitializer initialize.
 */
public class TestEnvironmentSafetyGuard implements EnvironmentPostProcessor {

    private static final Pattern ALLOWED_TEST_JDBC_URL =
            Pattern.compile("^jdbc:postgresql://(127\\.0\\.0\\.1|localhost)(:\\d+)?/jeps_test(\\?.*)?$");

    private static final Pattern ALLOWED_LOCAL_URL =
            Pattern.compile("^https?://(127\\.0\\.0\\.1|localhost)(:\\d+)?(/.*)?$");

    private static final Set<String> FORBIDDEN_HOSTS = Set.of(
            "supabase.co",
            "pooler.supabase.com",
            "smtp.gmail.com",
            "sepay.vn",
            "my.sepay.vn"
    );

    private static final Set<String> ALLOWED_SMTP_HOSTS = Set.of("localhost", "127.0.0.1");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!shouldEnforceGuard(environment)) {
            return;
        }
        validateEnvironment(environment);
    }

    static boolean shouldEnforceGuard(ConfigurableEnvironment environment) {
        boolean explicitFlag = Boolean.parseBoolean(environment.getProperty("jeps.test-guard.enabled", "false"));
        boolean hasLocalProfile = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "local".equalsIgnoreCase(p) || "nfr-test".equalsIgnoreCase(p));
        boolean hasUnitTestProfile = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "test".equalsIgnoreCase(p));
        return explicitFlag || (hasLocalProfile && !hasUnitTestProfile);
    }

    public static void validateEnvironment(ConfigurableEnvironment env) {
        String jdbcUrl = trimOrEmpty(env.getProperty("spring.datasource.url"));
        String dbUser = trimOrEmpty(env.getProperty("spring.datasource.username"));
        String dbPassword = trimOrEmpty(env.getProperty("spring.datasource.password"));
        String ddlAuto = trimOrEmpty(env.getProperty("spring.jpa.hibernate.ddl-auto"));
        String mailHost = trimOrEmpty(env.getProperty("spring.mail.host"));
        String appBaseUrl = trimOrEmpty(env.getProperty("app.base-url"));
        String uploadDir = trimOrEmpty(env.getProperty("app.upload-dir", "uploads"));
        String bankAccount = trimOrEmpty(env.getProperty("BANK_ACCOUNT_NUMBER"));
        String sepaySecret = trimOrEmpty(env.getProperty("SEPAY_WEBHOOK_SECRET"));
        String googleClientId = trimOrEmpty(env.getProperty("spring.security.oauth2.client.registration.google.client-id"));

        // 1. Database target strict allowlist (jeps_test on localhost/127.0.0.1 ONLY)
        if (!ALLOWED_TEST_JDBC_URL.matcher(jdbcUrl).matches()) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Unsafe spring.datasource.url. Expected localhost/127.0.0.1/jeps_test, got host pattern violation.");
        }
        String lowerUrl = jdbcUrl.toLowerCase(Locale.ROOT);
        for (String forbidden : FORBIDDEN_HOSTS) {
            if (lowerUrl.contains(forbidden)) {
                throw new IllegalStateException("[TEST GUARD BLOCKED] Forbidden remote host detected in datasource URL: " + forbidden);
            }
        }
        if (dbUser.isBlank() || "postgres".equalsIgnoreCase(dbUser) || dbUser.startsWith("postgres.")) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Refusing superuser or Supabase fallback DB username in test mode. Use dedicated test user.");
        }
        if (dbPassword.isBlank()) {
            throw new IllegalStateException("[TEST GUARD BLOCKED] Database test password cannot be blank.");
        }
        if ("create-drop".equalsIgnoreCase(ddlAuto) || "create".equalsIgnoreCase(ddlAuto)) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Unsafe hibernate.ddl-auto=" + ddlAuto + " disallowed in NFR test environment.");
        }

        // 2. Email isolation check (must point to local Mailpit/GreenMail, NEVER smtp.gmail.com)
        if (!ALLOWED_SMTP_HOSTS.contains(mailHost.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Unsafe spring.mail.host=" + mailHost + ". Only localhost/127.0.0.1 mock SMTP allowed.");
        }

        // 3. Upload storage isolation check (must NOT write to production/default uploads/ dir)
        String normalizedUpload = uploadDir.replace("\\", "/").replaceAll("^\\./", "").replaceAll("/+$", "");
        if (normalizedUpload.isBlank() || "uploads".equalsIgnoreCase(normalizedUpload)) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Unsafe app.upload-dir=" + uploadDir + ". Must use isolated directory (e.g., ./test-uploads).");
        }

        // 4. Base URL & synthetic SePay/OAuth isolation check
        if (!ALLOWED_LOCAL_URL.matcher(appBaseUrl).matches()) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Unsafe app.base-url. Only localhost/127.0.0.1 URLs allowed in test mode.");
        }
        if (bankAccount.isBlank() || "0979431974".equals(bankAccount)) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Refusing missing or repository-fallback BANK_ACCOUNT_NUMBER in test mode.");
        }
        if (sepaySecret.isBlank() || "1234567890Hhh".equals(sepaySecret)) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Refusing missing or repository-fallback SEPAY_WEBHOOK_SECRET in test mode.");
        }
        if (googleClientId.isBlank() || googleClientId.contains("apps.googleusercontent.com")) {
            throw new IllegalStateException(
                    "[TEST GUARD BLOCKED] Google OAuth2 client-id must be a synthetic test value in NFR test mode.");
        }
    }

    private static String trimOrEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
