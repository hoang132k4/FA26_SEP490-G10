package com.jeps.unittest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.auth.service.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Never calls the real Brevo API: the HTTP client is a mock. */
@ExtendWith(OutputCaptureExtension.class)
class EmailServiceImplTest {

    private static final String KEY = "test-key-not-real";

    private final EmailServiceImpl service = new EmailServiceImpl();
    private final HttpClient http = mock(HttpClient.class);
    private final JavaMailSender smtp = mock(JavaMailSender.class);

    @BeforeEach
    void setUp() {
        set("httpClient", http);
        set("mailSender", smtp);
        set("configuredUsername", "smtp@jeps.test");
        set("configuredPassword", "secret");
        set("brevoSenderName", "JEPS Support");
    }

    private void set(String field, Object value) {
        ReflectionTestUtils.setField(service, field, value);
    }

    @SuppressWarnings("unchecked")
    private void brevoAnswers(int status) throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn("{\"code\":\"reply\"}");
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(response);
    }

    private void sendAll() {
        service.sendPasswordResetEmail("a@jeps.test", "https://jeps.test/reset?t=1");
        service.sendEmailChangeVerificationEmail("b@jeps.test", "Nguyễn \"An\"", "https://jeps.test/change?t=2");
        service.sendRegistrationVerificationEmail("c@jeps.test", "Bình", "https://jeps.test/verify?t=3");
    }

    private static JsonNode json(HttpRequest request) throws Exception {
        var out = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                out.writeBytes(bytes);
            }
            @Override public void onError(Throwable error) { throw new AssertionError(error); }
            @Override public void onComplete() { }
        });
        return new ObjectMapper().readTree(out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @SuppressWarnings("unchecked")
    void brevoKeySendsAllThreeEmailsOverHttps(CapturedOutput output) throws Exception {
        set("brevoApiKey", " " + KEY + "\n");
        set("brevoSenderEmail", "sender@jeps.test");
        brevoAnswers(201);
        sendAll();

        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(3)).send(requests.capture(), any(HttpResponse.BodyHandler.class));
        verifyNoInteractions(smtp);
        List<String> to = List.of("a@jeps.test", "b@jeps.test", "c@jeps.test");
        List<String> links = List.of("reset?t=1", "change?t=2", "verify?t=3");
        List<String> subjects = List.of("[JEPS] Hướng dẫn đặt lại mật khẩu của bạn",
                "[JEPS] Xác nhận thay đổi địa chỉ email của bạn", "[JEPS] Xác nhận địa chỉ email để kích hoạt tài khoản");
        for (int i = 0; i < 3; i++) {
            HttpRequest request = requests.getAllValues().get(i);
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.uri()).hasToString("https://api.brevo.com/v3/smtp/email");
            assertThat(request.timeout()).contains(Duration.ofSeconds(15));
            assertThat(request.headers().firstValue("api-key")).contains(KEY);
            assertThat(request.headers().firstValue("accept")).contains("application/json");
            assertThat(request.headers().firstValue("content-type")).contains("application/json");
            JsonNode body = json(request);
            assertThat(body.at("/sender/name").asText()).isEqualTo("JEPS Support");
            assertThat(body.at("/sender/email").asText()).isEqualTo("sender@jeps.test");
            assertThat(body.at("/to/0/email").asText()).isEqualTo(to.get(i));
            assertThat(body.get("subject").asText()).isEqualTo(subjects.get(i));
            assertThat(body.get("htmlContent").asText()).contains(links.get(i));
        }
        assertThat(output).contains("sent successfully via Brevo").doesNotContain(KEY).doesNotContain("reset?t=1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void brevoFallsBackToSmtpUsernameAsSender() throws Exception {
        set("brevoApiKey", KEY);
        set("brevoSenderEmail", " ");
        brevoAnswers(201);
        service.sendPasswordResetEmail("a@jeps.test", "https://jeps.test/reset");
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(json(request.getValue()).at("/sender/email").asText()).isEqualTo("smtp@jeps.test");
    }

    @Test
    @SuppressWarnings("unchecked")
    void brevoFailuresAreLoggedAndNeverThrown(CapturedOutput output) throws Exception {
        set("brevoApiKey", KEY);
        brevoAnswers(401);
        assertThatCode(this::sendAll).doesNotThrowAnyException();
        assertThat(output).contains("HTTP 401").doesNotContain("sent successfully").doesNotContain(KEY);

        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new IOException("timeout"));
        assertThatCode(this::sendAll).doesNotThrowAnyException();
        assertThat(output).contains("timeout").doesNotContain(KEY);
    }

    @Test
    void malformedKeyIsNotPrintedInLogs(CapturedOutput output) {
        set("brevoApiKey", "part-one\npart-two");
        assertThatCode(this::sendAll).doesNotThrowAnyException();
        verifyNoInteractions(http);
        assertThat(output).contains("BREVO_API_KEY contains invalid characters").doesNotContain("part-one");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void blankKeyKeepsSmtp(String key) throws Exception {
        set("brevoApiKey", key);
        when(smtp.createMimeMessage()).thenAnswer(call -> new MimeMessage((Session) null));
        sendAll();
        ArgumentCaptor<MimeMessage> messages = ArgumentCaptor.forClass(MimeMessage.class);
        verify(smtp, times(3)).send(messages.capture());
        verifyNoInteractions(http);
        MimeMessage first = messages.getAllValues().get(0);
        assertThat(first.getSubject()).isEqualTo("[JEPS] Hướng dẫn đặt lại mật khẩu của bạn");
        assertThat(first.getAllRecipients()[0]).hasToString("a@jeps.test");
        assertThat(first.getFrom()[0].toString()).contains("smtp@jeps.test");
    }

    @Test
    void missingCredentialsRunInSimulationMode(CapturedOutput output) {
        set("configuredUsername", "");
        sendAll();
        verifyNoInteractions(http, smtp);
        assertThat(output).contains("simulation mode").doesNotContain("reset?t=1");
    }
}
