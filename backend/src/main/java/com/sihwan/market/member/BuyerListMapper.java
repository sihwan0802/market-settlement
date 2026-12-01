package com.sihwan.market.member;

import com.sihwan.market.order.OrderDtos.Shipping;
import com.sihwan.market.product.Product;
import com.sihwan.market.product.ProductMapper;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 구매자가 모아 두는 것: 배송지와 찜. 모든 조건에 member_id를 건다. */
@Mapper
public interface BuyerListMapper {

    record SavedAddress(long id, String recipient, String phone, String address) {}

    @Select("SELECT id, recipient, phone, address FROM address WHERE member_id = #{memberId} ORDER BY id DESC")
    List<SavedAddress> findAddresses(@Param("memberId") long memberId);

    // 탈퇴한 회원의 남은 토큰으로는 저장되지 않는다
    @Insert("INSERT INTO address (member_id, recipient, phone, address) "
            + "SELECT m.id, #{a.recipient}, #{a.phone}, #{a.address} FROM member m "
            + "WHERE m.id = #{memberId} AND m.withdrawn_at IS NULL "
            + "AND (SELECT count(*) FROM address WHERE member_id = m.id) < 10 "
            + "ON CONFLICT DO NOTHING")
    int insertAddress(@Param("memberId") long memberId, @Param("a") Shipping address);

    @Select("SELECT EXISTS (SELECT 1 FROM address WHERE member_id = #{memberId} "
            + "AND recipient = #{a.recipient} AND phone = #{a.phone} AND address = #{a.address})")
    boolean hasAddress(@Param("memberId") long memberId, @Param("a") Shipping address);

    @Delete("DELETE FROM address WHERE id = #{id} AND member_id = #{memberId}")
    int deleteAddress(@Param("memberId") long memberId, @Param("id") long id);

    @Delete("DELETE FROM address WHERE member_id = #{memberId}")
    void deleteAddresses(@Param("memberId") long memberId);

    @Select("SELECT " + ProductMapper.COLUMNS + ProductMapper.FROM
            + "JOIN wish w ON w.product_id = p.id AND w.member_id = #{memberId} WHERE p.status <> 'HIDDEN' "
            + "ORDER BY w.created_at DESC, p.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Product> findWishes(@Param("memberId") long memberId, @Param("size") int size, @Param("offset") int offset);

    @Select("SELECT EXISTS (SELECT 1 FROM wish WHERE member_id = #{memberId} AND product_id = #{productId})")
    boolean hasWish(@Param("memberId") long memberId, @Param("productId") long productId);

    @Select("SELECT EXISTS (SELECT 1 FROM product WHERE id = #{productId} AND status <> 'HIDDEN')")
    boolean productVisible(@Param("productId") long productId);

    @Insert("INSERT INTO wish (member_id, product_id) SELECT id, #{productId} FROM member "
            + "WHERE id = #{memberId} AND withdrawn_at IS NULL ON CONFLICT DO NOTHING")
    void insertWish(@Param("memberId") long memberId, @Param("productId") long productId);

    @Delete("DELETE FROM wish WHERE member_id = #{memberId} AND product_id = #{productId}")
    void deleteWish(@Param("memberId") long memberId, @Param("productId") long productId);

    @Delete("DELETE FROM wish WHERE member_id = #{memberId}")
    void deleteWishes(@Param("memberId") long memberId);
}
