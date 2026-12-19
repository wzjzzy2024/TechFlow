package com.techflow.module.search;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import java.time.Instant;
import java.util.List;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

@Service
public class SearchService {
    public record Query(String q, Long categoryId, String tag, String sort, int page, int pageSize, long offset) {}
    public record Hit(long id, String title, String titleHighlight, String summaryHighlight,
                      String categoryName, List<String> tags, double hotScore, Instant publishedAt) {}
    public record Results(List<Hit> items, long total, int page, int pageSize, boolean hasMore, String engine) {}

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private final MysqlSearchImpl mysql;
    private final EsSearchImpl es;

    public SearchService(MysqlSearchImpl mysql, EsSearchImpl es) {
        this.mysql = mysql;
        this.es = es;
    }

    public Results search(String q, Long category, String tag, String sort, int page, int size) {
        if (q.isBlank() || q.length() > 128 || (tag != null && tag.length() > 32)
                || (category != null && category <= 0) || !List.of("latest","hot","relevance").contains(sort)) {
            throw new BizException(ErrorCode.INVALID);
        }
        var query = new Query(q.strip(), category, tag, sort, page, size, PageResult.offset(page, size));
        if (es.enabled() && query.offset() + size <= 10000) {
            try {
                return es.search(query);
            } catch (RestClientException | IllegalStateException e) {
                log.error("Elasticsearch unavailable, falling back to MySQL", e);
            }
        }
        return mysql.search(query);
    }
}
