package com.sihwan.market.product;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductOptionMapper {

    @Select("SELECT id, name, extra_price, stock FROM product_option WHERE product_id = #{productId} AND active ORDER BY id")
    List<ProductOption> findActive(@Param("productId") long productId);

    @Update("INSERT INTO product_option (product_id, name, extra_price, stock) "
            + "VALUES (#{productId}, #{name}, #{extraPrice}, #{stock})")
    void insert(@Param("productId") long productId, @Param("name") String name,
                @Param("extraPrice") long extraPrice, @Param("stock") int stock);

    @Update("UPDATE product_option SET name = #{name}, extra_price = #{extraPrice}, stock = #{stock} "
            + "WHERE id = #{id} AND product_id = #{productId} AND active")
    int update(@Param("id") long id, @Param("productId") long productId, @Param("name") String name,
               @Param("extraPrice") long extraPrice, @Param("stock") int stock);

    @Update("UPDATE product_option SET active = FALSE WHERE id = #{id} AND product_id = #{productId}")
    void deactivate(@Param("id") long id, @Param("productId") long productId);

    // 확인과 차감을 한 쿼리로. 영향 행이 0이면 재고 부족
    @Update("UPDATE product_option SET stock = stock - #{qty} WHERE id = #{id} AND active AND stock >= #{qty}")
    int decreaseStock(@Param("id") long id, @Param("qty") int qty);
}
