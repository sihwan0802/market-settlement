package com.sihwan.market.product;

import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ImageMapper {

    record Image(String contentType, byte[] data) {}

    @Select("INSERT INTO image (member_id, content_type, data) VALUES (#{memberId}, #{type}, #{data}) RETURNING id")
    long insert(@Param("memberId") long memberId, @Param("type") String type, @Param("data") byte[] data);

    @Select("SELECT count(*) FROM image WHERE member_id = #{memberId}")
    int countByMember(@Param("memberId") long memberId);

    @Select("SELECT content_type, data FROM image WHERE id = #{id}")
    Optional<Image> find(@Param("id") long id);
}
