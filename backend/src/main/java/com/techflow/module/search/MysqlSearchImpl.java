package com.techflow.module.search;

import com.techflow.module.article.ArticleMapper;
import com.techflow.module.user.UserService;
import com.techflow.module.search.SearchService.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
public class MysqlSearchImpl {
    private final SearchMapper mapper;
    private final ArticleMapper articles;

    public MysqlSearchImpl(SearchMapper mapper, ArticleMapper articles) {
        this.mapper = mapper;
        this.articles = articles;
    }

    public Results search(Query query) {
        var pattern = Pattern.compile(Pattern.quote(query.q()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        long total = mapper.count(query);
        var items = mapper.search(query).stream().map(row -> new Hit(row.id(), row.title(),
            highlight(row.title(), pattern), highlight(row.summary(), pattern), row.categoryName(),
            articles.tags(row.id()), row.hotScore(), UserService.utc(row.publishedAt()))).toList();
        return new Results(items, total, query.page(), query.pageSize(), query.offset()+items.size()<total, "mysql");
    }

    private String highlight(String text, Pattern pattern) {
        var matcher = pattern.matcher(text);
        var html = new StringBuilder();
        int pos = 0;
        while (matcher.find()) {
            html.append(HtmlUtils.htmlEscape(text.substring(pos, matcher.start())))
                .append("<em>").append(HtmlUtils.htmlEscape(matcher.group())).append("</em>");
            pos = matcher.end();
        }
        return html.append(HtmlUtils.htmlEscape(text.substring(pos))).toString();
    }
}
