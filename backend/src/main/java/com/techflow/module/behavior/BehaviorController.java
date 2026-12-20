package com.techflow.module.behavior;

import com.techflow.common.api.Result;
import com.techflow.module.article.ArticleService.View;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class BehaviorController {
    private final RecommendService service;

    public BehaviorController(RecommendService service) { this.service = service; }

    @PostMapping("/behaviors")
    public Result<Void> report(@Valid @RequestBody RecommendService.Action input) {
        service.report(input);
        return Result.ok(null);
    }

    @GetMapping("/recommendations/articles")
    public Result<List<View>> recommendations(@RequestParam(defaultValue="10") int limit,
                                              @RequestParam(required=false) Long categoryId) {
        return Result.ok(service.recommend(limit,categoryId));
    }
}
