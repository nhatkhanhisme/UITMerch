package com.uitmerch.backend.merch.service;

import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import org.springframework.beans.factory.annotation.Value;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.merch.dto.CreateMerchRequest;
import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.dto.UpdateMerchRequest;
import com.uitmerch.backend.merch.entity.Category;
import com.uitmerch.backend.merch.entity.MerchImage;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.repository.CategoryRepository;
import com.uitmerch.backend.merch.repository.MerchImageRepository;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.ai.service.MerchEmbeddingService;
import com.uitmerch.backend.following.service.PublicationService;
import com.uitmerch.backend.order.repository.OrderItemRepository;
import com.uitmerch.backend.restock.service.RestockService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

@Service
@RequiredArgsConstructor
public class MerchService {

    private final MerchItemRepository merchItemRepository;
    private final MerchImageRepository merchImageRepository;
    private final CategoryRepository categoryRepository;
    private final CategoryService categoryService;
    private final OrgAccess access;
    private final OrderItemRepository orderItemRepository;
    private final MerchEmbeddingService merchEmbeddingService;
    private final RestockService restockService;
    private final PublicationService publicationService;
    private final OrganizationRepository organizationRepository;

    @Value("${app.merch.max-drafts-pending:20}")
    private int maxDraftsPending;

    // ------------------------------------------------------------------ //
    //  ORGANIZER
    // ------------------------------------------------------------------ //

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public MerchResponse createMerch(UUID ownerId, UUID orgId, CreateMerchRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        if (!org.getStatus().allowsDraftCatalog()) {
            throw new ValidationException("Your organization cannot create merch while it is " + org.getStatus() + ".");
        }
        if (org.getStatus() == OrganizationStatus.PENDING) {
            requireRoomForPendingDraft(org.getId());
        }

        Category category = resolveCategory(request.categorySlug());

        MerchItem item = MerchItem.builder()
            .orgId(org.getId())
            .name(request.name())
            .description(request.description())
            .price(request.price())
            .stock(request.stock())
            .categoryId(category != null ? category.getId() : null)
            .build();

        MerchItem saved = merchItemRepository.save(item);
        List<String> images = saveImages(saved.getId(), request.imageUrls());
        publicationService.merchPublished(saved);
        if (shouldEmbed(org, saved)) {
            merchEmbeddingService.storeAsync(saved.getId(), embeddingText(saved));
        }
        return MerchResponse.from(saved, category, images);
    }

    /**
     * Embeddings feed the visual search, which lists PUBLISHED merch of ACTIVE organizations only. A draft of an
     * organization that is not ACTIVE (PENDING drafts, P3) cannot be found yet, so it is not embedded; it is embedded
     * when its owner publishes it, which needs ACTIVE. A PUBLISHED item is always embedded on edit, so a SUSPENDED
     * organization that edits a product does not leave a stale vector behind for the day it is reactivated.
     */
    private static boolean shouldEmbed(Organization org, MerchItem item) {
        return org.getStatus() == OrganizationStatus.ACTIVE || item.getStatus() == MerchItemStatus.PUBLISHED;
    }

    /**
     * A PENDING organization may hold at most {@code app.merch.max-drafts-pending} DRAFT items. The organization row is
     * locked so two parallel creates cannot both pass the count, and the status is read again under that lock.
     */
    private void requireRoomForPendingDraft(UUID orgId) {
        Organization locked = organizationRepository.findLockedById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
        if (!locked.getStatus().allowsDraftCatalog()) {
            throw new ValidationException("Your organization cannot create merch while it is " + locked.getStatus() + ".");
        }
        if (locked.getStatus() == OrganizationStatus.PENDING
                && merchItemRepository.countByOrgIdAndStatus(orgId, MerchItemStatus.DRAFT) >= maxDraftsPending) {
            throw new ConflictException("An organization awaiting review may have at most " + maxDraftsPending
                + " draft merch items. Archive one or wait for approval.");
        }
    }

