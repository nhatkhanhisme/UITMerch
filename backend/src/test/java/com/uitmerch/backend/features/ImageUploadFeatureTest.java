package com.uitmerch.backend.features;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.upload.SafeImageFile;
import com.uitmerch.backend.common.storage.StorageService;
import com.uitmerch.backend.common.upload.FileUploadResponse;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockMultipartFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.io.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class ImageUploadFeatureTest extends BackendFeatureTest {
    @MockitoBean StorageService storage;
    private byte[] png() throws Exception {
        var output=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB),"png",output);
        return output.toByteArray();
    }
    @Test void uploadsRequireAuthenticationAndOrganizationMembership() throws Exception {
        reset(storage);var org=organization();var owner=users.findById(org.getOwnerId()).orElseThrow();
        var file=new MockMultipartFile("file","photo.png","image/png",png());String route="/api/v1/uploads/organizations/"+org.getId()+"/logo";
        mvc.perform(multipart("/api/v1/uploads/avatar").file(file)).andExpect(status().isUnauthorized());
        for(UserRole role:new UserRole[]{UserRole.CUSTOMER,UserRole.ADMIN})mvc.perform(multipart(route).file(file).header("Authorization","Bearer "+token(user(role)))).andExpect(status().isNotFound());
        mvc.perform(multipart(route).file(file).header("Authorization","Bearer "+token(user(UserRole.ORGANIZER)))).andExpect(status().isNotFound());
        verifyNoInteractions(storage);
        when(storage.uploadFile(any(),eq("org-assets"),eq("organizations/"+org.getId()+"/logo")))
            .thenReturn(new FileUploadResponse(null, "https://storage.example.test/image.png", null, null));
        mvc.perform(multipart(route).file(file).header("Authorization","Bearer "+token(owner))).andExpect(status().isOk());
        verify(storage).uploadFile(isA(SafeImageFile.class),eq("org-assets"),eq("organizations/"+org.getId()+"/logo"));
    }
    @Test void spoofedMimeSvgAndOversizedInputNeverReachStorageAndPolyglotsAreReencoded() throws Exception {
        reset(storage);var customer=user(UserRole.CUSTOMER);String access=token(customer);
        for(var file:new MockMultipartFile[]{new MockMultipartFile("file","image.png","image/png","<script>alert(1)</script>".getBytes()),
            new MockMultipartFile("file","image.svg","image/svg+xml","<svg/>".getBytes()),
            new MockMultipartFile("file","huge.png","image/png",new byte[10*1024*1024+1])})
            mvc.perform(multipart("/api/v1/uploads/avatar").file(file).header("Authorization","Bearer "+access)).andExpect(status().isBadRequest());
        verifyNoInteractions(storage);
        var source=new ByteArrayOutputStream();source.write(png());source.write("<script>injected</script>".getBytes());
        when(storage.uploadFile(any(),eq("avatars"),eq(customer.getId().toString()))).thenAnswer(call->{
            SafeImageFile image=call.getArgument(0);assertThat(new String(image.getBytes(),StandardCharsets.ISO_8859_1)).doesNotContain("<script>");
            assertThat(image.getContentType()).isEqualTo("image/png");
            return new FileUploadResponse(null, "https://storage.example.test/image.png", null, null);
        });
        mvc.perform(multipart("/api/v1/uploads/avatar").file(new MockMultipartFile("file","../../image.html","image/png",source.toByteArray()))
            .header("Authorization","Bearer "+access)).andExpect(status().isOk());
    }
    @Test void uploadsFollowMembershipAndPermission() throws Exception {
        reset(storage);var org=organization();
        var manager=user(UserRole.ORGANIZER);
        organizationMembers.save(new com.uitmerch.backend.organization.entity.OrganizationMember(org.getId(),manager.getId(),com.uitmerch.backend.organization.entity.OrganizationMemberRole.MANAGER));
        var file=new MockMultipartFile("file","photo.png","image/png",png());
        when(storage.uploadFile(any(),eq("org-assets"),anyString())).thenReturn(new FileUploadResponse(null,"https://storage.example.test/image.png",null,null));
        String auth="Bearer "+token(manager);String base="/api/v1/uploads/organizations/"+org.getId()+"/";
        // a manager may upload catalog images but not the profile images (ORG_SETTINGS)
        for(String kind:new String[]{"merch","events"})mvc.perform(multipart(base+kind).file(file).header("Authorization",auth)).andExpect(status().isOk());
        for(String kind:new String[]{"logo","cover"})mvc.perform(multipart(base+kind).file(file).header("Authorization",auth)).andExpect(status().isForbidden());
        verify(storage,times(2)).uploadFile(any(),eq("org-assets"),anyString());
        // the owner may upload every kind; a stranger gets 404 for every kind and storage is never touched
        String owner="Bearer "+token(users.findById(org.getOwnerId()).orElseThrow());
        for(String kind:new String[]{"logo","cover","merch","events"})mvc.perform(multipart(base+kind).file(file).header("Authorization",owner)).andExpect(status().isOk());
        reset(storage);
        for(String kind:new String[]{"logo","merch"})mvc.perform(multipart(base+kind).file(file).header("Authorization","Bearer "+token(user(UserRole.ORGANIZER)))).andExpect(status().isNotFound());
        verifyNoInteractions(storage);
    }
}
