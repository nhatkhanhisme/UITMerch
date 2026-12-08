package com.uitmerch.backend.common.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Slf4j
@Service("mailTransport")
@Profile("local | docker | test")
@ConditionalOnProperty(name = "app.dev.mock-mail", havingValue = "true")
public class DevEmailService implements EmailService {
    @Override public void sendAnnouncement(String email, String title, String message) {
        log.info("[DEV] Announcement '{}' to {}", title, email);
    }

    @Override
    public void sendOtp(String toEmail, String otpCode) {
        log.info("[DEV] Verification mail suppressed; OTP is not logged.");
    }

    @Override
    public void sendPasswordReset(String toEmail, String otpCode) {
        log.info("[DEV] Password-reset mail suppressed; OTP is not logged.");
    }

    @Override
    public void sendRegistrationAttemptNotice(String toEmail) {
        log.info("[DEV] Registration-attempt notice suppressed.");
    }

    @Override
    public void sendOrganizationStatusUpdate(String toEmail, String organizationName, String status, String reason) {
        log.info("[DEV] Organization status mail suppressed: {} is now {}", organizationName, status);
    }

    @Override
    public void sendOrderPlacedConfirmation(String toEmail, String orderId) {
        log.info("===== [DEV] Order placed confirmation {} (to: {}) =====", orderId, toEmail);
    }

    @Override
    public void sendOrderStatusUpdate(String toEmail, String orderId, String newStatus) {
        log.info("===== [DEV] Order {} status → {} (to: {}) =====", orderId, newStatus, toEmail);
    }

    @Override
    public void sendPickupScheduleNotification(String toEmail, String orderId,
                                               String pickupDate, String pickupTimeSlot,
                                               String location, String notes) {
        log.info("===== [DEV] Pickup schedule for order {} — {}, {} @ {} (to: {}) =====",
            orderId, pickupDate, pickupTimeSlot, location, toEmail);
    }

    @Override
    public void sendOrderCancelledNotification(String toEmail, String orderId,
                                               String cancelReason, String cancelledBy) {
        log.info("===== [DEV] Order {} cancelled by {} — reason: {} (to: {}) =====",
            orderId, cancelledBy, cancelReason, toEmail);
    }
}
