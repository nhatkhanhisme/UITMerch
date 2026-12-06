package com.uitmerch.backend.event.service;

import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.EventStatus;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.event.dto.CreateEventRequest;
import com.uitmerch.backend.following.service.PublicationService;
import com.uitmerch.backend.event.dto.EventResponse;
import com.uitmerch.backend.event.dto.UpdateEventRequest;
import com.uitmerch.backend.event.entity.Event;
import com.uitmerch.backend.event.entity.EventMerch;
import com.uitmerch.backend.event.repository.EventMerchRepository;
import com.uitmerch.backend.event.repository.EventRepository;
import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.entity.Category;
import com.uitmerch.backend.merch.entity.MerchImage;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.service.CategoryService;
import com.uitmerch.backend.merch.repository.MerchImageRepository;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import com.uitmerch.backend.organization.service.OrganizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;
    private final EventMerchRepository eventMerchRepository;
    private final MerchItemRepository merchItemRepository;
    private final MerchImageRepository merchImageRepository;
    private final CategoryService categoryService;
    private final OrgAccess access;
    private final OrganizationService organizationService;
    private final PublicationService publicationService;

    @Transactional
    public EventResponse createEvent(UUID ownerId, UUID orgId, CreateEventRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);

        validateDates(request.startsAt(), request.endsAt());

        EventStatus status = request.status() != null ? request.status() : EventStatus.DRAFT;
        if (status == EventStatus.ENDED || status == EventStatus.CANCELLED) {
            throw new ValidationException("Cannot create an event with status " + status + ".");
        }

        if (status == EventStatus.PUBLISHED && org.getStatus() != OrganizationStatus.ACTIVE) {
            throw new ValidationException("Organization must be ACTIVE to publish an event.");
        }
        Event event = Event.builder()
            .orgId(org.getId())
            .title(request.title())
            .description(request.description())
            .coverUrl(request.coverUrl())
            .startsAt(request.startsAt())
            .endsAt(request.endsAt())
            .status(status)
            .build();

        Event saved = eventRepository.save(event);
        publicationService.eventPublished(saved);
        return EventResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public Page<EventResponse> getOwnEvents(UUID ownerId, UUID orgId, Pageable pageable) {
        Organization org = access.requireMember(ownerId, orgId);
        return eventRepository.findByOrgId(org.getId(), pageable)
            .map(EventResponse::from);
    }

    @Transactional(readOnly = true)
    public EventResponse getOwnEvent(UUID ownerId, UUID orgId, UUID eventId) {
        Organization org = access.requireMember(ownerId, orgId);
        Event event = eventRepository.findByIdAndOrgId(eventId, org.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));
        List<MerchResponse> merch = fetchMerchForEvent(eventId);
        return EventResponse.from(event, merch);
    }

    @Transactional
    public EventResponse updateEvent(UUID ownerId, UUID orgId, UUID eventId, UpdateEventRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        Event event = eventRepository.findLockedById(eventId).filter(e -> e.getOrgId().equals(org.getId()))
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));

        if ((request.status() == EventStatus.PUBLISHED || event.getStatus() == EventStatus.PUBLISHED)
            && org.getStatus() != OrganizationStatus.ACTIVE
            && request.status() != EventStatus.DRAFT && request.status() != EventStatus.CANCELLED) {
            throw new ValidationException("Organization must be ACTIVE to publish an event.");
        }
        if (request.status() != null && !request.status().equals(event.getStatus())) {
            validateStatusTransition(event.getStatus(), request.status());
            event.setStatus(request.status());
        }
        if (request.title() != null && !request.title().isBlank()) {
            event.setTitle(request.title());
        }
        if (request.description() != null) {
            event.setDescription(request.description());
        }
        if (request.coverUrl() != null) {
            event.setCoverUrl(request.coverUrl());
        }
        if (request.startsAt() != null) {
            event.setStartsAt(request.startsAt());
        }
        if (request.endsAt() != null) {
            event.setEndsAt(request.endsAt());
        }

        validateDates(event.getStartsAt(), event.getEndsAt());

        Event saved = eventRepository.save(event);
        publicationService.eventPublished(saved);
        return EventResponse.from(saved);
    }

    @Transactional
    public void deleteEvent(UUID ownerId, UUID orgId, UUID eventId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        Event event = eventRepository.findByIdAndOrgId(eventId, org.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));
        eventRepository.delete(event); // event_merch rows cascade via FK
    }

    @Transactional
    public EventResponse attachMerch(UUID ownerId, UUID orgId, UUID eventId, UUID merchId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        Event event = eventRepository.findByIdAndOrgId(eventId, org.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));

        // BR13: merch must belong to the same org
        boolean merchBelongsToOrg = merchItemRepository.existsByIdAndOrgId(merchId, org.getId());
        if (!merchBelongsToOrg) {
            throw new ValidationException("Merch item does not belong to your organization.");
        }

        if (eventMerchRepository.existsByEventIdAndMerchId(eventId, merchId)) {
            throw new ConflictException("Merch item is already attached to this event.");
        }

        EventMerch eventMerch = EventMerch.builder()
            .eventId(eventId)
            .merchId(merchId)
            .build();
        eventMerchRepository.save(eventMerch);

        List<MerchResponse> merch = fetchMerchForEvent(eventId);
        return EventResponse.from(event, merch);
    }

    @Transactional
    public void detachMerch(UUID ownerId, UUID orgId, UUID eventId, UUID merchId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.CATALOG_WRITE);
        eventRepository.findByIdAndOrgId(eventId, org.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));

        if (!eventMerchRepository.existsByEventIdAndMerchId(eventId, merchId)) {
            throw new ResourceNotFoundException("Merch item is not attached to this event.");
        }

        eventMerchRepository.deleteByEventIdAndMerchId(eventId, merchId);
    }

    private static final Set<EventStatus> PUBLIC_STATUSES = Set.of(EventStatus.PUBLISHED, EventStatus.ENDED);

    @Transactional(readOnly = true)
    public Page<EventResponse> getPublicEvents(Pageable pageable) {
        return eventRepository.findByStatusIn(PUBLIC_STATUSES, pageable)
            .map(EventResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<EventResponse> getPublicEventsByOrg(UUID orgId, Pageable pageable) {
        return eventRepository.findByOrgIdAndStatusIn(orgId, PUBLIC_STATUSES, pageable)
            .map(EventResponse::from);
    }

    @Transactional(readOnly = true)
    public EventResponse getPublicEvent(UUID eventId) {
        Event event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResourceNotFoundException("Event", eventId.toString()));

        if (!PUBLIC_STATUSES.contains(event.getStatus())
            || organizationService.getOrganizationEntityById(event.getOrgId()).getStatus() != OrganizationStatus.ACTIVE) {
            throw new ResourceNotFoundException("Event", eventId.toString());
        }

        List<MerchResponse> merch = fetchMerchForEvent(eventId).stream()
            .filter(m -> m.status() == MerchItemStatus.PUBLISHED)
            .filter(m -> event.getOrgId().equals(m.orgId()))
            .toList();
        return EventResponse.from(event, merch);
    }

    // ------------------------------------------------------------------ //
    //  HELPERS
    // ------------------------------------------------------------------ //

    private List<MerchResponse> fetchMerchForEvent(UUID eventId) {
        List<UUID> merchIds = eventMerchRepository.findByEventId(eventId)
            .stream()
            .map(EventMerch::getMerchId)
            .toList();

        List<MerchItem> items = merchItemRepository.findAllById(merchIds);

        // Categories come from the cached DTO list (CategoryService.listAll), not a query per request.
        Set<UUID> neededIds = items.stream()
            .map(MerchItem::getCategoryId)
            .filter(id -> id != null)
            .collect(Collectors.toSet());

        Map<UUID, CategoryResponse> categoryMap = categoryService.listAll()
            .stream()
            .filter(c -> neededIds.contains(c.id()))
            .collect(Collectors.toMap(CategoryResponse::id, c -> c));

        Map<UUID, List<String>> imageMap = merchImageRepository.findByMerchIdInOrderByPosition(merchIds)
            .stream()
            .collect(Collectors.groupingBy(
                MerchImage::getMerchId,
                Collectors.mapping(MerchImage::getUrl, Collectors.toList())
            ));

        return items.stream()
            .map(item -> MerchResponse.from(item, categoryMap.get(item.getCategoryId()), imageMap.get(item.getId())))
            .toList();
    }

    private void validateStatusTransition(EventStatus current, EventStatus next) {
        boolean valid = switch (current) {
            case DRAFT      -> next == EventStatus.PUBLISHED || next == EventStatus.CANCELLED;
            case PUBLISHED  -> next == EventStatus.DRAFT || next == EventStatus.ENDED || next == EventStatus.CANCELLED;
            case ENDED, CANCELLED -> false;
        };

        if (!valid) {
            throw new ValidationException(
                "Cannot transition event from " + current + " to " + next + "."
            );
        }
    }

    private void validateDates(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (startsAt != null && endsAt != null && !startsAt.isBefore(endsAt)) {
            throw new ValidationException("startsAt must be before endsAt.");
        }
    }
}
