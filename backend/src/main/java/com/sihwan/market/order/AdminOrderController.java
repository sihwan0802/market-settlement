package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.ItemRow;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminOrderController {

    public record AdminOrder(long id, String status, long totalAmount, OffsetDateTime orderedAt, String buyerEmail,
                             List<ItemRow> items) {}

    private final AdminOrderMapper admin;
    private final OrderMapper orders;

    public AdminOrderController(AdminOrderMapper admin, OrderMapper orders) {
        this.admin = admin;
        this.orders = orders;
    }

    @GetMapping("/orders")
    public List<AdminOrder> orders(@RequestParam(required = false) Long orderId,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var rows = admin.findOrders(orderId, safeSize, Math.max(page, 0) * safeSize);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ItemRow>> items = orders.findItemsByOrderIds(rows.stream().map(AdminOrderMapper.Row::id).toList())
                .stream().collect(Collectors.groupingBy(ItemRow::orderId));
        return rows.stream().map(r -> new AdminOrder(r.id(), r.status(), r.totalAmount(), r.orderedAt(), r.buyerEmail(),
                items.getOrDefault(r.id(), List.of()))).toList();
    }

    @GetMapping("/refunds")
    public List<AdminOrderMapper.Refund> refunds(@RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return admin.findRefunds(safeSize, Math.max(page, 0) * safeSize);
    }
}
