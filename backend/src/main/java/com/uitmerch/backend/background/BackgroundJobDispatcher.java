package com.uitmerch.backend.background;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uitmerch.backend.ai.service.*;
import com.uitmerch.backend.common.email.EmailService;
import com.uitmerch.backend.organization.notice.OrganizationNoticeService;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.notification.announcement.AnnouncementDispatcher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
public class BackgroundJobDispatcher {
    private final BackgroundJobClaimService claims;
    private final EmailService transport;
    private final EmbeddingService embedding;
    private final MerchEmbeddingService merchEmbedding;
    private final MerchItemRepository merch;
    private final ObjectMapper json;
    private final AnnouncementDispatcher announcements;
    private final ObjectProvider<GeminiKeyRotator> geminiKeys;
    private final OrganizationNoticeService organizationNotices;

    public BackgroundJobDispatcher(BackgroundJobClaimService claims, @Qualifier("mailTransport") EmailService transport,
        EmbeddingService embedding, MerchEmbeddingService merchEmbedding, MerchItemRepository merch, ObjectMapper json,
        AnnouncementDispatcher announcements,
        ObjectProvider<GeminiKeyRotator> geminiKeys, OrganizationNoticeService organizationNotices) {
        this.claims = claims; this.transport = transport; this.embedding = embedding;
        this.merchEmbedding = merchEmbedding; this.merch = merch; this.json = json;
        this.announcements = announcements;
        this.geminiKeys = geminiKeys;
        this.organizationNotices = organizationNotices;
    }

    // Claim and result transactions are separate; no database transaction is held while doing provider I/O.
    public boolean dispatchNext() {
        var keys = geminiKeys.getIfAvailable();
        // Missing or exhausted production credentials must not consume durable retries or block mail.
        var claimed = claims.claim(keys == null || keys.hasKeys());
        if (claimed.isEmpty()) return false;
        BackgroundJob job = claimed.get();
        boolean success = false;
        String error = null;
        try {
            switch (job.getKind()) {
                case "EMAIL" -> sendMail(job);
                case "ANNOUNCEMENT" -> announcements.deliverBatch(UUID.fromString(job.getPayload()));
                case "ORG_NOTICE" -> organizationNotices.deliver(UUID.fromString(job.getPayload()));
                case "EMBEDDING" -> {
                    UUID id = UUID.fromString(job.getPayload());
                    var item = merch.findById(id);
                    if (item.isPresent()) {
                        String text = item.get().getName() + (item.get().getDescription() == null ? "" : " " + item.get().getDescription());
                        merchEmbedding.store(id, embedding.embed(text));
                    }
                }
                default -> throw new IllegalStateException("Unknown job kind");
            }
            success = true;
        } catch (Exception e) {
            error = e.getClass().getSimpleName();
            log.warn("Background job {} attempt {} failed ({})", job.getId(), job.getAttempts(), error);
        }
        claims.finish(job.getId(), job.getAttempts(), success, error);
        return true;
    }

    private void sendMail(BackgroundJob job) throws Exception {
        var mail = json.readValue(job.getPayload(), BackgroundJobService.MailPayload.class);
        var args = mail.arguments();
        if (("OTP".equals(mail.template()) || "RESET".equals(mail.template()) || "PICKUP_RECEIPT".equals(mail.template()))
            && job.getCreatedAt().plusSeconds(15 * 60).isBefore(LocalDateTime.now())) return;
        switch (mail.template()) {
            case "ANNOUNCEMENT" -> transport.sendAnnouncement(mail.recipient(), args.get(0), args.get(1));
            case "PICKUP_RECEIPT" -> transport.sendAnnouncement(mail.recipient(), "Xác minh nhận hàng",
                "Mã xác minh cho đơn #" + args.get(1) + ": " + args.get(0) + ". Mã hết hạn sau 15 phút.");
            case "OTP" -> transport.sendOtp(mail.recipient(), args.get(0));
            case "RESET" -> transport.sendPasswordReset(mail.recipient(), args.get(0));
            case "ACCOUNT_EXISTS" -> transport.sendRegistrationAttemptNotice(mail.recipient());
            case "ORG_STATUS" -> transport.sendOrganizationStatusUpdate(mail.recipient(), args.get(0), args.get(1), args.get(2).isEmpty() ? null : args.get(2));
            case "PLACED" -> transport.sendOrderPlacedConfirmation(mail.recipient(), args.get(0));
            case "STATUS" -> transport.sendOrderStatusUpdate(mail.recipient(), args.get(0), args.get(1));
            case "PICKUP" -> transport.sendPickupScheduleNotification(mail.recipient(), args.get(0), args.get(1), args.get(2), args.get(3), args.get(4));
            case "CANCELLED" -> transport.sendOrderCancelledNotification(mail.recipient(), args.get(0), args.get(1), args.get(2));
            default -> throw new IllegalStateException("Unknown mail template");
        }
    }
}
