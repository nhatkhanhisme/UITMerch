package com.uitmerch.backend.regression;

import com.uitmerch.backend.ai.service.*;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.service.MerchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockMultipartFile;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class VisualSearchRegressionTest {
    private final VisionAiService vision = mock(VisionAiService.class);
    private final EmbeddingService embedding = mock(EmbeddingService.class);
    private final MerchEmbeddingService indexed = mock(MerchEmbeddingService.class);
    private final MerchService merch = mock(MerchService.class);
    private final VisualSearchService search = new VisualSearchService(vision, embedding, indexed, merch);
    private MockMultipartFile image;

    @BeforeEach void setup() throws Exception {
        var output = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", output);
        image = new MockMultipartFile("image", "image.png", "image/png", output.toByteArray());
        when(vision.describeImage(any(), anyString())).thenReturn("áo thun, màu kem, Build with AI");
        when(embedding.embed(anyString())).thenReturn(new float[]{1});
        when(merch.listPublished(anyString(), isNull(), any())).thenReturn(Page.empty());
    }

    @Test void readableProductNameOutranksGenericVectorsEvenWithoutItsOwnEmbedding() {
        var generic = product("Áo thun UIT");
        var exact = product("Áo sự kiện Build With AI");
        when(indexed.findNearest(any(), anyInt())).thenReturn(List.of(new MerchSimilarityEntry(generic.getId(), .98)));
        when(merch.getPublishedMerchByIds(List.of(generic.getId()))).thenReturn(List.of(generic));
        when(merch.listPublished(eq("Build with AI"), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        var result = search.search(image);
        assertThat(result.getResults()).extracting(r -> r.getMerch().getId()).containsExactly(exact.getId(), generic.getId());
        // Keyword matches must not pretend to have a measured cosine similarity.
        assertThat(result.getResults().getFirst().getSimilarity()).isZero();
        assertThat(result.getResults().get(1).getSimilarity()).isEqualTo(98);
        verify(merch, never()).listPublished(eq("màu kem"), any(), any());
    }

    @Test void overlappingVectorAndKeywordMatchesAreDeduplicatedAndKeepSimilarity() {
        var exact = product("Áo thun Build With AI");
        when(indexed.findNearest(any(), anyInt())).thenReturn(List.of(new MerchSimilarityEntry(exact.getId(), .81)));
        when(merch.getPublishedMerchByIds(any())).thenReturn(List.of(exact));
        when(merch.listPublished(anyString(), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        assertThat(search.search(image).getResults()).singleElement().satisfies(r -> assertThat(r.getSimilarity()).isEqualTo(81));
    }

    @Test void providerEmbeddingFailureStillFindsReadableNameAndUnknownTextIsIgnored() {
        var exact = product("Áo sự kiện Build With AI");
        when(embedding.embed(anyString())).thenThrow(new IllegalStateException("provider unavailable"));
        when(merch.listPublished(eq("Build with AI"), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        assertThat(search.search(image).getResults()).extracting(r -> r.getMerch().getId()).containsExactly(exact.getId());
        when(vision.describeImage(any(), anyString())).thenReturn("áo thun, trắng, không rõ");
        search.search(image);
        verify(merch, never()).listPublished(eq("không rõ"), any(), any());
    }

    @Test void legacyDescriptionUsesProductTypeAndOutputIsBounded() {
        when(vision.describeImage(any(), anyString())).thenReturn("Áo thun màu kem ngắn tay có in hình.");
        List<MerchResponse> products = java.util.stream.IntStream.range(0, 20).mapToObj(i -> product("Áo thun " + i)).toList();
        when(merch.listPublished(eq("áo thun"), isNull(), any())).thenReturn(new PageImpl<>(products));
        assertThat(search.search(image).getResults()).hasSize(8);
        verify(merch).listPublished(eq("áo thun"), isNull(), argThat(p -> p.getPageSize() == 24));
    }

    private MerchResponse product(String name) { return MerchResponse.builder().id(UUID.randomUUID()).name(name).build(); }
}
