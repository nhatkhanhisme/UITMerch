package com.uitmerch.backend.common.upload;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counts what an organization has uploaded. An organization that is not ACTIVE may hold at most
 * {@code app.storage.pending-org.max-files} files and {@code max-total-bytes} bytes in total, whatever the kind
 * (logo, cover, merch, events); an ARCHIVED one may upload nothing; an ACTIVE one is only recorded.
 *
 * <p>A slot is reserved BEFORE the file goes to storage, under the organization row lock, so two parallel uploads
 * cannot both pass the count. A reservation that was never confirmed (a crash) stops counting after
 * {@link #RESERVATION_MINUTES}. Deleting an image does not give quota back (there is no delete route).
 */
@Service
@RequiredArgsConstructor
public class OrganizationUploadLedger {
    static final int RESERVATION_MINUTES = 10;
    static final String LIMIT_MESSAGE = "An organization that is not active yet has reached its upload limit (number of images or total size).";

    private final OrganizationRepository organizations;
    private final JdbcTemplate jdbc;
    @Value("${app.storage.pending-org.max-files:10}") private int maxFiles;
    @Value("${app.storage.pending-org.max-total-bytes:20971520}") private long maxTotalBytes;

    @Transactional
    public UUID reserve(UUID orgId, UUID uploaderId, String kind, long sizeBytes) {
        Organization org = organizations.findLockedById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found for this account."));
        if (org.getStatus() == OrganizationStatus.ARCHIVED) throw new ConflictException("An archived organization cannot upload images.");
        jdbc.update("DELETE FROM organization_uploads WHERE org_id = ? AND status = 'RESERVED' AND created_at < now() - make_interval(mins => ?)",
            orgId, RESERVATION_MINUTES);
        if (org.getStatus() != OrganizationStatus.ACTIVE) {
            Map<String, Object> used = jdbc.queryForMap("SELECT count(*) AS files, coalesce(sum(size_bytes), 0) AS bytes FROM organization_uploads WHERE org_id = ?", orgId);
            long files = ((Number) used.get("files")).longValue();
            long bytes = ((Number) used.get("bytes")).longValue();
            if (files + 1 > maxFiles || bytes + sizeBytes > maxTotalBytes) throw new ConflictException(LIMIT_MESSAGE);
        }
        return jdbc.queryForObject("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, ?, 'RESERVED', ?) RETURNING id",
            UUID.class, orgId, uploaderId, kind, sizeBytes);
    }

    @Transactional
    public void confirm(UUID slot, String url) {
        jdbc.update("UPDATE organization_uploads SET status = 'CONFIRMED', url = ? WHERE id = ?", url, slot);
    }

    /** The storage call failed: the slot goes back. */
    @Transactional
    public void release(UUID slot) {
        jdbc.update("DELETE FROM organization_uploads WHERE id = ? AND status = 'RESERVED'", slot);
    }
}
