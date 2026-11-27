package com.uitmerch.backend.ai.dto;

import java.util.List;

public record VisualSearchResponse(String aiDescription, List<MerchWithSimilarity> results) {}
