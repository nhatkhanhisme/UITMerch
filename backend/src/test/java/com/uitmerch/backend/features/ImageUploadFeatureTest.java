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
    @Test void uploadsRequireAuthenticationRoleAndOrganizationOwnership() throws Exception {
        reset(storage);var org=organization();var owner=users.findById(org.getOwnerId()).orElseThrow();
        var file=new MockMultipartFile("file","photo.png","image/png",png());String route="/api/v1/uploads/organizations/"+org.getId()+"/logo";
        mvc.perform(multipart("/api/v1/uploads/avatar").file(file)).andExpect(status().isUnauthorized());
        mvc.perform(multipart(route).file(file).header("Authorization","Bearer "+token(user(UserRole.CUSTOMER)))).andExpect(status().isForbidden());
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
}
