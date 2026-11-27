package com.uitmerch.backend.regression;

import com.uitmerch.backend.auth.dto.AuthResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.MockHttpOutputMessage;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.delivery.enabled=false", "app.dev.seed-data=false"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class Boot4CompatibilityTest {
    @Autowired MockMvc mvc;
    @Autowired RequestMappingHandlerAdapter adapter;

    @Test
    void openApiAndSwaggerUiLoadWithBoot4() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.openapi").exists())
            .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    @SuppressWarnings("removal")
    void httpJsonKeepsRefreshTokensPrivate() throws Exception {
        var converter = adapter.getMessageConverters().stream()
            .filter(c -> c.canWrite(AuthResponse.class, MediaType.APPLICATION_JSON))
            .findFirst().orElseThrow();
        assertThat(converter).isInstanceOf(MappingJackson2HttpMessageConverter.class);
        var output = new MockHttpOutputMessage();
        ((MappingJackson2HttpMessageConverter) converter).write(
            new AuthResponse("access-token", null, "private-refresh-token", null, null, null, null, false),
            MediaType.APPLICATION_JSON, output);
        assertThat(output.getBodyAsString()).contains("access-token")
            .doesNotContain("refreshToken", "private-refresh-token");
    }
}
