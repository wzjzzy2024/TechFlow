package com.techflow.module.ai;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.article.*;
import com.techflow.module.search.SearchService;
import com.techflow.module.user.UserService;
import java.time.Instant;
import java.util.*;
import org.springframework.ai.tool.annotation.*;

public class TechFlowTools {
    private final SearchService search;
    private final ArticleService articles;
    private final ArticleMapper tags;
    private final CategoryMapper categories;
    private final AiMapper mapper;
    private final RagService rag;
    private final List<Long> documents;

    public TechFlowTools(SearchService search, ArticleService articles, ArticleMapper tags, CategoryMapper categories,
                         AiMapper mapper, RagService rag, List<Long> documents) {
        this.search = search;
        this.articles = articles;
        this.tags = tags;
        this.categories = categories;
        this.mapper = mapper;
        this.rag = rag;
        this.documents = documents;
    }

    public record Brief(long id, String title, String summary, String categoryName, List<String> tags, double hotScore) {}
    public record Snippet(long id, String title, String categoryName, List<String> tags, String summary, String contentPreview) {}
    public record Activity(long articleId, String title, List<String> tags, String actionType, int durationSec, Instant createdAt) {}

    private int size(Integer n) { return n == null ? 5 : Math.clamp(n,1,5); }

    @Tool(name="search_articles", description="按关键词检索公开技术文章，只输入主题词，如 Redis")
    public List<Brief> searchArticles(@ToolParam(description="主题词") String query,
            @ToolParam(required=false, description="可选分类编号") Long categoryId,
            @ToolParam(required=false, description="返回数，最多5") Integer topK) {
        if (query == null || query.isBlank()) throw new BizException(ErrorCode.INVALID);
        return search.search(query,categoryId,null,"relevance",1,size(topK)).items().stream()
            .map(hit -> new Brief(hit.id(),hit.title(),org.jsoup.Jsoup.parse(hit.summaryHighlight()).text(),
                hit.categoryName(),hit.tags(),hit.hotScore())).toList();
    }

    @Tool(name="get_article_detail", description="读取公开文章摘要及正文前2000字符")
    public Snippet getArticleDetail(@ToolParam(description="文章编号") Long articleId) {
        if (articleId == null) throw new BizException(ErrorCode.INVALID);
        var row = articles.detail(articleId, null);
        return new Snippet(row.id(),row.title(),categories.get(row.categoryId()).name(),row.tags(),row.summary(),
            row.contentMd().substring(0,Math.min(2000,row.contentMd().length())));
    }

    @Tool(name="search_knowledge_base", description="查询当前用户可见的知识库笔记")
    public List<RagService.Chunk> searchKnowledgeBase(@ToolParam(description="笔记检索词") String query,
            @ToolParam(required=false, description="ALL、PUBLIC 或 PRIVATE") String scope,
            @ToolParam(required=false, description="最多5个片段") Integer topK) {
        return rag.retrieve(query,scope,topK,documents);
    }

    @Tool(name="get_user_learning_history", description="读取当前用户最近的真实学习记录，制定计划前优先调用")
    public List<Activity> getUserLearningHistory(@ToolParam(required=false, description="最近天数，默认14") Integer days,
            @ToolParam(required=false, description="记录数，默认20") Integer limit) {
        long user = SecurityUtils.getCurrentUserId();
        return mapper.history(user,days == null ? 14 : Math.clamp(days,1,365),limit == null ? 20 : Math.clamp(limit,1,20))
            .stream().map(row -> new Activity(row.articleId(),row.title(),tags.tags(row.articleId()),
                row.actionType(),row.durationSec(),UserService.utc(row.createdAt()))).toList();
    }

    @Tool(name="recommend_articles", description="按技术主题和个人近期兴趣推荐公开文章，返回真实编号与标题")
    public List<Brief> recommendArticles(@ToolParam(description="技术主题，例如 Redis") String topic,
            @ToolParam(required=false, description="推荐数，最多5") Integer limit) {
        var interests = new HashSet<String>();
        getUserLearningHistory(14,20).forEach(row -> interests.addAll(row.tags()));
        return searchArticles(topic,null,5).stream()
            .sorted(Comparator.comparingLong((Brief item) -> item.tags().stream().filter(interests::contains).count()).reversed())
            .limit(size(limit)).toList();
    }
}
