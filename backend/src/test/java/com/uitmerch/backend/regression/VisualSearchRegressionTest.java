package com.uitmerch.backend.regression;

import com.uitmerch.backend.ai.service.*;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.service.MerchService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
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
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
        image = new MockMultipartFile("image", "image.png", "image/png", output.toByteArray());
        when(vision.describeImage(any(), anyString())).thenReturn("áo thun, màu kem, Build with AI");
        when(embedding.embed(anyString())).thenReturn(new float[]{1});
        when(merch.listPublished(anyString(), isNull(), any())).thenReturn(Page.empty());
    }

    @Test void readableProductNameOutranksGenericVectorsEvenWithoutItsOwnEmbedding() {
        var generic = product("Áo thun UIT");
        var exact = product("Áo sự kiện Build With AI");
        when(indexed.findNearest(any(), anyInt())).thenReturn(List.of(new MerchSimilarityEntry(generic.id(), .98)));
        when(merch.getPublishedMerchByIds(List.of(generic.id()))).thenReturn(List.of(generic));
        when(merch.listPublished(eq("Build with AI"), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        var result = search.search(image);
        assertThat(result.results()).extracting(r -> r.merch().id()).containsExactly(exact.id(), generic.id());
        // Keyword matches must not pretend to have a measured cosine similarity.
        assertThat(result.results().getFirst().similarity()).isZero();
        assertThat(result.results().get(1).similarity()).isEqualTo(98);
        verify(merch, never()).listPublished(eq("màu kem"), any(), any());
    }

    @Test void overlappingVectorAndKeywordMatchesAreDeduplicatedAndKeepSimilarity() {
        var exact = product("Áo thun Build With AI");
        when(indexed.findNearest(any(), anyInt())).thenReturn(List.of(new MerchSimilarityEntry(exact.id(), .81)));
        when(merch.getPublishedMerchByIds(any())).thenReturn(List.of(exact));
        when(merch.listPublished(anyString(), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        assertThat(search.search(image).results()).singleElement().satisfies(r -> assertThat(r.similarity()).isEqualTo(81));
    }

    @Test void providerEmbeddingFailureStillFindsReadableNameAndUnknownTextIsIgnored() {
        var exact = product("Áo sự kiện Build With AI");
        when(embedding.embed(anyString())).thenThrow(new IllegalStateException("provider unavailable"));
        when(merch.listPublished(eq("Build with AI"), isNull(), any())).thenReturn(new PageImpl<>(List.of(exact)));
        assertThat(search.search(image).results()).extracting(r -> r.merch().id()).containsExactly(exact.id());
        when(vision.describeImage(any(), anyString())).thenReturn("áo thun, trắng, không rõ");
        search.search(image);
        verify(merch, never()).listPublished(eq("không rõ"), any(), any());
    }

    @Test void legacyDescriptionUsesProductTypeAndOutputIsBounded() {
        when(vision.describeImage(any(), anyString())).thenReturn("Áo thun màu kem ngắn tay có in hình.");
        List<MerchResponse> products = IntStream.range(0, 20).mapToObj(i -> product("Áo thun " + i)).toList();
        when(merch.listPublished(eq("áo thun"), isNull(), any())).thenReturn(new PageImpl<>(products));
        assertThat(search.search(image).results()).hasSize(8);
        verify(merch).listPublished(eq("áo thun"), isNull(), argThat(p -> p.getPageSize() == 24));
    }

    private MerchResponse product(String name) { return new MerchResponse(UUID.randomUUID(), null, name, null, null, 0, null, null, null, null, null, null, null); }
}
