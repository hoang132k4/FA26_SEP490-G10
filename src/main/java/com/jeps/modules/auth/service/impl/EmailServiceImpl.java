package com.jeps.modules.auth.service.impl;

import com.jeps.modules.auth.service.EmailService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class EmailServiceImpl implements EmailService {

    private static final URI BREVO_ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String configuredUsername;

    @Value("${spring.mail.password:}")
    private String configuredPassword;

    @Value("${app.brevo.api-key:}")
    private String brevoApiKey;

    @Value("${app.brevo.sender-email:}")
    private String brevoSenderEmail;

    @Value("${app.brevo.sender-name:JEPS Support}")
    private String brevoSenderName;

    @Autowired(required = false)
    private ObjectMapper objectMapper = new ObjectMapper();

    private HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Override
    public void sendPasswordResetEmail(String toEmail, String resetLink) {
        log.info("Dispatching password reset email to: {}", toEmail);

        String htmlContent = "<div style=\"font-family: Arial, sans-serif; line-height: 1.6; color: #1C2E3D; max-width: 600px; margin: 0 auto; padding: 20px; border: 1px solid #E8E4DA; border-radius: 8px;\">"
                + "<div style=\"text-align: center; margin-bottom: 20px;\">"
                + "<h2 style=\"color: #173B57; margin: 0;\">JEPS - Japanese Exam Preparation</h2>"
                + "</div>"
                + "<p>Xin chào,</p>"
                + "<p>Chúng tôi nhận được yêu cầu đặt lại mật khẩu cho tài khoản JEPS liên kết với địa chỉ email: <strong>" + toEmail + "</strong>.</p>"
                + "<p>Vui lòng bấm vào nút bên dưới để tiến hành đặt mật khẩu mới:</p>"
                + "<div style=\"text-align: center; margin: 25px 0 15px 0;\">"
                + "<a href=\"" + resetLink + "\" style=\"background-color: #315C78; color: #FFFFFF; text-decoration: none; padding: 12px 28px; border-radius: 6px; font-weight: bold; display: inline-block;\">Đặt lại mật khẩu</a>"
                + "</div>"
                + "<p style=\"font-size: 0.88em; color: #475569; margin-bottom: 6px;\">Hoặc sao chép liên kết bên dưới và dán vào thanh địa chỉ Chrome:</p>"
                + "<div style=\"background-color: #F1F5F9; padding: 10px 14px; border-radius: 6px; word-break: break-all; font-family: monospace; font-size: 0.85em; margin-bottom: 20px;\">"
                + "<a href=\"" + resetLink + "\" style=\"color: #2563EB; text-decoration: underline;\">" + resetLink + "</a>"
                + "</div>"
                + "<p style=\"font-size: 0.82em; color: #B45309; background-color: #FEF3C7; padding: 8px 12px; border-radius: 6px; margin-bottom: 20px;\">"
                + "💡 <strong>Mẹo:</strong> Nếu thư nằm trong mục <em>Thư rác (Spam)</em>, Google sẽ tạm khóa nút bấm. Bạn hãy bấm nút <strong>\"Báo cáo không phải thư rác\"</strong> ở đầu thư để mở khóa, hoặc dán liên kết trên vào Chrome."
                + "</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Liên kết này có hiệu lực trong vòng <strong>15 phút</strong> và chỉ sử dụng được 01 lần.</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này. Tài khoản của bạn vẫn được bảo mật an toàn.</p>"
                + "<hr style=\"border: none; border-top: 1px solid #E8E4DA; margin: 20px 0;\">"
                + "<p style=\"font-size: 0.8em; color: #94A3B8; text-align: center;\">JEPS Japanese Learning Platform &copy; 2026</p>"
                + "</div>";

        dispatchHtmlEmail(toEmail, "[JEPS] Hướng dẫn đặt lại mật khẩu của bạn", htmlContent, "Password reset email");
    }

    @Override
    public void sendEmailChangeVerificationEmail(String newEmail, String fullName, String verificationLink) {
        log.info("Dispatching email change verification email to: {}", newEmail);

        String displayName = (fullName != null && !fullName.isBlank()) ? fullName.trim() : "bạn";
        String htmlContent = "<div style=\"font-family: Arial, sans-serif; line-height: 1.6; color: #1C2E3D; max-width: 600px; margin: 0 auto; padding: 20px; border: 1px solid #E8E4DA; border-radius: 8px;\">"
                + "<div style=\"text-align: center; margin-bottom: 20px;\">"
                + "<h2 style=\"color: #173B57; margin: 0;\">JEPS - Japanese Exam Preparation</h2>"
                + "</div>"
                + "<p>Xin chào <strong>" + displayName + "</strong>,</p>"
                + "<p>Chúng tôi nhận được yêu cầu cập nhật địa chỉ email tài khoản JEPS sang địa chỉ mới: <strong>" + newEmail + "</strong>.</p>"
                + "<p>Vui lòng bấm vào nút bên dưới để xác nhận địa chỉ email mới này:</p>"
                + "<div style=\"text-align: center; margin: 25px 0 15px 0;\">"
                + "<a href=\"" + verificationLink + "\" style=\"background-color: #315C78; color: #FFFFFF; text-decoration: none; padding: 12px 28px; border-radius: 6px; font-weight: bold; display: inline-block;\">Xác nhận địa chỉ Email mới</a>"
                + "</div>"
                + "<p style=\"font-size: 0.88em; color: #475569; margin-bottom: 6px;\">Hoặc sao chép liên kết bên dưới và dán vào thanh địa chỉ trình duyệt:</p>"
                + "<div style=\"background-color: #F1F5F9; padding: 10px 14px; border-radius: 6px; word-break: break-all; font-family: monospace; font-size: 0.85em; margin-bottom: 20px;\">"
                + "<a href=\"" + verificationLink + "\" style=\"color: #2563EB; text-decoration: underline;\">" + verificationLink + "</a>"
                + "</div>"
                + "<p style=\"font-size: 0.82em; color: #B45309; background-color: #FEF3C7; padding: 8px 12px; border-radius: 6px; margin-bottom: 20px;\">"
                + "💡 <strong>Mẹo:</strong> Nếu thư nằm trong mục <em>Thư rác (Spam)</em>, hãy đánh dấu <strong>\"Không phải thư rác\"</strong> hoặc dán liên kết trên trực tiếp vào trình duyệt."
                + "</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Liên kết này có hiệu lực trong vòng <strong>15 phút</strong> và chỉ sử dụng được 01 lần.</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Nếu bạn không yêu cầu thay đổi email, vui lòng bỏ qua email này. Địa chỉ email hiện tại của tài khoản sẽ không bị thay đổi.</p>"
                + "<hr style=\"border: none; border-top: 1px solid #E8E4DA; margin: 20px 0;\">"
                + "<p style=\"font-size: 0.8em; color: #94A3B8; text-align: center;\">JEPS Japanese Learning Platform &copy; 2026</p>"
                + "</div>";

        dispatchHtmlEmail(newEmail, "[JEPS] Xác nhận thay đổi địa chỉ email của bạn", htmlContent, "Email change verification email");
    }

    @Override
    public void sendRegistrationVerificationEmail(String toEmail, String fullName, String verificationLink) {
        log.info("Dispatching registration verification email to: {}", toEmail);

        String displayName = (fullName != null && !fullName.isBlank()) ? fullName.trim() : "bạn";
        String htmlContent = "<div style=\"font-family: Arial, sans-serif; line-height: 1.6; color: #1C2E3D; max-width: 600px; margin: 0 auto; padding: 20px; border: 1px solid #E8E4DA; border-radius: 8px;\">"
                + "<div style=\"text-align: center; margin-bottom: 20px;\">"
                + "<h2 style=\"color: #173B57; margin: 0;\">JEPS - Japanese Exam Preparation</h2>"
                + "</div>"
                + "<p>Xin chào <strong>" + displayName + "</strong>,</p>"
                + "<p>Cảm ơn bạn đã đăng ký tài khoản tại <strong>JEPS</strong> với địa chỉ email: <strong>" + toEmail + "</strong>.</p>"
                + "<p>Vui lòng bấm vào nút bên dưới để xác nhận email và kích hoạt tài khoản của bạn:</p>"
                + "<div style=\"text-align: center; margin: 25px 0 15px 0;\">"
                + "<a href=\"" + verificationLink + "\" style=\"background-color: #315C78; color: #FFFFFF; text-decoration: none; padding: 12px 28px; border-radius: 6px; font-weight: bold; display: inline-block;\">Xác nhận Email & Kích hoạt tài khoản</a>"
                + "</div>"
                + "<p style=\"font-size: 0.88em; color: #475569; margin-bottom: 6px;\">Hoặc sao chép liên kết bên dưới và dán vào thanh địa chỉ trình duyệt:</p>"
                + "<div style=\"background-color: #F1F5F9; padding: 10px 14px; border-radius: 6px; word-break: break-all; font-family: monospace; font-size: 0.85em; margin-bottom: 20px;\">"
                + "<a href=\"" + verificationLink + "\" style=\"color: #2563EB; text-decoration: underline;\">" + verificationLink + "</a>"
                + "</div>"
                + "<p style=\"font-size: 0.82em; color: #B45309; background-color: #FEF3C7; padding: 8px 12px; border-radius: 6px; margin-bottom: 20px;\">"
                + "💡 <strong>Mẹo:</strong> Nếu thư nằm trong mục <em>Thư rác (Spam)</em>, hãy đánh dấu <strong>\"Không phải thư rác\"</strong> hoặc dán liên kết trên trực tiếp vào trình duyệt."
                + "</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Liên kết này có hiệu lực trong vòng <strong>15 phút</strong> và chỉ sử dụng được 01 lần.</p>"
                + "<p style=\"font-size: 0.9em; color: #64748B;\">Nếu bạn không thực hiện đăng ký tài khoản này, vui lòng bỏ qua email này.</p>"
                + "<hr style=\"border: none; border-top: 1px solid #E8E4DA; margin: 20px 0;\">"
                + "<p style=\"font-size: 0.8em; color: #94A3B8; text-align: center;\">JEPS Japanese Learning Platform &copy; 2026</p>"
                + "</div>";

        dispatchHtmlEmail(toEmail, "[JEPS] Xác nhận địa chỉ email để kích hoạt tài khoản", htmlContent, "Registration verification email");
    }

    /** Có BREVO_API_KEY thì gửi qua Brevo (HTTPS 443, dùng khi máy chủ chặn cổng SMTP), không thì gửi SMTP. */
    private void dispatchHtmlEmail(String toEmail, String subject, String htmlContent, String logContext) {
        if (hasText(brevoApiKey)) {
            sendViaBrevoApi(toEmail, subject, htmlContent, logContext);
            return;
        }
        if (mailSender == null || !hasText(configuredUsername) || !hasText(configuredPassword)) {
            log.warn("{}: neither Brevo nor SMTP credentials are configured. Running in local simulation mode (link omitted from logs for security).", logContext);
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(configuredUsername.trim(), "JEPS Support");
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);
            mailSender.send(message);
            log.info("{} sent successfully via SMTP to: {}", logContext, toEmail);
        } catch (Exception e) {
            log.error("{} failed via SMTP to {}: {}", logContext, toEmail, e.getMessage(), e);
        }
    }

    private void sendViaBrevoApi(String toEmail, String subject, String htmlContent, String logContext) {
        String senderEmail = hasText(brevoSenderEmail) ? brevoSenderEmail : configuredUsername;
        if (!hasText(senderEmail)) {
            log.error("{} not sent: BREVO_SENDER_EMAIL is empty.", logContext);
            return;
        }
        String apiKey = brevoApiKey.trim();
        // HttpRequest puts an invalid header value in its exception message, which would leak the key into the logs.
        if (!apiKey.chars().allMatch(c -> c > 0x20 && c < 0x7F)) {
            log.error("{} not sent: BREVO_API_KEY contains invalid characters.", logContext);
            return;
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "sender", Map.of("name", hasText(brevoSenderName) ? brevoSenderName.trim() : "JEPS Support",
                            "email", senderEmail.trim()),
                    "to", List.of(Map.of("email", toEmail)),
                    "subject", subject,
                    "htmlContent", htmlContent));
            HttpRequest request = HttpRequest.newBuilder(BREVO_ENDPOINT)
                    .timeout(Duration.ofSeconds(15))
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .header("api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 == 2) {
                log.info("{} sent successfully via Brevo to: {}", logContext, toEmail);
            } else {
                log.error("{} failed via Brevo to {}: HTTP {} {}", logContext, toEmail, response.statusCode(), response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("{} interrupted while sending via Brevo to {}", logContext, toEmail);
        } catch (Exception e) {
            log.error("{} failed via Brevo to {}: {}", logContext, toEmail, e.getMessage(), e);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