    @Transactional(readOnly = true)
    public Page<MerchResponse> getOwnMerch(UUID ownerId, UUID orgId, Pageable pageable) {
        Organization org = access.requireMember(ownerId, orgId);
        Map<UUID, CategoryResponse> categoryMap = buildCategoryMap();
        Page<MerchItem> page = merchItemRepository.findByOrgId(org.getId(), pageable);
        Map<UUID, List<String>> imageMap = buildImageMap(page.getContent());
        return page.map(item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId())));
    }

    @Transactional(readOnly = true)
    public MerchResponse getOwnMerchItem(UUID ownerId, UUID orgId, UUID merchId) {
        Organization org = access.requireMember(ownerId, orgId);
        MerchItem item = findOwnItemOrThrow(org.getId(), merchId);
        Category category = item.getCategoryId() != null ? categoryRepository.findById(item.getCategoryId()).orElse(null) : null;
        List<String> images = loadImages(item.getId());
        return MerchResponse.from(item, category, images);
    }

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public MerchResponse updateMerch(UUID ownerId, UUID orgId, UUID merchId, UpdateMerchRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        MerchItem item = merchItemRepository.findLockedById(merchId)
            .filter(m -> m.getOrgId().equals(org.getId()))
            .orElseThrow(() -> new ResourceNotFoundException("Merch item", merchId.toString()));
        boolean draftsAllowed = org.getStatus().allowsDraftCatalog();
        if (!draftsAllowed && (item.getStatus() == MerchItemStatus.DRAFT || request.status() == MerchItemStatus.DRAFT)) {
            throw new ValidationException("Your organization cannot edit draft merch while it is " + org.getStatus() + ".");
        }
        int previousStock = item.getStock();

        if (request.name() != null && !request.name().isBlank()) {
            item.setName(request.name());
        }
        if (request.description() != null) {
            item.setDescription(request.description());
        }
        if (request.price() != null) {
            item.setPrice(request.price());
        }
        if (request.stock() != null) {
            item.setStock(request.stock());
        }
        if (request.status() != null) {
            if (request.status() == MerchItemStatus.PUBLISHED && org.getStatus() != OrganizationStatus.ACTIVE) {
                throw new ValidationException("Your organization must be ACTIVE to publish merch.");
            }
            item.setStatus(request.status());
        }

        Category category = null;
        if (request.categorySlug() != null) {
            category = resolveCategory(request.categorySlug());
            item.setCategoryId(category != null ? category.getId() : null);
        } else if (item.getCategoryId() != null) {
            category = categoryRepository.findById(item.getCategoryId()).orElse(null);
        }

        MerchItem saved = merchItemRepository.save(item);
        restockService.stockIncreased(saved, previousStock);
        publicationService.merchPublished(saved);
        if (shouldEmbed(org, saved)) {
            merchEmbeddingService.storeAsync(saved.getId(), embeddingText(saved));
        }

        List<String> images;
        if (request.imageUrls() != null) {
            // null → keep existing; non-null (even empty) → replace all
            merchImageRepository.deleteByMerchId(saved.getId());
            images = saveImages(saved.getId(), request.imageUrls());
        } else {
            images = loadImages(saved.getId());
        }

        return MerchResponse.from(saved, category, images);
    }

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public void deleteMerch(UUID ownerId, UUID orgId, UUID merchId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        MerchItem item = merchItemRepository.findLockedById(merchId)
            .filter(m -> m.getOrgId().equals(org.getId()))
            .orElseThrow(() -> new ResourceNotFoundException("Merch item", merchId.toString()));
        item.setStatus(MerchItemStatus.ARCHIVED);
        merchItemRepository.save(item);
    }

    // ------------------------------------------------------------------ //
    //  PUBLIC
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public Page<MerchResponse> listPublished(String keyword, String categorySlug, Pageable pageable) {
        Map<UUID, CategoryResponse> categoryMap = buildCategoryMap();
        Page<MerchItem> page;

        if (categorySlug != null && !categorySlug.isBlank()) {
            Category category = categoryRepository.findBySlug(categorySlug.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Category", categorySlug));
            UUID catId = category.getId();

            page = (keyword != null && !keyword.isBlank())
                ? merchItemRepository.findByStatusAndCategoryIdAndNameContainingIgnoreCase(MerchItemStatus.PUBLISHED, catId, keyword.trim(), pageable)
                : merchItemRepository.findByStatusAndCategoryId(MerchItemStatus.PUBLISHED, catId, pageable);
        } else if (keyword != null && !keyword.isBlank()) {
            page = merchItemRepository.findByStatusAndNameContainingIgnoreCase(MerchItemStatus.PUBLISHED, keyword.trim(), pageable);
        } else {
            page = merchItemRepository.findByStatus(MerchItemStatus.PUBLISHED, pageable);
        }

        Map<UUID, List<String>> imageMap = buildImageMap(page.getContent());
        return page.map(item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId())));
    }

    @Transactional(readOnly = true)
    public MerchResponse getPublishedMerch(UUID merchId) {
        MerchItem item = merchItemRepository.findPublicByIds(List.of(merchId)).stream().findFirst()
            .filter(m -> m.getStatus() == MerchItemStatus.PUBLISHED)
            .orElseThrow(() -> new ResourceNotFoundException("Merch item", merchId.toString()));
        Category category = item.getCategoryId() != null ? categoryRepository.findById(item.getCategoryId()).orElse(null) : null;
        List<String> images = loadImages(item.getId());
        return MerchResponse.from(item, category, images);
    }

    @Cacheable(value = "popular-merch", key = "'top10'")
    @Transactional(readOnly = true)
    public List<MerchResponse> getPopularMerch() {
        // Cap candidates at 500 most-recent items to avoid a full-table scan
        Pageable candidates = PageRequest.of(0, 500, Sort.sort(MerchItem.class).by(MerchItem::getCreatedAt).descending());
        List<MerchItem> published = merchItemRepository.findAllByStatus(MerchItemStatus.PUBLISHED, candidates).getContent();
        if (published.isEmpty()) return List.of();

        List<UUID> ids = published.stream().map(MerchItem::getId).toList();
        LocalDateTime thirtyDaysAgo = LocalDateTime.now().minusDays(30);

        Map<UUID, Long> allTimeOrders = toOrderCountMap(orderItemRepository.sumQuantityByMerchIds(ids));
        Map<UUID, Long> recentOrders  = toOrderCountMap(orderItemRepository.sumQuantityByMerchIdsSince(ids, thirtyDaysAgo));

        LocalDateTime now = LocalDateTime.now();
        List<MerchItem> top = published.stream()
            .sorted(Comparator.comparingDouble(item -> -popularityScore(item, allTimeOrders, recentOrders, now)))
            .limit(10)
            .toList();
        Map<UUID, CategoryResponse> categoryMap = buildCategoryMap();
        Map<UUID, List<String>> imageMap = buildImageMap(top);
        return top.stream()
            .map(item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId())))
            .toList();
    }

    @Transactional(readOnly = true)
    public Page<MerchResponse> listByOrganization(UUID orgId, Pageable pageable) {
        Map<UUID, CategoryResponse> categoryMap = buildCategoryMap();
        Page<MerchItem> page = merchItemRepository.findByOrgIdAndStatus(orgId, MerchItemStatus.PUBLISHED, pageable);
        Map<UUID, List<String>> imageMap = buildImageMap(page.getContent());
        return page.map(item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId())));
    }

    // ------------------------------------------------------------------ //
    //  AI VISUAL SEARCH
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public List<MerchResponse> getPublishedMerchByIds(List<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        List<MerchItem> items = merchItemRepository.findPublicByIds(ids).stream()
            .filter(m -> m.getStatus() == MerchItemStatus.PUBLISHED)
            .toList();
        Map<UUID, CategoryResponse> categoryMap = buildCategoryMap();
        Map<UUID, List<String>> imageMap = buildImageMap(items);
        Map<UUID, MerchResponse> responseMap = items.stream().collect(Collectors.toMap(
            MerchItem::getId,
            item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId()))
        ));
        // Preserve ranking order from the vector search
        return ids.stream().map(responseMap::get).filter(Objects::nonNull).toList();
    }

    // ------------------------------------------------------------------ //
    //  PRIVATE HELPERS
    // ------------------------------------------------------------------ //

    private List<String> saveImages(UUID merchId, List<String> urls) {
        if (urls == null || urls.isEmpty()) return List.of();
        List<MerchImage> toSave = new ArrayList<>();
        for (int i = 0; i < urls.size(); i++) {
            toSave.add(MerchImage.builder().merchId(merchId).url(urls.get(i)).position(i).build());
        }
        merchImageRepository.saveAll(toSave);
        return urls;
    }

    private List<String> loadImages(UUID merchId) {
        return merchImageRepository.findByMerchIdOrderByPosition(merchId)
            .stream().map(MerchImage::getUrl).toList();
    }

    private Map<UUID, List<String>> buildImageMap(List<MerchItem> items) {
        if (items.isEmpty()) return Map.of();
        List<UUID> ids = items.stream().map(MerchItem::getId).toList();
        return merchImageRepository.findByMerchIdInOrderByPosition(ids)
            .stream()
            .collect(Collectors.groupingBy(
                MerchImage::getMerchId,
                Collectors.mapping(MerchImage::getUrl, Collectors.toList())
            ));
    }

    private MerchItem findOwnItemOrThrow(UUID orgId, UUID merchId) {
        return merchItemRepository.findByIdAndOrgId(merchId, orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Merch item", merchId.toString()));
    }

    private Category resolveCategory(String slug) {
        if (slug == null || slug.isBlank()) return null;
        return categoryRepository.findBySlug(slug.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Category", slug));
    }

    /** Categories by id, from the cached DTO list (never a cached JPA entity). */
    private Map<UUID, CategoryResponse> buildCategoryMap() {
        return CategoryService.byId(categoryService.listAll());
    }

    private static double popularityScore(MerchItem item, Map<UUID, Long> allTime, Map<UUID, Long> recent, LocalDateTime now) {
        double allTimeCount = allTime.getOrDefault(item.getId(), 0L);
        double recentCount  = recent.getOrDefault(item.getId(), 0L);
        long   daysOld      = ChronoUnit.DAYS.between(item.getCreatedAt(), now);
        double newItemBonus = Math.max(0.0, 30.0 - daysOld) * 0.5;
        return allTimeCount + (recentCount * 2.0) + newItemBonus;
    }

    private static Map<UUID, Long> toOrderCountMap(List<Object[]> rows) {
        return rows.stream().collect(Collectors.toMap(
            row -> (UUID) row[0],
            row -> ((Number) row[1]).longValue()
        ));
    }

    private static String embeddingText(MerchItem item) {
        return item.getName() + (item.getDescription() != null ? " " + item.getDescription() : "");
    }
}
