package com.myzone.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myzone.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper extends BaseMapper<User> {

    @Update("UPDATE `user` SET used_bytes = used_bytes + #{delta} WHERE id = #{userId}")
    int addUsedBytes(@Param("userId") Long userId, @Param("delta") long delta);
}
