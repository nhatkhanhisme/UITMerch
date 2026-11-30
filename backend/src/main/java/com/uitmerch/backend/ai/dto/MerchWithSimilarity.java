package com.uitmerch.backend.ai.dto;

import com.uitmerch.backend.merch.dto.MerchResponse;

public record MerchWithSimilarity(MerchResponse merch, int similarity) {}
