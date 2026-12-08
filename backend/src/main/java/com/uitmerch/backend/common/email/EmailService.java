package com.uitmerch.backend.common.email;

public interface EmailService {
    void sendAnnouncement(String toEmail, String title, String message);
    void sendOtp(String toEmail, String otpCode);
    void sendPasswordReset(String toEmail, String otpCode);
    /** Someone tried to register an email that already has a verified account; sent to that mailbox only. */
    void sendRegistrationAttemptNotice(String toEmail);
    /** Organization status change; {@code status} is the new OrganizationStatus name (PENDING = submission received); {@code reason} may be null. */
    void sendOrganizationStatusUpdate(String toEmail, String organizationName, String status, String reason);
    void sendOrderPlacedConfirmation(String toEmail, String orderId);
    void sendOrderStatusUpdate(String toEmail, String orderId, String newStatus);
    void sendPickupScheduleNotification(String toEmail, String orderId,
                                        String pickupDate, String pickupTimeSlot,
                                        String location, String notes);
    void sendOrderCancelledNotification(String toEmail, String orderId,
                                        String cancelReason, String cancelledBy);
}
