package com.techflow.module.article;

import com.baomidou.mybatisplus.annotation.*;
import java.time.LocalDateTime;

public class Article {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long authorId;
    public Long categoryId;
    public String title;
    public String summary;
    public String contentMd;
    public String coverUrl;
    public Integer status;
    public Long viewCount;
    public Integer likeCount;
    public Integer favoriteCount;
    public Integer commentCount;
    public Double hotScore;
    public LocalDateTime publishedAt;
    public Integer deleted;
}
