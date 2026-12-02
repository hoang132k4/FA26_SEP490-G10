package com.jeps.support;

import com.jeps.common.config.TestEnvironmentSafetyGuard;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestEnvironmentSafetyGuardTest {

    private MockEnvironment safeEnv() {
        return new MockEnvironment()
                .withProperty("jeps.test-guard.enabled", "true")
                .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/jeps_test")
                .withProperty("spring.datasource.username", "jeps_nfr_tester")
                .withProperty("spring.datasource.password", "synthetic-local-pass")
                .withProperty("spring.jpa.hibernate.ddl-auto", "none")
                .withProperty("spring.mail.host", "127.0.0.1")
                .withProperty("app.upload-dir", "./test-uploads")
                .withProperty("app.base-url", "http://127.0.0.1:8081")
                .withProperty("BANK_ACCOUNT_NUMBER", "999900001111")
                .withProperty("SEPAY_WEBHOOK_SECRET", "synthetic_nfr_webhook_secret_token_32b")
                .withProperty("spring.security.oauth2.client.registration.google.client-id", "test-oauth-client-id");
    }

    @Test
    void acceptsValidIsolatedTestConfiguration() {
        assertThatCode(() -> TestEnvironmentSafetyGuard.validateEnvironment(safeEnv()))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsSupabaseProductionHost() {
        MockEnvironment env = safeEnv()
                .withProperty("spring.datasource.url", "jdbc:postgresql://aws-0-ap-south-1.pooler.supabase.com:6543/postgres");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TEST GUARD BLOCKED");
    }

    @Test
    void rejectsNonTestDatabaseName() {
        MockEnvironment env = safeEnv()
                .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/jeps_prod");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TEST GUARD BLOCKED");
    }

    @Test
    void rejectsSuperuserOrSupabaseFallbackDbUsername() {
        MockEnvironment env = safeEnv().withProperty("spring.datasource.username", "postgres");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refusing superuser");
    }

    @Test
    void rejectsCreateDropDdlAuto() {
        MockEnvironment env = safeEnv().withProperty("spring.jpa.hibernate.ddl-auto", "create-drop");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ddl-auto=create-drop");
    }

    @Test
    void rejectsProductionGmailSmtpHost() {
        MockEnvironment env = safeEnv().withProperty("spring.mail.host", "smtp.gmail.com");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.mail.host=smtp.gmail.com");
    }

    @Test
    void rejectsDefaultSharedUploadsDirectory() {
        MockEnvironment env = safeEnv().withProperty("app.upload-dir", "uploads");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.upload-dir");
    }

    @Test
    void rejectsFallbackSepayCredentials() {
        MockEnvironment env = safeEnv().withProperty("SEPAY_WEBHOOK_SECRET", "1234567890Hhh");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SEPAY_WEBHOOK_SECRET");
    }

    @Test
    void rejectsNonLocalBaseUrl() {
        MockEnvironment env = safeEnv().withProperty("app.base-url", "https://jeps-prod.up.railway.app");
        assertThatThrownBy(() -> TestEnvironmentSafetyGuard.validateEnvironment(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.base-url");
    }
}
