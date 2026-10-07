package com.uitmerch.backend.ai.service;

import com.uitmerch.backend.ai.dto.MerchWithSimilarity;
import com.uitmerch.backend.ai.dto.VisualSearchResponse;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.service.MerchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.Locale;
import java.text.Normalizer;

@Service
@Slf4j
@RequiredArgsConstructor
public class VisualSearchService {

    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final long MAX_SIZE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_RESULTS = 8;
    private static final int MAX_CANDIDATES = 24;

    private final VisionAiService visionAiService;
    private final EmbeddingService embeddingService;
    private final MerchEmbeddingService merchEmbeddingService;
    private final MerchService merchService;
    private final java.util.concurrent.Semaphore searches = new java.util.concurrent.Semaphore(2);

    public VisualSearchResponse search(MultipartFile file) {
        validateFile(file);
        if (!searches.tryAcquire()) {
            throw new com.uitmerch.backend.common.exception.RateLimitException("Image search is busy. Please try again later.", 1);
        }
        try {
            return searchValidated(file);
        } finally {
            searches.release();
        }
    }

    private VisualSearchResponse searchValidated(MultipartFile file) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new ValidationException("Không thể đọc file ảnh.");
        }

        com.uitmerch.backend.common.util.ImageContentValidator.validate(bytes, file.getContentType());
        String aiDescription = visionAiService.describeImage(bytes, file.getContentType());

        List<String> terms = searchTerms(aiDescription);
        Map<UUID, MerchWithSimilarity> candidates = new LinkedHashMap<>();
        for (MerchWithSimilarity result : vectorSearch(aiDescription)) {
            candidates.put(result.getMerch().getId(), result);
        }
        // Include readable names/logos even when a product has no embedding yet.
        for (String term : terms) {
            for (MerchResponse merch : merchService.listPublished(term, null,
                    PageRequest.of(0, MAX_CANDIDATES)).getContent()) {
                candidates.putIfAbsent(merch.getId(),
                    MerchWithSimilarity.builder().merch(merch).similarity(0).build());
            }
        }
        List<MerchWithSimilarity> results = candidates.values().stream()
            .sorted(Comparator.comparingInt((MerchWithSimilarity item) -> rankingScore(item, terms))
                .reversed().thenComparing(item -> item.getMerch().getId()))
            .limit(MAX_RESULTS).toList();

        return VisualSearchResponse.builder()
            .aiDescription(aiDescription)
            .results(results)
            .build();
    }

    private List<MerchWithSimilarity> vectorSearch(String description) {
        try {
            float[] queryVec = embeddingService.embed(description);
            List<MerchSimilarityEntry> entries = merchEmbeddingService.findNearest(queryVec, MAX_CANDIDATES);
            if (entries.isEmpty()) return List.of();

            List<UUID> ids = entries.stream().map(MerchSimilarityEntry::id).toList();
            List<MerchResponse> merch = merchService.getPublishedMerchByIds(ids);

            Map<UUID, Integer> simMap = entries.stream().collect(Collectors.toMap(
                MerchSimilarityEntry::id,
                e -> (int) Math.round(e.similarity() * 100)
            ));

            return merch.stream()
                .map(m -> MerchWithSimilarity.builder()
                    .merch(m)
                    .similarity(simMap.getOrDefault(m.getId(), 0))
                    .build())
                .toList();
        } catch (Exception e) {
            log.warn("Visual search vector lookup unavailable; using keyword candidates ({})", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private List<String> searchTerms(String description) {
        String[] parts = description.split(",", 4);
        java.util.ArrayList<String> terms = new java.util.ArrayList<>();
        String type = cleanTerm(parts[0]);
        // Older providers may return a sentence rather than the requested comma format.
        if (parts.length == 1) {
            for (String prefix : List.of("áo thun", "áo", "túi vải", "túi canvas", "túi", "móc khóa", "sổ tay", "bình", "nón", "sticker")) {
                if (normalize(type).startsWith(normalize(prefix) + " ")) { type = prefix; break; }
            }
        }
        if (!type.isBlank()) terms.add(type);
        // The second part is color: avoid broad color-only catalog matches.
        if (parts.length >= 3) {
            String identifier = cleanTerm(parts[2]);
            if (identifier.length() >= 3 && !Set.of("khong ro", "khong co", "none", "unknown", "n a")
                    .contains(normalize(identifier)) && !terms.contains(identifier)) terms.add(identifier);
        }
        return terms;
    }

    private static String cleanTerm(String term) {
        String cleaned = term.replaceAll("[\"“”']", "").replaceAll("[%_]", " ").trim();
        return cleaned.length() > 80 ? cleaned.substring(0, 80).trim() : cleaned;
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replace('đ', 'd')
            .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private int rankingScore(MerchWithSimilarity item, List<String> terms) {
        String name = " " + normalize(item.getMerch().getName()) + " ";
        int score = item.getSimilarity();
        for (int i = 0; i < terms.size(); i++) {
            if (name.contains(" " + normalize(terms.get(i)) + " ")) score += i == 0 ? 8 : 200;
        }
        return score;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ValidationException("Vui lòng chọn một ảnh.");
        }
        if (!ALLOWED_TYPES.contains(file.getContentType())) {
            throw new ValidationException("Chỉ chấp nhận ảnh JPEG, PNG hoặc WebP.");
        }
        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new ValidationException("Ảnh không được vượt quá 5 MB.");
        }
    }
}
