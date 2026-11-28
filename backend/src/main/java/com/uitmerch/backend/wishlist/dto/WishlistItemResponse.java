package com.uitmerch.backend.wishlist.dto;

import com.uitmerch.backend.merch.dto.MerchResponse;

import java.time.LocalDateTime;
import java.util.UUID;

public record WishlistItemResponse(UUID id, MerchResponse merch, LocalDateTime addedAt) {
}
