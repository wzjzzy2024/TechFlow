package com.techflow.module.search;

import com.techflow.common.api.Result;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/search")
public class SearchController {
    private final SearchService service;

    public SearchController(SearchService service) { this.service = service; }

    @GetMapping("/articles")
    Result<SearchService.Results> search(@RequestParam String q, @RequestParam(required=false) Long categoryId,
            @RequestParam(required=false) String tag, @RequestParam(defaultValue="relevance") String sort,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(service.search(q, categoryId, tag, sort, page, pageSize));
    }
}
