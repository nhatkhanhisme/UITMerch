package com.uitmerch.backend.ai.controller;

import com.uitmerch.backend.ai.dto.VisualSearchResponse;
import com.uitmerch.backend.ai.service.VisualSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.uitmerch.backend.common.exception.RateLimitException;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import java.time.Duration;

@RestController
@RequestMapping("/api/v1/public/merch")
@RequiredArgsConstructor
@Tag(name = "Public", description = "Browse published merchandise")
public class AiMerchSearchController {

    private final VisualSearchService visualSearchService;
    private final RateLimiterService rateLimiter;
    private final IpUtil ipUtil;

    @PostMapping(value = "/visual-search", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
        summary = "Visual merch search",
        description = "Upload an image containing a merch item; AI describes it and returns relevant results. " +
                      "Accepts JPEG, PNG, WebP up to 5 MB. No authentication required."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Search completed"),
        @ApiResponse(responseCode = "400", description = "Invalid file type, size, or AI error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<VisualSearchResponse>> visualSearch(
        @RequestPart("image") MultipartFile image, HttpServletRequest request
    ) {
        if (!rateLimiter.isAllowed("visual-search:ip:" + ipUtil.extractClientIp(request), 5, Duration.ofMinutes(1))
            || !rateLimiter.isAllowed("visual-search:global", 20, Duration.ofMinutes(1))) {
            throw new RateLimitException("Too many image searches. Please try again later.", 60);
        }
        VisualSearchResponse result = visualSearchService.search(image);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Tìm kiếm thành công.", result));
    }
}
