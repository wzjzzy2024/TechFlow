package com.techflow.module.article;

import com.techflow.common.api.Result;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {
    private final CategoryService categories;

    public CategoryController(CategoryService categories) { this.categories = categories; }

    @GetMapping
    Result<List<CategoryService.Category>> list() { return Result.ok(categories.list()); }
}
