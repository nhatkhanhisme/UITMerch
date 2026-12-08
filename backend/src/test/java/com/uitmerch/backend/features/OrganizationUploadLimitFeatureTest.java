package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.StorageException;
import com.uitmerch.backend.common.storage.StorageService;
import com.uitmerch.backend.common.upload.FileUploadResponse;
import com.uitmerch.backend.organization.entity.Organization;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

/**
 * P3 E: an organization that is not ACTIVE may upload at most 10 images and 20 MB in total (every kind counts),
 * an ARCHIVED one none, an ACTIVE one is not limited. The byte limit is lowered here so a few small images reach it.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
@TestPropertySource(properties = {"app.storage.pending-org.max-files=10", "app.storage.pending-org.max-total-bytes=12000"})
class OrganizationUploadLimitFeatureTest extends BackendFeatureTest {
    @MockitoBean StorageService storage;

    @BeforeEach void storageAnswers() {
        reset(storage);
        when(storage.uploadFile(any(), anyString(), anyString())).thenAnswer(call -> new FileUploadResponse("image.png", "https://storage.example.test/" + UUID.randomUUID() + ".png", 1L, "image/png"));
    }

    /** A noisy PNG: it does not compress, so its size is a few KB whatever the encoder does. */
    private MockMultipartFile noisy() throws Exception {
        BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
        Random random = new Random();
        for (int x = 0; x < 40; x++) for (int y = 0; y < 40; y++) image.setRGB(x, y, random.nextInt(0xFFFFFF));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return new MockMultipartFile("file", "photo.png", "image/png", output.toByteArray());
    }

    private MockMultipartFile tiny() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("file", "photo.png", "image/png", output.toByteArray());
    }

    private ResultActions upload(User who, Organization org, String kind, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart("/api/v1/uploads/organizations/" + org.getId() + "/" + kind).file(file).header("Authorization", "Bearer " + token(who)));
    }

    private User owner(Organization org) { return users.findById(org.getOwnerId()).orElseThrow(); }

    private Organization pending() { return withStatus(organization(), OrganizationStatus.PENDING); }

    private long rows(Organization org, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM organization_uploads WHERE org_id = ? AND status = ?", Long.class, org.getId(), status);
    }

    @Test void aPendingOrganizationGetsTenFilesAcrossEveryKindAndTheEleventhIsRefused() throws Exception {
        Organization org = pending();
        String[] kinds = {"logo", "cover", "merch", "events"};
        for (int i = 0; i < 10; i++) upload(owner(org), org, kinds[i % 4], tiny()).andExpect(status().isOk());
        assertThat(rows(org, "CONFIRMED")).isEqualTo(10);
        reset(storage);
        upload(owner(org), org, "merch", tiny()).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("An organization that is not active yet has reached its upload limit (number of images or total size)."));
        assertThat(rows(org, "CONFIRMED")).isEqualTo(10);
        verifyNoStorageCall();
    }

    private void verifyNoStorageCall() {
        verifyNoInteractions(storage);
    }

    @Test void theTotalSizeIsLimitedToo() throws Exception {
        Organization org = pending();
        int accepted = 0;
        while (accepted < 6) {
            var result = upload(owner(org), org, "merch", noisy()).andReturn().getResponse();
            if (result.getStatus() == 409) break;
            assertThat(result.getStatus()).isEqualTo(200);
            accepted++;
        }
        assertThat(accepted).isBetween(1, 4);
        long total = jdbc.queryForObject("SELECT coalesce(sum(size_bytes), 0) FROM organization_uploads WHERE org_id = ?", Long.class, org.getId());
        assertThat(total).isLessThanOrEqualTo(12_000);
        upload(owner(org), org, "logo", noisy()).andExpect(status().isConflict());
    }

    @Test void rejectedAndSuspendedAreLimitedAndArchivedIsRefused() throws Exception {
        for (OrganizationStatus status : List.of(OrganizationStatus.REJECTED, OrganizationStatus.SUSPENDED)) {
            Organization org = withStatus(organization(), status, "reason");
            for (int i = 0; i < 10; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, url, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 'https://x.example/a.png', 10)", org.getId(), org.getOwnerId());
            upload(owner(org), org, "cover", tiny()).andExpect(status().isConflict());
        }
        Organization archived = withStatus(organization(), OrganizationStatus.ARCHIVED, "reason");
        upload(owner(archived), archived, "logo", tiny()).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("An archived organization cannot upload images."));
    }

    @Test void anActiveOrganizationIsNotLimitedButItsUploadsAreRecorded() throws Exception {
        Organization org = organization();
        for (int i = 0; i < 12; i++) upload(owner(org), org, "merch", tiny()).andExpect(status().isOk());
        assertThat(rows(org, "CONFIRMED")).isEqualTo(12);
        var row = jdbc.queryForMap("SELECT kind, uploader_id, size_bytes, url FROM organization_uploads WHERE org_id = ? LIMIT 1", org.getId());
        assertThat(row.get("kind")).isEqualTo("merch");
        assertThat(row.get("uploader_id")).isEqualTo(org.getOwnerId());
        assertThat(((Number) row.get("size_bytes")).longValue()).isPositive();
        assertThat(row.get("url").toString()).startsWith("https://storage.example.test/");
    }

    @Test void aFailedStorageCallGivesTheSlotBack() throws Exception {
        Organization org = pending();
        for (int i = 0; i < 9; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, url, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 'https://x.example/a.png', 10)", org.getId(), org.getOwnerId());
        when(storage.uploadFile(any(), anyString(), anyString())).thenThrow(new StorageException("boom"));
        upload(owner(org), org, "logo", tiny()).andExpect(status().is5xxServerError());
        assertThat(rows(org, "RESERVED")).isZero();
        assertThat(rows(org, "CONFIRMED")).isEqualTo(9);
        doAnswer(call -> new FileUploadResponse("image.png", "https://storage.example.test/ok.png", 1L, "image/png"))
            .when(storage).uploadFile(any(), anyString(), anyString()); // not when(...): calling the throwing stub would throw here
        upload(owner(org), org, "logo", tiny()).andExpect(status().isOk());
    }

    @Test void aStaleReservationIsIgnoredAndAFreshOneCounts() throws Exception {
        Organization org = pending();
        for (int i = 0; i < 9; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 10)", org.getId(), org.getOwnerId());
        jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes, created_at) VALUES (?, ?, 'merch', 'RESERVED', 10, now() - interval '1 hour')", org.getId(), org.getOwnerId());
        upload(owner(org), org, "logo", tiny()).andExpect(status().isOk()); // the hour-old reservation (a crashed upload) took no slot
        Organization other = pending();
        for (int i = 0; i < 9; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 10)", other.getId(), other.getOwnerId());
        jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, 'merch', 'RESERVED', 10)", other.getId(), other.getOwnerId());
        upload(owner(other), other, "logo", tiny()).andExpect(status().isConflict()); // an upload that is running right now holds its slot
    }

    @Test void twoParallelUploadsAtTheLimitLetOnlyOneThrough() throws Exception {
        Organization org = pending();
        for (int i = 0; i < 9; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 10)", org.getId(), org.getOwnerId());
        MockMultipartFile file = tiny();
        List<Boolean> results = parallel(2, () -> {
            try { upload(owner(org), org, "logo", file).andExpect(status().isOk()); }
            catch (AssertionError | Exception e) { throw new com.uitmerch.backend.common.exception.ConflictException("refused"); }
        });
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(rows(org, "CONFIRMED")).isEqualTo(10);
    }

    @Test void aNonMemberStillGetsTheGatesAnswerAndTheAvatarRouteIsNotCounted() throws Exception {
        Organization org = pending();
        upload(user(UserRole.CUSTOMER), org, "logo", tiny()).andExpect(status().isNotFound());
        assertThat(rows(org, "CONFIRMED")).isZero();
        User someone = user(UserRole.CUSTOMER);
        mvc.perform(multipart("/api/v1/uploads/avatar").file(tiny()).header("Authorization", "Bearer " + token(someone))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organization_uploads WHERE uploader_id = ?", Long.class, someone.getId())).isZero();
    }
}
