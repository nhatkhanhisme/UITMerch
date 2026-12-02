package com.uitmerch.backend.wishlist.service;

import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.entity.MerchImage;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.repository.MerchImageRepository;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.wishlist.dto.WishlistItemResponse;
import com.uitmerch.backend.wishlist.dto.WishlistResponse;
import com.uitmerch.backend.wishlist.entity.Wishlist;
import com.uitmerch.backend.wishlist.entity.WishlistItem;
import com.uitmerch.backend.wishlist.repository.WishlistItemRepository;
import com.uitmerch.backend.wishlist.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class WishlistService {

    private final WishlistRepository wishlistRepository;
    private final WishlistItemRepository wishlistItemRepository;
    private final MerchItemRepository merchItemRepository;
    private final MerchImageRepository merchImageRepository;
    private final UserRepository userRepository;

    @Transactional
    public WishlistResponse getWishlist(UUID userId) {
        Wishlist wishlist = findOrCreate(userId);
        List<WishlistItem> items = wishlistItemRepository.findByWishlistId(wishlist.getId());

        // Batch-fetch all referenced merch items and their images in two queries. Only publicly visible merch is
        // returned: a line whose merch was unpublished or whose organization left ACTIVE stays stored but is not shown.
        List<UUID> merchIds = items.stream().map(WishlistItem::getMerchId).toList();
        Map<UUID, MerchItem> merchById = merchItemRepository.findPublicByIds(merchIds)
            .stream().collect(Collectors.toMap(MerchItem::getId, Function.identity()));
        Map<UUID, List<String>> imageMap = merchImageRepository
            .findByMerchIdInOrderByPosition(merchIds)
            .stream()
            .collect(Collectors.groupingBy(
                MerchImage::getMerchId,
                Collectors.mapping(MerchImage::getUrl, Collectors.toList())
            ));

        List<WishlistItemResponse> itemResponses = items.stream()
            .filter(item -> merchById.containsKey(item.getMerchId()))
            .map(item -> new WishlistItemResponse(
                item.getId(),
                MerchResponse.from(
                    merchById.get(item.getMerchId()),
                    null,
                    imageMap.getOrDefault(item.getMerchId(), List.of())
                ),
                item.getCreatedAt()
            ))
            .toList();

        return new WishlistResponse(wishlist.getId(), itemResponses);
    }

    @Transactional
    public WishlistResponse addItem(UUID userId, UUID merchId) {
        // Hidden merch (draft, archived, organization not ACTIVE) must be indistinguishable from a missing one.
        if (merchItemRepository.findPublicByIds(List.of(merchId)).isEmpty()) {
            throw new ResourceNotFoundException("Merch item", merchId.toString());
        }

        Wishlist wishlist = findOrCreate(userId);

        if (wishlistItemRepository.existsByWishlistIdAndMerchId(wishlist.getId(), merchId)) {
            throw new ConflictException("Merch item is already in your wishlist.");
        }

        wishlistItemRepository.save(WishlistItem.builder()
            .wishlistId(wishlist.getId())
            .merchId(merchId)
            .build());

        return getWishlist(userId);
    }

    @Transactional
    public void removeItem(UUID userId, UUID merchId) {
        Wishlist wishlist = findOrCreate(userId);
        if (!wishlistItemRepository.existsByWishlistIdAndMerchId(wishlist.getId(), merchId)) {
            throw new ResourceNotFoundException("Merch item is not in your wishlist.");
        }
        wishlistItemRepository.deleteByWishlistIdAndMerchId(wishlist.getId(), merchId);
    }

    private Wishlist findOrCreate(UUID userId) {
        userRepository.findLockedById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        return wishlistRepository.findByUserId(userId)
            .orElseGet(() -> wishlistRepository.save(
                Wishlist.builder().userId(userId).build()
            ));
    }
}
