package com.uitmerch.backend.event.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.PaginationMeta;
import com.uitmerch.backend.event.dto.AttachMerchRequest;
import com.uitmerch.backend.event.dto.CreateEventRequest;
import com.uitmerch.backend.event.dto.EventResponse;
import com.uitmerch.backend.event.dto.UpdateEventRequest;
import com.uitmerch.backend.event.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/organizations/{orgId}/events")
@RequiredArgsConstructor
@Tag(name = "Organizer", description = "Manage own organization events")
@SecurityRequirement(name = "bearerAuth")
public class EventController {

    private final EventService eventService;

    @PostMapping
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Create an event")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Event created"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
        @ApiResponse(responseCode = "404", description = "Organization not found for this user"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<EventResponse>> createEvent(
        @PathVariable UUID orgId,
        @Valid @RequestBody CreateEventRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        EventResponse response = eventService.createEvent(UUID.fromString(userId), orgId, request);
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(com.uitmerch.backend.common.model.ApiResponse.success("Event created.", response));
    }

    @GetMapping
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "List own events")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Events retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<EventResponse>>> getOwnEvents(
        @PathVariable UUID orgId,
        @ParameterObject @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<EventResponse> page = eventService.getOwnEvents(UUID.fromString(userId), orgId, pageable);
        return ResponseEntity.ok(
            com.uitmerch.backend.common.model.ApiResponse.success("Events retrieved.", page.getContent(), PaginationMeta.from(page))
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Get own event by ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Event retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or event belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Event not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<EventResponse>> getOwnEvent(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        EventResponse response = eventService.getOwnEvent(UUID.fromString(userId), orgId, id);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Event retrieved.", response));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Update an event")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Event updated"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or event belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Event not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<EventResponse>> updateEvent(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @Valid @RequestBody UpdateEventRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        EventResponse response = eventService.updateEvent(UUID.fromString(userId), orgId, id, request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Event updated.", response));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Delete an event")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Event deleted"),
        @ApiResponse(responseCode = "401", description = "Unauthorized"),
        @ApiResponse(responseCode = "403", description = "Forbidden"),
        @ApiResponse(responseCode = "404", description = "Event not found")
    })
    public ResponseEntity<Void> deleteEvent(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        eventService.deleteEvent(UUID.fromString(userId), orgId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/merch")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Attach a merch item to an event")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Merch attached to event"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or resource belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Event or merch item not found"),
        @ApiResponse(responseCode = "409", description = "Merch already attached to this event"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<EventResponse>> attachMerch(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @Valid @RequestBody AttachMerchRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        EventResponse response = eventService.attachMerch(UUID.fromString(userId), orgId, id, request.merchId());
        return ResponseEntity.status(HttpStatus.CREATED).body(com.uitmerch.backend.common.model.ApiResponse.success("Merch attached to event.", response));
    }

    @DeleteMapping("/{id}/merch/{merchId}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Detach a merch item from an event")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Merch detached from event"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or resource belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Event or merch item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<Void> detachMerch(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @PathVariable UUID merchId,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        eventService.detachMerch(UUID.fromString(userId), orgId, id, merchId);
        return ResponseEntity.noContent().build();
    }
}
