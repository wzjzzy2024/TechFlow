package com.techflow.module.user;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
    @Select("SELECT * FROM sys_user WHERE deleted=0 AND (username=#{account} OR email=#{account}) ORDER BY (username=#{account}) DESC LIMIT 1")
    SysUser findAccount(String account);

    @Select("SELECT * FROM sys_user WHERE username=#{username} AND deleted=0")
    SysUser findUsername(String username);

    @Select("SELECT COUNT(*) FROM sys_user WHERE deleted=0")
    long countActiveRows();

    @Select("SELECT id, username, email, nickname, avatar_url, role, status, created_at FROM sys_user WHERE deleted=0 ORDER BY id LIMIT #{size} OFFSET #{offset}")
    List<SysUser> list(long offset, int size);

    @Update("UPDATE sys_user SET nickname=#{nickname},avatar_url=#{avatarUrl},bio=#{bio} WHERE id=#{id} AND deleted=0")
    int profile(long id, String nickname, String avatarUrl, String bio);

    @Update("UPDATE sys_user SET status=#{status} WHERE id=#{id} AND deleted=0")
    int status(long id, int status);
}
