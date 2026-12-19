package com.techflow.module.user;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDateTime;

public class SysUser {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String username;
    public String email;
    @JsonIgnore
    public String passwordHash;
    public String nickname;
    public String avatarUrl;
    public String bio;
    public String role;
    public Integer status;
    public LocalDateTime createdAt;
    public Integer deleted;
}
