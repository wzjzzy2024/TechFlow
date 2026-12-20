package com.techflow.module.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.techflow.module.article.ArticleMapper;
import com.techflow.module.search.SearchService.*;
import com.techflow.module.user.UserService;
import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import java.net.http.HttpClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import org.springframework.web.util.HtmlUtils;

@Service
public class EsSearchImpl {
    private static final String INDEX = "tf_articles_v1";
    private static final String ALIAS = "tf_articles";
    private static final Logger log = LoggerFactory.getLogger(EsSearchImpl.class);
    private final RestClient client;
    private final boolean enabled;
    private final SearchMapper mapper;
    private final ArticleMapper articles;
    private volatile boolean initialized;

    public EsSearchImpl(@Value("${techflow.search.engine}") String engine,
            @Value("${spring.elasticsearch.uris}") String uri, SearchMapper mapper, ArticleMapper articles) {
        if (!Set.of("es","mysql").contains(engine)) throw new IllegalArgumentException("SEARCH_ENGINE must be mysql or es");
        this.enabled = engine.equals("es");
        this.mapper = mapper;
        this.articles = articles;
        // Reuse HTTP/1.1 connections across searches, including concurrent requests.
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(8));
        client = RestClient.builder().baseUrl(uri).requestFactory(factory).build();
    }

    public boolean enabled() { return enabled; }

    private boolean exists(String path) {
        try {
            client.head().uri(path).retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound missing) {
            return false;
        }
    }

    private synchronized void initialize() {
        if (initialized) return;
        if (!exists("/" + INDEX)) {
            var text = Map.of("type","text","analyzer","ik_max_word","search_analyzer","ik_smart");
            var keyword = Map.of("type","keyword");
            var number = Map.of("type","long");
            var fields = Map.of("id", number, "title", text, "summary", text, "content", text,
                "categoryId", number, "categoryName", keyword, "tags", keyword, "authorName", keyword,
                "hotScore", Map.of("type","double"), "publishedAt", Map.of("type","date"));
            client.put().uri("/" + INDEX).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("mappings",Map.of("properties",fields),"aliases",Map.of(ALIAS,Map.of())))
                .retrieve().toBodilessEntity();
        }
        if (!exists("/" + INDEX + "/_alias/" + ALIAS)) {
            client.put().uri("/" + INDEX + "/_alias/" + ALIAS).retrieve().toBodilessEntity();
        }
        initialized = true;
        log.info("Search ready index={} alias={} analyzer=ik_max_word", INDEX, ALIAS);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startup() { reconcile(true); }

    @Scheduled(fixedDelay=300000, initialDelay=300000)
    public void reconcileRecent() { reconcile(!initialized); }

    private void reconcile(boolean all) {
        if (!enabled) return;
        try (var ignored = MDC.putCloseable("requestId", "req_" + UUID.randomUUID().toString().replace("-", "").substring(0,12))) {
            try {
                initialize();
                long cursor = 0;
                while (true) {
                    var ids = mapper.batch(cursor, all);
                    if (ids.isEmpty()) break;
                    for (long id : ids) {
                        sync(id);
                        cursor = id;
                    }
                }
                if (all) client.post().uri("/" + ALIAS + "/_refresh").retrieve().toBodilessEntity();
            } catch (RuntimeException e) {
                initialized = false;
                log.error("Index reconciliation failed, MySQL fallback enabled", e);
            }
        }
    }

    public void sync(long id) {
        if (!enabled) return;
        initialize();
        var row = mapper.published(id);
        String path = "/" + ALIAS + "/_doc/" + id;
        if (row == null) {
            try {
                client.delete().uri(path).retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.NotFound missing) {
                log.debug("Article already absent id={}", id);
            }
            return;
        }
        var doc = new LinkedHashMap<String,Object>();
        doc.put("id", id);
        doc.put("title", row.title());
        doc.put("summary", row.summary());
        doc.put("content", row.content());
        doc.put("categoryId", row.categoryId());
        doc.put("categoryName", row.categoryName());
        doc.put("authorName", row.authorName());
        doc.put("tags", articles.tags(id));
        doc.put("hotScore", row.hotScore());
        doc.put("publishedAt", UserService.utc(row.publishedAt()).toString());
        doc.put("version", row.version());
        try {
            JsonNode previous = client.get().uri(path).retrieve().body(JsonNode.class);
            JsonNode source = previous.path("_source");
            if (source.path("version").asInt(-1) > row.version()) return;
            if (source.path("version").asInt(-1) == row.version()
                    && source.path("hotScore").asDouble() == row.hotScore()
                    && source.path("categoryName").asText().equals(row.categoryName())
                    && source.path("authorName").asText().equals(row.authorName())) return;
        } catch (HttpClientErrorException.NotFound missing) {
            log.debug("Indexing new article id={}", id);
        }
        client.put().uri(path).contentType(MediaType.APPLICATION_JSON).body(doc).retrieve().toBodilessEntity();
    }

    public Results search(Query query) {
        if (!initialized) throw new IllegalStateException("Index not initialized");
        var filters = new ArrayList<Object>();
        if (query.categoryId()!=null) filters.add(Map.of("term",Map.of("categoryId",query.categoryId())));
        if (query.tag()!=null) filters.add(Map.of("term",Map.of("tags",query.tag())));
        var text = Map.of("multi_match",Map.of("query",query.q(),"fields",List.of("title^3","summary^2","content")));
        String sort = switch (query.sort()) {
            case "latest" -> "publishedAt";
            case "hot" -> "hotScore";
            default -> "_score";
        };
        var request = Map.of("from",query.offset(),"size",query.pageSize(),"track_total_hits",true,
            "query",Map.of("bool",Map.of("must",text,"filter",filters)),
            "sort",List.of(Map.of(sort,"desc"),Map.of("id","desc")),
            "highlight",Map.of("encoder","html","number_of_fragments",0,
                "fields",Map.of("title",Map.of(),"summary",Map.of())));
        JsonNode response = client.post().uri("/" + ALIAS + "/_search").contentType(MediaType.APPLICATION_JSON)
            .body(request).retrieve().body(JsonNode.class);
        var hits = response.path("hits");
        long total = hits.path("total").path("value").asLong();
        var items = new ArrayList<Hit>();
        for (var hit : hits.path("hits")) {
            var src = hit.path("_source");
            long id = src.path("id").asLong();
            // Never expose a draft or a stale revision while the queue catches up.
            var row = mapper.published(id);
            if (row == null || row.version() != src.path("version").asInt()) continue;
            var highlight = hit.path("highlight");
            items.add(new Hit(id, row.title(), highlight.path("title").path(0).asText(HtmlUtils.htmlEscape(row.title())),
                highlight.path("summary").path(0).asText(HtmlUtils.htmlEscape(row.summary())),
                row.categoryName(), articles.tags(id), row.hotScore(), UserService.utc(row.publishedAt())));
        }
        return new Results(items,total,query.page(),query.pageSize(),query.offset()+query.pageSize()<total,"elasticsearch");
    }
}
