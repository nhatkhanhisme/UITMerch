package com.uitmerch.backend.order.service;

import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.campaign.service.CampaignOrderPolicy;
import com.uitmerch.backend.cart.entity.Cart;
import com.uitmerch.backend.merch.service.InventoryService;
import com.uitmerch.backend.cart.entity.CartItem;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.email.EmailService;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.notification.service.NotificationService;
import com.uitmerch.backend.notification.service.SseEmitterManager;
import com.uitmerch.backend.order.dto.*;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.entity.OrderItem;
import com.uitmerch.backend.order.entity.PickupSchedule;
import com.uitmerch.backend.order.repository.OrderItemRepository;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.order.history.OrderHistoryService;
import com.uitmerch.backend.order.repository.PickupScheduleRepository;
import com.uitmerch.backend.order.security.CheckoutSecurityService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.repository.OrganizationMemberRepository;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import com.uitmerch.backend.organization.service.OrganizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {
    private final CheckoutSecurityService checkoutSecurity;
    private final InventoryService inventoryService;
    private final OrderHistoryService historyService;

    private final CampaignOrderPolicy campaignPolicy;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final MerchItemRepository merchItemRepository;
    private final OrgAccess access;
    private final OrganizationMemberRepository organizationMembers;
    private final OrganizationService organizationService;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final SseEmitterManager sseEmitterManager;
    private final PickupScheduleRepository pickupScheduleRepository;

    private static final String EVENT_NEW_ORDER          = "NEW_ORDER";
    private static final String EVENT_ORDER_CANCELLED    = "ORDER_CANCELLED";
    private static final String EVENT_STATUS_CHANGED     = "ORDER_STATUS_CHANGED";

    // ------------------------------------------------------------------ //
    //  CART CHECKOUT
    // ------------------------------------------------------------------ //

    @Transactional
    public List<OrderResponse> createOrdersFromCart(UUID userId, Cart cart, List<CartItem> cartItems, String note,
            String shippingName, String shippingPhone, String shippingAddress) {
        if (cartItems == null || cartItems.isEmpty()) throw new ValidationException("Order must contain items.");
        cartItems.forEach(item -> requirePositiveQuantity(item.getQuantity()));
        Map<UUID,Integer> quantities = new HashMap<>();
        cartItems.forEach(item -> quantities.merge(item.getMerchId(), item.getQuantity(), this::sumQuantity));
        checkoutSecurity.quantities(quantities);
        var checkout=checkoutSecurity.begin(userId,null,null,UUID.randomUUID(),"cart-internal",quantities);
        checkoutSecurity.availableProducts(quantities.keySet());
        List<UUID> merchIds = cartItems.stream().map(CartItem::getMerchId).toList();
        Map<UUID, MerchItem> merchMap = merchItemRepository.findAllLockedByIds(merchIds)
            .stream().collect(Collectors.toMap(MerchItem::getId, m -> m));

        for (CartItem cartItem : cartItems) {
            MerchItem merch = merchMap.get(cartItem.getMerchId());
            if (merch == null || merch.getStatus() != MerchItemStatus.PUBLISHED) {
                String name = merch != null ? merch.getName() : cartItem.getMerchId().toString();
                throw new ValidationException("Item is no longer available: " + name);
            }
            campaignPolicy.validateMerch(merch.getId(), null);
            if (merch.getStock() < cartItem.getQuantity()) {
                throw new ValidationException(
                    "Insufficient stock for \"" + merch.getName() + "\". Available: " + merch.getStock()
                );
            }
        }

        Map<UUID, List<CartItem>> byOrg = cartItems.stream()
            .collect(Collectors.groupingBy(ci -> merchMap.get(ci.getMerchId()).getOrgId()));

        List<OrderResponse> results = new ArrayList<>();

        for (Map.Entry<UUID, List<CartItem>> entry : byOrg.entrySet()) {
            UUID orgId = entry.getKey();
            List<CartItem> orgItems = entry.getValue();

            List<OrderItem> orderItems = new ArrayList<>();
            BigDecimal total = BigDecimal.ZERO;

            for (CartItem cartItem : orgItems) {
                MerchItem merch = merchMap.get(cartItem.getMerchId());
                BigDecimal subtotal = merch.getPrice().multiply(BigDecimal.valueOf(cartItem.getQuantity()));
                total = total.add(subtotal);

                orderItems.add(OrderItem.builder()
                    .merchId(merch.getId())
                    .merchName(merch.getName())
                    .unitPrice(merch.getPrice())
                    .quantity(cartItem.getQuantity())
                    .subtotal(subtotal)
                    .build());

                if (merchItemRepository.deductStock(merch.getId(), cartItem.getQuantity()) == 0) {
                    throw new ValidationException(
                        "\"" + merch.getName() + "\" just sold out — please update your cart."
                    );
                }
            }

            Order order = Order.builder()
                .userId(userId)
                .orgId(orgId)
                .totalAmount(total)
                .note(note)
                .guestName(shippingName)
                .guestPhone(shippingPhone)
                .build();
            checkoutSecurity.attach(order,checkout,false);
            order = orderRepository.save(order);

            final UUID orderId = order.getId();
            orderItems.forEach(item -> item.setOrderId(orderId));
            List<OrderItem> savedItems = orderItemRepository.saveAll(orderItems);

            notifyOrganizer(orgId, order, EVENT_NEW_ORDER);
            notifyCustomerOrderPlaced(order);
            results.add(OrderResponse.from(order, savedItems));
        }

        checkoutSecurity.finish(checkout,results);
        return results;
    }

    // ------------------------------------------------------------------ //
    //  INSTANT ORDER (authenticated customer)
    // ------------------------------------------------------------------ //

    @Transactional
    public OrderResponse createInstantOrder(UUID userId, InstantOrderRequest request) {
        return createSingleOrder(userId, request, null);
    }

    @Transactional
    public OrderResponse createCampaignOrder(UUID userId, InstantOrderRequest request, UUID campaignId) {
        return createSingleOrder(userId, request, campaignId);
    }

    private OrderResponse createSingleOrder(UUID userId, InstantOrderRequest request, UUID campaignId) {
        requirePositiveQuantity(request.quantity());
        checkoutSecurity.quantities(Map.of(request.merchId(), request.quantity()));
        var checkout = checkoutSecurity.begin(userId, null, null, request.requestId(),
            campaignId == null ? "instant" : "campaign:" + campaignId, request);
        if (checkout.replay() != null) return checkout.replay().getFirst();
        checkoutSecurity.availableProducts(Set.of(request.merchId()));
        MerchItem merch = merchItemRepository.findLockedById(request.merchId())
            .orElseThrow(() -> new ResourceNotFoundException("Merch item", request.merchId().toString()));

        if (merch.getStatus() != MerchItemStatus.PUBLISHED) {
            throw new ValidationException("This item is not available for purchase.");
        }
        campaignPolicy.validateMerch(merch.getId(), campaignId);
        if (merch.getStock() < request.quantity()) {
            throw new ValidationException(
                "Insufficient stock for \"" + merch.getName() + "\". Available: " + merch.getStock()
            );
        }

        BigDecimal unitPrice = campaignId == null ? merch.getPrice() : campaignPolicy.price(campaignId, merch.getId());
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(request.quantity()));

        if (merchItemRepository.deductStock(merch.getId(), request.quantity()) == 0) {
            throw new ValidationException(
                "\"" + merch.getName() + "\" just sold out — please try again."
            );
        }

        Order order = Order.builder()
            .userId(userId)
            .orgId(merch.getOrgId())
            .totalAmount(subtotal)
            .note(request.note())
            .build();
        checkoutSecurity.attach(order, checkout, campaignId != null);
        order = orderRepository.save(order);

        OrderItem orderItem = OrderItem.builder()
            .orderId(order.getId())
            .merchId(merch.getId())
            .merchName(merch.getName())
            .unitPrice(unitPrice)
            .quantity(request.quantity())
            .subtotal(subtotal)
            .build();
        orderItem = orderItemRepository.save(orderItem);

        notifyOrganizer(merch.getOrgId(), order, EVENT_NEW_ORDER);
        notifyCustomerOrderPlaced(order);
        var result = OrderResponse.from(order, List.of(orderItem));
        checkoutSecurity.finish(checkout, List.of(result));
        return result;
    }

    // ------------------------------------------------------------------ //
    //  GUEST ORDER
    // ------------------------------------------------------------------ //

    @Transactional
    public List<OrderResponse> createGuestOrder(GuestOrderRequest request) {
        return createPublicOrder(null, request);
    }

    @Transactional
    public List<OrderResponse> createPublicOrder(UUID userId, GuestOrderRequest request) {
        List<GuestOrderItemRequest> items = request.items();
        if (items == null || items.isEmpty() || items.size() > 100 || items.stream().anyMatch(Objects::isNull)) {
            throw new ValidationException("Order must contain between 1 and 100 valid items.");
        }
        items.forEach(item -> requirePositiveQuantity(item.quantity()));
        Map<UUID,Integer> quantities = new TreeMap<>();
        items.forEach(item -> quantities.merge(item.merchId(), item.quantity(), this::sumQuantity));
        checkoutSecurity.quantities(quantities);
        var payload = new LinkedHashMap<String,Object>();
        payload.put("items",quantities);payload.put("name",request.guestName());payload.put("phone",request.guestPhone());
        payload.put("email",request.guestEmail());payload.put("note",request.note());
        var checkout = checkoutSecurity.begin(userId, request.guestEmail(), request.guestCheckoutToken(),
            request.requestId(), "public", payload);
        if (checkout.replay() != null) return checkout.replay();
        checkoutSecurity.availableProducts(quantities.keySet());
        List<UUID> merchIds = items.stream().map(GuestOrderItemRequest::merchId).toList();
        Map<UUID, MerchItem> merchMap = merchItemRepository.findAllLockedByIds(merchIds)
            .stream().collect(Collectors.toMap(MerchItem::getId, m -> m));

        for (GuestOrderItemRequest item : items) {
            MerchItem merch = merchMap.get(item.merchId());
            if (merch == null || merch.getStatus() != MerchItemStatus.PUBLISHED) {
                String name = merch != null ? merch.getName() : item.merchId().toString();
                throw new ValidationException("Item is no longer available: " + name);
            }
            campaignPolicy.validateMerch(merch.getId(), null);
            if (merch.getStock() < item.quantity()) {
                throw new ValidationException(
                    "Insufficient stock for \"" + merch.getName() + "\". Available: " + merch.getStock()
                );
            }
        }

        Map<UUID, List<GuestOrderItemRequest>> byOrg = items.stream()
            .collect(Collectors.groupingBy(i -> merchMap.get(i.merchId()).getOrgId()));

        List<OrderResponse> results = new ArrayList<>();

        for (Map.Entry<UUID, List<GuestOrderItemRequest>> entry : byOrg.entrySet()) {
            UUID orgId = entry.getKey();
            List<GuestOrderItemRequest> orgItems = entry.getValue();

            List<OrderItem> orderItems = new ArrayList<>();
            BigDecimal total = BigDecimal.ZERO;

            for (GuestOrderItemRequest item : orgItems) {
                MerchItem merch = merchMap.get(item.merchId());
                BigDecimal subtotal = merch.getPrice().multiply(BigDecimal.valueOf(item.quantity()));
                total = total.add(subtotal);

                orderItems.add(OrderItem.builder()
                    .merchId(merch.getId())
                    .merchName(merch.getName())
                    .unitPrice(merch.getPrice())
                    .quantity(item.quantity())
                    .subtotal(subtotal)
                    .build());

                if (merchItemRepository.deductStock(merch.getId(), item.quantity()) == 0) {
                    throw new ValidationException(
                        "\"" + merch.getName() + "\" just sold out — please try again."
                    );
                }
            }

            Order order = Order.builder()
                .userId(userId)
                .orgId(orgId)
                .guestName(request.guestName())
                .guestEmail(request.guestEmail())
                .guestPhone(request.guestPhone())
                .totalAmount(total)
                .note(request.note())
                .build();
            checkoutSecurity.attach(order, checkout, false);
            order = orderRepository.save(order);

            final UUID orderId = order.getId();
            orderItems.forEach(item -> item.setOrderId(orderId));
            List<OrderItem> savedItems = orderItemRepository.saveAll(orderItems);

            notifyOrganizer(orgId, order, EVENT_NEW_ORDER);
            notifyCustomerOrderPlaced(order);
            results.add(OrderResponse.from(order, savedItems));
        }

        checkoutSecurity.finish(checkout, results);
        return results;
    }

    // ------------------------------------------------------------------ //
    //  CUSTOMER READ
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public Page<OrderResponse> getCustomerOrders(UUID userId, OrderStatus statusFilter, Pageable pageable) {
        Page<Order> orders = statusFilter != null
            ? orderRepository.findByUserIdAndStatus(userId, statusFilter, pageable)
            : orderRepository.findByUserId(userId, pageable);

        return mapOrderPage(orders, true);
    }

    @Transactional(readOnly = true)
    public OrderResponse getCustomerOrder(UUID userId, UUID orderId) {
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!userId.equals(order.getUserId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        PickupSchedule schedule = loadPickupSchedule(order);
        return OrderResponse.from(order, items, schedule);
    }

    // ------------------------------------------------------------------ //
    //  ORGANIZER READ + STATUS UPDATE
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public Page<OrderResponse> getOrgOrders(UUID ownerId, UUID orgId, OrderStatus statusFilter, Pageable pageable) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);
        UUID resolvedOrgId = org.getId();

        Page<Order> orders = statusFilter != null
            ? orderRepository.findByOrgIdAndStatus(resolvedOrgId, statusFilter, pageable)
            : orderRepository.findByOrgId(resolvedOrgId, pageable);

        return mapOrderPage(orders, true);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrgOrder(UUID ownerId, UUID orgId, UUID orderId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!org.getId().equals(order.getOrgId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        PickupSchedule schedule = loadPickupSchedule(order);
        return OrderResponse.from(order, items, schedule);
    }

    /**
     * Handles non-cancel status transitions by the organizer:
     * PENDING → CONFIRMED, CONFIRMED → READY (individual), READY → COMPLETED (check-in).
     */
    @Transactional
    public OrderResponse updateOrderStatus(UUID ownerId, UUID orgId, UUID orderId, OrderStatus newStatus) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        Order order = orderRepository.findLockedById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!org.getId().equals(order.getOrgId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        campaignPolicy.ensureCanProgress(order.getId());
        if (order.getStatus()==OrderStatus.PENDING && order.getPendingExpiresAt()!=null
                && !order.getPendingExpiresAt().isAfter(Instant.now()))
            throw new ValidationException("The pending order has expired.");
        validateStatusTransition(order.getStatus(), newStatus);

        OrderStatus previous = order.getStatus();
        order.setStatus(newStatus);
        order = orderRepository.save(order);
        historyService.record(order, ownerId, previous, newStatus == OrderStatus.COMPLETED ? "MANUAL" : "ORGANIZER");

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        PickupSchedule schedule = loadPickupSchedule(order);

        notifyCustomerInApp(order, newStatus);
        notifyOrganizer(order.getOrgId(), order, EVENT_STATUS_CHANGED);

        return OrderResponse.from(order, items, schedule);
    }

    // ------------------------------------------------------------------ //
    //  CHECK-IN (READY → COMPLETED)
    // ------------------------------------------------------------------ //

    @Transactional
    public OrderResponse checkInOrder(UUID ownerId, UUID orgId, UUID orderId) {
        return completePickup(ownerId, orgId, orderId, "MANUAL");
    }

    @Transactional
    public OrderResponse completePickup(UUID ownerId, UUID orgId, UUID orderId, String source) {
        if (!Set.of("MANUAL", "QR").contains(source)) throw new ValidationException("Invalid pickup source.");
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        Order order = orderRepository.findLockedById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!org.getId().equals(order.getOrgId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        campaignPolicy.ensureCanProgress(order.getId());
        if (order.getStatus() != OrderStatus.READY) {
            throw new ValidationException(
                "Only READY orders can be checked in. Current status: " + order.getStatus()
            );
        }

        order.setStatus(OrderStatus.COMPLETED);
        order = orderRepository.save(order);
        historyService.record(order, ownerId, OrderStatus.READY, source);

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        PickupSchedule schedule = loadPickupSchedule(order);

        notifyCustomerInApp(order, OrderStatus.COMPLETED);
        notifyOrganizer(order.getOrgId(), order, EVENT_STATUS_CHANGED);

        return OrderResponse.from(order, items, schedule);
    }

    // ------------------------------------------------------------------ //
    //  PICKUP SCHEDULE MANAGEMENT
    // ------------------------------------------------------------------ //

    @Transactional
    public PickupScheduleResponse createPickupSchedule(UUID ownerId, UUID orgId, PickupScheduleRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        if (request.pickupDate() == null || request.pickupDate().isBefore(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")))) {
            throw new ValidationException("Pickup date cannot be in the past.");
        }
        if (request.orderIds() == null || request.orderIds().isEmpty()
            || request.orderIds().size() > 100 || request.orderIds().stream().anyMatch(Objects::isNull)
            || new HashSet<>(request.orderIds()).size() != request.orderIds().size()) {
            throw new ValidationException("Pickup orders must be distinct, non-null IDs (maximum 100).");
        }
        // Validate all orders belong to this org and are CONFIRMED
        List<Order> orders = request.orderIds().stream().sorted()
            .map(id -> orderRepository.findLockedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order", id.toString())))
            .toList();

        for (Order order : orders) {
            campaignPolicy.ensureCanProgress(order.getId());
            if (!org.getId().equals(order.getOrgId())) {
                // Same answer as an order that does not exist: another organization's order ids must not be confirmable.
                throw new ResourceNotFoundException("Order", order.getId().toString());
            }
            if (order.getStatus() != OrderStatus.CONFIRMED) {
                throw new ValidationException(
                    "Order " + order.getId() + " is not CONFIRMED (status: " + order.getStatus() + ")."
                );
            }
        }

        PickupSchedule schedule = pickupScheduleRepository.save(PickupSchedule.builder()
            .orgId(org.getId())
            .pickupDate(request.pickupDate())
            .pickupTimeSlot(request.pickupTimeSlot())
            .location(request.location())
            .notes(request.notes())
            .build());

        // Move each order CONFIRMED → READY and link to schedule
        String pickupDateStr = request.pickupDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        for (Order order : orders) {
            order.setStatus(OrderStatus.READY);
            order.setPickupScheduleId(schedule.getId());
            orderRepository.save(order);
            historyService.record(order, ownerId, OrderStatus.CONFIRMED, "SCHEDULE");

            sendPickupNotification(order, schedule, pickupDateStr);
        }

        return PickupScheduleResponse.from(schedule, orders.size());
    }

    @Transactional(readOnly = true)
    public Page<PickupScheduleResponse> getPickupSchedules(UUID ownerId, UUID orgId, Pageable pageable) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);
        Page<PickupSchedule> schedules = pickupScheduleRepository.findByOrgIdOrderByPickupDateDesc(org.getId(), pageable);
        if (schedules.isEmpty()) return schedules.map(schedule -> PickupScheduleResponse.from(schedule, 0));
        List<UUID> ids = schedules.getContent().stream().map(PickupSchedule::getId).toList();
        Map<UUID, Long> counts = orderRepository.countByPickupScheduleIds(ids).stream()
            .collect(Collectors.toMap(row -> (UUID) row[0], row -> ((Number) row[1]).longValue()));
        return schedules.map(schedule -> PickupScheduleResponse.from(schedule,
            Math.toIntExact(counts.getOrDefault(schedule.getId(), 0L))));
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getPickupScheduleOrders(UUID ownerId, UUID orgId, UUID scheduleId) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        PickupSchedule schedule = pickupScheduleRepository.findById(scheduleId)
            .orElseThrow(() -> new ResourceNotFoundException("Pickup schedule", scheduleId.toString()));

        if (!org.getId().equals(schedule.getOrgId())) {
            throw new ResourceNotFoundException("Pickup schedule", scheduleId.toString());
        }

        List<Order> orders = orderRepository.findByPickupScheduleId(scheduleId);
        Map<UUID, List<OrderItem>> items = loadOrderItems(orders);
        return orders.stream().map(order -> OrderResponse.from(order,
            items.getOrDefault(order.getId(), List.of()), schedule)).toList();
    }

    /** Bounded check-in list; the legacy list endpoint remains available during client migration. */
    @Transactional(readOnly = true)
    public Page<OrderResponse> getPickupScheduleOrderPage(UUID ownerId, UUID orgId, UUID scheduleId, Pageable pageable) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);
        PickupSchedule schedule = pickupScheduleRepository.findById(scheduleId)
            .filter(value -> org.getId().equals(value.getOrgId()))
            .orElseThrow(() -> new ResourceNotFoundException("Pickup schedule", scheduleId.toString()));
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.sort(Order.class).by(Order::getCreatedAt).descending();
        for (Sort.Order field : sort) {
            if (!Set.of("createdAt", "id", "status", "totalAmount").contains(field.getProperty())) {
                throw new ValidationException("Unsupported pickup order sort field: " + field.getProperty());
            }
        }
        if (sort.getOrderFor("id") == null) sort = sort.and(Sort.sort(Order.class).by(Order::getId).descending());
        Pageable bounded = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), 100), sort);
        Page<Order> orders = orderRepository.findByOrgIdAndPickupScheduleId(org.getId(), scheduleId, bounded);
        Map<UUID, List<OrderItem>> items = loadOrderItems(orders.getContent());
        return orders.map(order -> OrderResponse.from(order, items.getOrDefault(order.getId(), List.of()), schedule));
    }

    // ------------------------------------------------------------------ //
    //  CUSTOMER CANCELLATION
    // ------------------------------------------------------------------ //

    @Transactional
    public OrderResponse cancelCustomerOrder(UUID userId, UUID orderId, CancelOrderRequest request) {
        Order order = orderRepository.findLockedById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!userId.equals(order.getUserId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new ValidationException(
                "Customers may only cancel PENDING orders. Current status: " + order.getStatus()
            );
        }

        applyCancel(order, "customer", request.cancelReason(), request.cancelReasonNote());
        // saveAndFlush ensures the UPDATE is sent to DB before restoreStockForItems() calls
        // @Modifying(clearAutomatically = true), which would otherwise evict the pending
        // order UPDATE from Hibernate's action queue via session.clear().
        order = orderRepository.saveAndFlush(order);
        historyService.record(order, userId, OrderStatus.PENDING, "CUSTOMER");

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        restoreStockForItems(items);

        sendCancelEmail(order, "customer");
        notifyOrgOwnerOfCancel(order);
        notifyOrganizer(order.getOrgId(), order, EVENT_ORDER_CANCELLED);

        return OrderResponse.from(order, items);
    }

    // ------------------------------------------------------------------ //
    //  ORGANIZER CANCELLATION
    // ------------------------------------------------------------------ //

    @Transactional
    public OrderResponse cancelOrgOrder(UUID ownerId, UUID orgId, UUID orderId, CancelOrderRequest request) {
        Organization org = access.require(ownerId, orgId, OrganizationPermission.ORDER_MANAGE);

        Order order = orderRepository.findLockedById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        if (!org.getId().equals(order.getOrgId())) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }

        if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.CONFIRMED) {
            throw new ValidationException(
                "Organizers may cancel PENDING or CONFIRMED orders. Current status: " + order.getStatus()
            );
        }

        OrderStatus previous = order.getStatus();
        applyCancel(order, "organizer", request.cancelReason(), request.cancelReasonNote());
        order = orderRepository.saveAndFlush(order);
        historyService.record(order, ownerId, previous, "ORGANIZER");

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        restoreStockForItems(items);

        sendCancelEmail(order, "organizer");
        notifyCustomerInApp(order, OrderStatus.CANCELLED);
        notifyOrganizer(order.getOrgId(), order, EVENT_ORDER_CANCELLED);

        return OrderResponse.from(order, items);
    }

    // ------------------------------------------------------------------ //
    @Transactional
    public void cancelCampaignOrder(UUID orderId, UUID actor, String reason) {
        Order order = orderRepository.findLockedById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));
        if (order.getStatus() == OrderStatus.CANCELLED) return;
        if (order.getStatus() != OrderStatus.PENDING) throw new ValidationException("Only pending campaign reservations can be released.");
        applyCancel(order, "campaign", reason, null);
        orderRepository.saveAndFlush(order);
        historyService.record(order, actor, OrderStatus.PENDING, "CAMPAIGN");
        restoreStockForItems(orderItemRepository.findByOrderId(orderId));
        sendCancelEmail(order, "campaign");
        notifyCustomerInApp(order, OrderStatus.CANCELLED);
        notifyOrganizer(order.getOrgId(), order, EVENT_ORDER_CANCELLED);
    }

    @Transactional
    public void expirePendingOrder(UUID id) {
        var order=orderRepository.findLockedById(id).orElse(null);
        if (order==null || order.getStatus()!=OrderStatus.PENDING || order.getPendingExpiresAt()==null
                || order.getPendingExpiresAt().isAfter(Instant.now())) return;
        applyCancel(order,"system","Pending checkout expired after 48 hours",null);
        orderRepository.saveAndFlush(order);
        historyService.record(order,null,OrderStatus.PENDING,"SYSTEM");
        restoreStockForItems(orderItemRepository.findByOrderId(id));
        notifyCustomerInApp(order,OrderStatus.CANCELLED);
        notifyOrganizer(order.getOrgId(), order, EVENT_ORDER_CANCELLED);
    }

    // ------------------------------------------------------------------ //
    //  ADMIN
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public Page<OrderResponse> getAllOrders(OrderStatus statusFilter, Pageable pageable) {
        Page<Order> orders = statusFilter != null
            ? orderRepository.findByStatus(statusFilter, pageable)
            : orderRepository.findAll(pageable);

        return mapOrderPage(orders, false);
    }

    // ------------------------------------------------------------------ //
    //  HELPERS
    // ------------------------------------------------------------------ //

    private Page<OrderResponse> mapOrderPage(Page<Order> page, boolean includeSchedules) {
        if (page.isEmpty()) return new PageImpl<>(List.of(), page.getPageable(), page.getTotalElements());
        Map<UUID, List<OrderItem>> items = loadOrderItems(page.getContent());
        Map<UUID, PickupSchedule> schedules = new HashMap<>();
        if (includeSchedules) {
            List<UUID> ids = page.getContent().stream().map(Order::getPickupScheduleId)
                .filter(Objects::nonNull).distinct().toList();
            if (!ids.isEmpty()) pickupScheduleRepository.findAllById(ids)
                .forEach(schedule -> schedules.put(schedule.getId(), schedule));
        }
        return page.map(order -> OrderResponse.from(order, items.getOrDefault(order.getId(), List.of()),
            schedules.get(order.getPickupScheduleId())));
    }

    private Map<UUID, List<OrderItem>> loadOrderItems(List<Order> orders) {
        if (orders.isEmpty()) return Map.of();
        List<UUID> ids = orders.stream().map(Order::getId).toList();
        Map<UUID, List<OrderItem>> items = new HashMap<>();
        // Also bound IN queries for callers of the transitional, unpaged endpoint.
        for (int start = 0; start < ids.size(); start += 200) {
            orderItemRepository.findByOrderIdInOrderByCreatedAtAscIdAsc(ids.subList(start, Math.min(start + 200, ids.size())))
                .forEach(item -> items.computeIfAbsent(item.getOrderId(), key -> new ArrayList<>()).add(item));
        }
        return items;
    }

    /**
     * Valid non-cancel transitions (cancel is handled by dedicated cancel endpoints):
     * PENDING → CONFIRMED
     * CONFIRMED → READY   (individual; batch is via createPickupSchedule)
     * READY → COMPLETED   (used as fallback; preferred path is checkInOrder)
     */
    private void requirePositiveQuantity(int quantity) {
        if (quantity < 1) throw new ValidationException("Quantity must be at least 1.");
    }

    private void validateStatusTransition(OrderStatus current, OrderStatus next) {
        boolean valid = switch (current) {
            case PENDING -> next == OrderStatus.CONFIRMED;
            case CONFIRMED -> next == OrderStatus.READY;
            case READY -> next == OrderStatus.COMPLETED;
            case COMPLETED, CANCELLED -> false;
        };

        if (!valid) {
            throw new ValidationException(
                "Cannot transition order from " + current + " to " + next + "."
            );
        }
    }

    private void applyCancel(Order order, String cancelledBy, String cancelReason, String cancelReasonNote) {
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledBy(cancelledBy);
        order.setCancelReason(cancelReason);
        order.setCancelReasonNote(cancelReasonNote);
        order.setCancelledAt(LocalDateTime.now());
    }

    private void restoreStockForItems(List<OrderItem> items) {
        items.stream().sorted(Comparator.comparing(item -> item.getMerchId().toString()))
            .forEach(item -> inventoryService.restore(item.getMerchId(), item.getQuantity()));
    }

    private PickupSchedule loadPickupSchedule(Order order) {
        if (order.getPickupScheduleId() == null) return null;
        return pickupScheduleRepository.findById(order.getPickupScheduleId()).orElse(null);
    }

    /** Everyone who can manage this organization's orders hears about a new, changed or cancelled order. */
    private void notifyOrganizer(UUID orgId, Order order, String eventType) {
        try {
            String shortId = order.getId().toString().substring(0, 8).toUpperCase();
            // Recipients are read now, at send time, so a member removed a moment ago is not notified.
            List<UUID> recipients = organizationMembers.findByOrgId(orgId).stream()
                .filter(m -> m.getRole().permissions().contains(OrganizationPermission.ORDER_MANAGE))
                .map(OrganizationMember::getUserId).distinct().toList();

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("type", eventType);
            event.put("orgId", orgId.toString());
            event.put("orderId", order.getId().toString());
            event.put("shortId", shortId);
            event.put("totalAmount", order.getTotalAmount());

            for (UUID recipient : recipients) {
                try {
                    if (EVENT_NEW_ORDER.equals(eventType)) {
                        notificationService.saveOnly(
                            recipient,
                            "Đơn hàng mới",
                            "Đơn hàng #" + shortId + " — " + order.getTotalAmount().toPlainString() + "đ",
                            NotificationType.NEW_ORDER,
                            order.getId()
                        );
                    } else if (EVENT_ORDER_CANCELLED.equals(eventType)) {
                        notificationService.saveOnly(
                            recipient,
                            "Đơn hàng bị huỷ",
                            "Đơn hàng #" + shortId + " đã bị huỷ bởi "
                                + ("customer".equals(order.getCancelledBy()) ? "khách hàng." : "campaign".equals(order.getCancelledBy()) ? "chiến dịch preorder." : "ban tổ chức."),
                            NotificationType.ORDER_CANCELLED,
                            order.getId()
                        );
                    }
                    sseEmitterManager.send(recipient, event);
                } catch (Exception e) {
                    log.warn("Failed to notify member {} of {} for org {}: {}", recipient, eventType, orgId, e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to send SSE {} event to organizer for org {}: {}", eventType, orgId, e.getMessage());
        }
    }

    private void notifyCustomerOrderPlaced(Order order) {
        try {
            String email = resolveCustomerEmail(order);
            if (email != null) {
                emailService.sendOrderPlacedConfirmation(email, order.getId().toString());
            }
            if (order.getUserId() == null) return;
            String shortId = order.getId().toString().substring(0, 8).toUpperCase();
            notificationService.push(
                order.getUserId(),
                "Đặt hàng thành công",
                "Đơn hàng #" + shortId + " đã được tạo và đang chờ xác nhận từ ban tổ chức.",
                NotificationType.ORDER_PLACED,
                order.getId()
            );
        } catch (Exception e) {
            log.warn("Failed to send order-placed notification for order {}: {}", order.getId(), e.getMessage());
        }
    }

    private void notifyCustomerInApp(Order order, OrderStatus status) {
        try {
            String email = resolveCustomerEmail(order);
            // CANCELLED callers always invoke sendCancelEmail first, which already sends the
            // richer sendOrderCancelledNotification — skip the generic update email here.
            if (email != null && status != OrderStatus.CANCELLED) {
                emailService.sendOrderStatusUpdate(email, order.getId().toString(), status.name());
            }
            if (order.getUserId() == null) return;
            String shortId = order.getId().toString().substring(0, 8).toUpperCase();
            String title = switch (status) {
                case CONFIRMED  -> "Đơn hàng đã được xác nhận";
                case READY      -> "Đơn hàng sẵn sàng để nhận";
                case COMPLETED  -> "Đơn hàng đã hoàn thành";
                case CANCELLED  -> "Đơn hàng đã bị huỷ";
                default         -> "Cập nhật đơn hàng";
            };
            String message = switch (status) {
                case CONFIRMED -> "Đơn hàng #" + shortId + " đã được ban tổ chức xác nhận.";
                case READY     -> "Đơn hàng #" + shortId + " đã sẵn sàng. Hãy kiểm tra lịch nhận hàng.";
                case COMPLETED -> "Bạn đã nhận thành công đơn hàng #" + shortId + ".";
                case CANCELLED -> "Đơn hàng #" + shortId + " đã bị huỷ.";
                default        -> "Trạng thái đơn hàng #" + shortId + " đã thay đổi.";
            };
            NotificationType type = switch (status) {
                case CONFIRMED -> NotificationType.ORDER_CONFIRMED;
                case READY     -> NotificationType.ORDER_READY;
                case COMPLETED -> NotificationType.ORDER_COMPLETED;
                case CANCELLED -> NotificationType.ORDER_CANCELLED;
                default        -> NotificationType.ORDER_CONFIRMED;
            };
            notificationService.push(order.getUserId(), title, message, type, order.getId());
        } catch (Exception e) {
            log.warn("Failed to send customer notification for order {}: {}", order.getId(), e.getMessage());
        }
    }

    private void sendCancelEmail(Order order, String cancelledBy) {
        try {
            String email = resolveCustomerEmail(order);
            if (email != null) {
                emailService.sendOrderCancelledNotification(
                    email, order.getId().toString(),
                    order.getCancelReason(), cancelledBy
                );
            }
        } catch (Exception e) {
            log.warn("Failed to send cancel email for order {}: {}", order.getId(), e.getMessage());
        }
    }

    /** The cancel email goes to the OWNER(s) only; managers see it in the app. */
    private void notifyOrgOwnerOfCancel(Order order) {
        try {
            organizationMembers.findByOrgId(order.getOrgId()).stream()
                .filter(m -> m.getRole() == OrganizationMemberRole.OWNER)
                .flatMap(m -> userRepository.findById(m.getUserId()).stream())
                .forEach(owner -> emailService.sendOrderCancelledNotification(
                    owner.getEmail(), order.getId().toString(),
                    order.getCancelReason(), "customer"));
        } catch (Exception e) {
            log.warn("Failed to notify org owner for cancelled order {}: {}", order.getId(), e.getMessage());
        }
    }

    private void sendPickupNotification(Order order, PickupSchedule schedule, String pickupDateStr) {
        try {
            String email = resolveCustomerEmail(order);
            if (email != null) {
                emailService.sendPickupScheduleNotification(
                    email, order.getId().toString(),
                    pickupDateStr,
                    schedule.getPickupTimeSlot(),
                    schedule.getLocation(),
                    schedule.getNotes()
                );
            }
            if (order.getUserId() != null) {
                String shortId = order.getId().toString().substring(0, 8).toUpperCase();
                notificationService.push(
                    order.getUserId(),
                    "Lịch nhận hàng đã được tạo",
                    "Đơn hàng #" + shortId + " có thể nhận vào " + pickupDateStr
                        + " lúc " + schedule.getPickupTimeSlot()
                        + " tại " + schedule.getLocation() + ".",
                    NotificationType.PICKUP_SCHEDULED,
                    order.getId()
                );
            }
        } catch (Exception e) {
            log.warn("Failed to send pickup notification for order {}: {}", order.getId(), e.getMessage());
        }
    }

    private String resolveCustomerEmail(Order order) {
        if (order.getUserId() != null) {
            return userRepository.findById(order.getUserId()).map(u -> u.getEmail()).orElse(null);
        }
        return (order.getGuestEmail() != null && !order.getGuestEmail().isBlank())
            ? order.getGuestEmail() : null;
    }
    private int sumQuantity(int first, int second) {
        try { return Math.addExact(first, second); }
        catch (ArithmeticException ex) { throw new ValidationException("Quantity exceeds the allowed limit."); }
    }
}
