package com.sihwan.market.order;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ShippingMapper {

    record Policy(String storeName, long shippingFee, long freeShippingOver) {

        /** 이 가게에서 산 상품 금액에 붙는 배송비. */
        public long feeFor(long subtotal) {
            return freeShippingOver > 0 && subtotal >= freeShippingOver ? 0 : shippingFee;
        }
    }

    @Select("SELECT store_name, shipping_fee, free_shipping_over FROM seller WHERE id = #{sellerId}")
    Policy findPolicy(@Param("sellerId") long sellerId);

    @Select("SELECT s.store_name, s.shipping_fee, s.free_shipping_over FROM seller s "
            + "JOIN product p ON p.seller_id = s.id WHERE p.id = #{productId} AND p.status <> 'HIDDEN'")
    Optional<Policy> findPolicyByProduct(@Param("productId") long productId);

    @Select("SELECT store_name, shipping_fee, free_shipping_over FROM seller WHERE member_id = #{memberId}")
    Optional<Policy> findPolicyByMember(@Param("memberId") long memberId);

    @Update("UPDATE seller SET shipping_fee = #{fee}, free_shipping_over = #{freeOver} WHERE member_id = #{memberId}")
    int updatePolicy(@Param("memberId") long memberId, @Param("fee") long fee, @Param("freeOver") long freeOver);

    @Update("INSERT INTO order_shipping (order_id, seller_id, fee) VALUES (#{orderId}, #{sellerId}, #{fee})")
    void insertOrderShipping(@Param("orderId") long orderId, @Param("sellerId") long sellerId, @Param("fee") long fee);

    @Select("SELECT os.fee FROM order_shipping os JOIN order_item oi "
            + "ON oi.order_id = os.order_id AND oi.seller_id = os.seller_id WHERE oi.id = #{itemId}")
    Long findFeeOfItem(@Param("itemId") long itemId);

    @Select("SELECT s.shipping_fee FROM order_item oi JOIN seller s ON s.id = oi.seller_id WHERE oi.id = #{itemId}")
    long findFeeOfSeller(@Param("itemId") long itemId);

    // 같은 주문, 같은 가게의 다른 항목들
    String SIBLINGS = "FROM order_item me JOIN order_item other ON other.order_id = me.order_id "
            + "AND other.seller_id = me.seller_id AND other.id <> me.id WHERE me.id = #{itemId} ";

    @Select("SELECT EXISTS (SELECT 1 " + SIBLINGS
            + "AND EXISTS (SELECT 1 FROM refund r WHERE r.order_item_id = other.id AND r.status = 'REQUESTED'))")
    boolean hasSiblingRefundInProgress(@Param("itemId") long itemId);

    @Select("SELECT other.id " + SIBLINGS
            + "AND other.quantity > (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = other.id AND r.status = 'COMPLETED')")
    List<Long> findSiblingsNotRefunded(@Param("itemId") long itemId);
}
