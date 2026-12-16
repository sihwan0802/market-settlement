package com.sihwan.market.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

public final class OrderDtos {
    private OrderDtos() {}

    /** 옵션이 있는 상품은 optionId가 필수다. */
    public record Item(long productId, @Min(1) int quantity, Long optionId) {}

    /** 배송지가 없는 주문도 받지만, 그런 주문은 발송 처리를 할 수 없다. */
    public record CreateRequest(@NotEmpty @Valid List<Item> items, @Valid Shipping shipping,
                                Long memberCouponId, @Min(0) Long usePoints) {}

    public record Shipping(
            @NotBlank @Size(max = 50) String recipient,
            @NotBlank @Pattern(regexp = "[0-9-]{9,20}", message = "숫자와 - 만 9~20자") String phone,
            @NotBlank @Size(max = 300) String address) {}

    public record QuoteRequest(@NotEmpty @Valid List<Item> items, Long memberCouponId, @Min(0) Long usePoints) {}

    public record StoreQuote(String storeName, long subtotal, long shippingFee, long freeShippingOver) {}

    /** 주문하기 전에 보여 주는 금액. 실제 금액은 주문할 때 서버가 다시 계산한다. */
    /** total은 할인을 뺀 실제 결제금액 */
    public record Quote(long itemsTotal, long shippingTotal, long couponDiscount, long pointsUsed, long total,
                        List<StoreQuote> stores) {}

    public record ShipRequest(@Size(max = 50) String trackingNo) {}

    public record SellerRefundRequest(@NotBlank @Size(max = 200) String reason, @Min(1) Integer quantity) {}

    public record CreatedResponse(long id, long totalAmount) {}

    public record OrderRow(long id, String status, long totalAmount, OffsetDateTime orderedAt,
                           String recipient, String phone, String address, long couponDiscount, long pointsUsed) {}

    public record ItemRow(long id, long orderId, long productId, String productName, long unitPrice, int quantity, long amount,
                          boolean refunded, String deliveryStatus, String trackingNo, boolean reviewed,
                          String returnType, String returnStatus, String returnReply, boolean returnable, int refundedQuantity, String imageUrl,
                          Integer returnQuantity) {}

    /** refunded: 환불이 접수됐거나 끝난 항목 */
    public record ItemView(long id, long productId, String productName, long unitPrice, int quantity, long amount,
                           boolean refunded, String deliveryStatus, String trackingNo, boolean reviewed,
                           String returnType, String returnStatus, String returnReply, boolean returnable, int refundedQuantity, String imageUrl,
                           Integer returnQuantity) {}

    public record OrderView(long id, String status, long totalAmount, OffsetDateTime orderedAt,
                            String recipient, String phone, String address, List<ItemView> items,
                            long couponDiscount, long pointsUsed) {}

    /** 판매자가 보는 판매 내역 한 줄 */
    public record SellerLine(long orderId, long itemId, String status, OffsetDateTime orderedAt, long productId,
                             String productName, long unitPrice, int quantity, long amount, boolean refunded,
                             String deliveryStatus, String trackingNo, String recipient, String phone, String address,
                             int refundedQuantity) {}
}
