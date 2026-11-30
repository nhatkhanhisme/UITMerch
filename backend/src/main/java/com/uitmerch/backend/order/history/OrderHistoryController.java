package com.uitmerch.backend.order.history;
import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1")
public class OrderHistoryController {
    private final OrderHistoryService history;
    @GetMapping("/customer/orders/{orderId}/history") @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Read your order's transition and pickup history")
    public BaseResponse<Page<OrderHistory>> customer(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user, @PathVariable UUID orderId, Pageable page) {
        return BaseResponse.success("Order history.", history.forCustomer(UUID.fromString(user), orderId, page));
    }
    @GetMapping("/organizations/{orgId}/orders/{orderId}/history") @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Read the history of an order belonging to your organization")
    public BaseResponse<Page<OrderHistory>> organizer(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user, @PathVariable UUID orgId, @PathVariable UUID orderId, Pageable page) {
        return BaseResponse.success("Order history.", history.forOrganization(UUID.fromString(user), orgId, orderId, page));
    }
}
