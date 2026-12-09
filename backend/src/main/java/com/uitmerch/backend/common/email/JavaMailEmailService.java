package com.uitmerch.backend.common.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.util.HtmlUtils;

@Slf4j
@Service("mailTransport")
@ConditionalOnProperty(name = "app.dev.mock-mail", havingValue = "false", matchIfMissing = true)
@RequiredArgsConstructor
public class JavaMailEmailService implements EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromAddress;

    @Value("${app.mail.from-name:UITMerch}")
    private String fromName;

    @Override
    public void sendAnnouncement(String email, String title, String message) {
        sendMail(email, "UITMerch — " + title.replaceAll("[\\r\\n]", " "),
            "<div style=\"font-family:Arial,sans-serif\"><h2>" + escape(title)
                + "</h2><p>" + escape(message) + "</p></div>");
    }

    @Override
    public void sendOtp(String toEmail, String otpCode) {
        sendMail(toEmail, "Your UITMerch verification code", buildHtml(otpCode));
    }

    @Override
    public void sendPasswordReset(String toEmail, String otpCode) {
        sendMail(toEmail, "Reset your UITMerch password", buildOtpHtml(
            "Password Reset",
            "Use the code below to reset your UITMerch password. It expires in <strong>15 minutes</strong>.",
            otpCode,
            "If you did not request a password reset, you can safely ignore this email."
        ));
    }

    @Override
    public void sendRegistrationAttemptNotice(String toEmail) {
        sendMail(toEmail, "Someone tried to register with your UITMerch email", """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">Registration attempt</h2>
              <p style="color:#444;">Someone tried to create a UITMerch account with this email address, which already has an account. Nothing was changed and no code was sent.</p>
              <p style="color:#444;">If this was you, log in or use "Forgot password". If not, you can ignore this email: your account is safe.</p>
            </div>
            """);
    }

    @Override
    public void sendOrganizationStatusUpdate(String toEmail, String organizationName, String status, String reason) {
        String name = HtmlUtils.htmlEscape(organizationName);
        String headline = switch (status) {
            case "PENDING" -> "Đã nhận đăng ký tổ chức";
            case "ACTIVE" -> "Tổ chức đã được duyệt";
            case "REJECTED" -> "Đăng ký tổ chức chưa được duyệt";
            case "SUSPENDED" -> "Tổ chức bị tạm ngừng";
            case "ARCHIVED" -> "Tổ chức đã được lưu trữ";
            default -> "Cập nhật trạng thái tổ chức";
        };
        String detail = switch (status) {
            case "PENDING" -> "Chúng tôi đã nhận đăng ký <strong>" + name + "</strong>. Quản trị viên sẽ xem xét và báo lại cho bạn.";
            case "ACTIVE" -> "<strong>" + name + "</strong> đang hoạt động: bạn có thể công bố vật phẩm và nhận đơn hàng.";
            case "REJECTED" -> "Đăng ký <strong>" + name + "</strong> chưa được duyệt. Bạn có thể chỉnh sửa và gửi lại.";
            case "SUSPENDED" -> "<strong>" + name + "</strong> tạm ngừng hoạt động. Các đơn hàng đang xử lý vẫn được giữ nguyên.";
            case "ARCHIVED" -> "<strong>" + name + "</strong> đã được lưu trữ và không thể hoạt động trở lại.";
            default -> "Trạng thái của <strong>" + name + "</strong> đã thay đổi.";
        };
        String why = reason == null || reason.isBlank() ? "" : "<p style=\"color:#444;\"><strong>Lý do:</strong> " + HtmlUtils.htmlEscape(reason) + "</p>";
        sendMail(toEmail, headline + " — " + organizationName.replaceAll("[\\r\\n]+", " "), """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">%s</h2>
              <p style="color:#444;">%s</p>
              %s
            </div>
            """.formatted(headline, detail, why));
    }

    @Override
    public void sendOrderPlacedConfirmation(String toEmail, String orderId) {
        String shortId = orderId.substring(0, 8).toUpperCase();
        String body = """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">Đặt hàng thành công!</h2>
              <p style="color:#444;">Đơn hàng <strong>#%s</strong> của bạn đã được tạo thành công
                 và đang chờ xác nhận từ ban tổ chức.</p>
              <p style="color:#444;">Chúng tôi sẽ thông báo cho bạn khi đơn hàng được cập nhật.</p>
              <p style="color:#888;font-size:12px;margin-top:24px">
                Mã đơn hàng đầy đủ: <code>%s</code><br>
                Cảm ơn bạn đã sử dụng UITMerch.
              </p>
            </div>
            """.formatted(shortId, orderId);
        sendMail(toEmail, "UITMerch — Đặt hàng thành công #" + shortId, body);
    }

    @Override
    public void sendOrderStatusUpdate(String toEmail, String orderId, String newStatus) {
        String shortId = orderId.substring(0, 8).toUpperCase();
        String statusVi = switch (newStatus) {
            case "CONFIRMED" -> "Đã xác nhận";
            case "READY"     -> "Sẵn sàng để nhận";
            case "COMPLETED" -> "Hoàn thành";
            default          -> newStatus;
        };
        String body = """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">Cập nhật đơn hàng</h2>
              <p style="color:#444;">Đơn hàng <strong>#%s</strong> của bạn đã được cập nhật:</p>
              <div style="background:#ffffff;border:1px solid #d0d0d0;border-radius:6px;
                          padding:20px;text-align:center;font-size:22px;font-weight:bold;color:#1a1a1a">
                %s
              </div>
              <p style="color:#888;font-size:12px;margin-top:24px">
                Mã đơn hàng đầy đủ: <code>%s</code><br>
                Cảm ơn bạn đã sử dụng UITMerch.
              </p>
            </div>
            """.formatted(shortId, escape(statusVi), escape(orderId));
        sendMail(toEmail, "UITMerch — Cập nhật đơn hàng #" + shortId, body);
    }

    @Override
    public void sendPickupScheduleNotification(String toEmail, String orderId,
                                               String pickupDate, String pickupTimeSlot,
                                               String location, String notes) {
        String notesHtml = (notes != null && !notes.isBlank())
            ? "<p style=\"color:#444;\"><strong>Ghi chú:</strong> " + HtmlUtils.htmlEscape(notes) + "</p>"
            : "";
        String body = """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">Lịch nhận hàng đã được tạo</h2>
              <p style="color:#444;">Đơn hàng <strong>%s</strong> của bạn đã sẵn sàng.
                 Vui lòng đến nhận theo lịch dưới đây:</p>
              <div style="background:#ffffff;border:1px solid #d0d0d0;border-radius:6px;padding:20px;margin:16px 0">
                <p style="margin:4px 0;color:#1a1a1a;"><strong>Ngày:</strong> %s</p>
                <p style="margin:4px 0;color:#1a1a1a;"><strong>Khung giờ:</strong> %s</p>
                <p style="margin:4px 0;color:#1a1a1a;"><strong>Địa điểm:</strong> %s</p>
              </div>
              %s
              <p style="color:#888;font-size:12px;margin-top:24px">
                Vui lòng xuất trình <strong>mã đơn hàng</strong> khi đến nhận.<br>
                Mã đơn: <strong>%s</strong>
              </p>
            </div>
            """.formatted(escape(orderId), escape(pickupDate), escape(pickupTimeSlot), escape(location), notesHtml, escape(orderId));
        sendMail(toEmail, "UITMerch — Lịch nhận hàng của bạn", body);
    }

    @Override
    public void sendOrderCancelledNotification(String toEmail, String orderId,
                                               String cancelReason, String cancelledBy) {
        String cancelledByVi = "customer".equalsIgnoreCase(cancelledBy) ? "Khách hàng" : "campaign".equalsIgnoreCase(cancelledBy) ? "Hệ thống preorder" : "Ban tổ chức";
        String body = """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">Đơn hàng đã bị huỷ</h2>
              <p style="color:#444;">Đơn hàng <strong>%s</strong> đã bị huỷ bởi <strong>%s</strong>.</p>
              <div style="background:#ffffff;border:1px solid #d0d0d0;border-radius:6px;
                          padding:16px;margin:16px 0;color:#444;">
                <strong>Lý do:</strong> %s
              </div>
              <p style="color:#888;font-size:12px;margin-top:24px">
                Nếu bạn có thắc mắc, vui lòng liên hệ ban tổ chức.<br>
                Cảm ơn bạn đã sử dụng UITMerch.
              </p>
            </div>
            """.formatted(escape(orderId), cancelledByVi, escape(cancelReason));
        sendMail(toEmail, "UITMerch — Đơn hàng đã bị huỷ", body);
    }

    private void sendMail(String toEmail, String subject, String html) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(new InternetAddress(fromAddress, fromName));
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
            log.info("Email '{}' sent to {}", subject, toEmail);
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw new IllegalStateException("Email transport failed", e);
        }
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }

    private String buildOtpHtml(String title, String description, String otpCode, String footer) {
        return """
            <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:32px;
                        background:#f9f9f9;border-radius:8px;border:1px solid #e0e0e0">
              <h2 style="color:#1a1a1a;margin-bottom:8px">%s</h2>
              <p style="color:#444;margin-bottom:24px">%s</p>
              <div style="background:#ffffff;border:1px solid #d0d0d0;border-radius:6px;
                          padding:20px;text-align:center;letter-spacing:8px;
                          font-size:32px;font-weight:bold;color:#1a1a1a">
                %s
              </div>
              <p style="color:#888;font-size:12px;margin-top:24px">%s</p>
            </div>
            """.formatted(title, description, otpCode, footer);
    }

    private String buildHtml(String otpCode) {
        return buildOtpHtml(
            "Email Verification",
            "Use the code below to verify your UITMerch account. It expires in <strong>15 minutes</strong>.",
            otpCode,
            "If you did not request this code, you can safely ignore this email."
        );
    }
}
