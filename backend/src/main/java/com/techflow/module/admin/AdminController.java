package com.techflow.module.admin;

import com.techflow.common.api.*;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.article.CategoryService;
import com.techflow.module.article.CategoryService.*;
import com.techflow.module.user.UserService;
import com.techflow.module.user.UserService.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final UserService users;
    private final CategoryService categories;

    private final OverviewService metrics;

    @GetMapping("/metrics/overview")
    Result<OverviewService.Metrics> overview() { return Result.ok(metrics.overview()); }

    public AdminController(UserService users, CategoryService categories, OverviewService metrics) {
        this.metrics = metrics;
        this.users = users;
        this.categories = categories;
    }

    @GetMapping("/users")
    Result<PageResult<Profile>> list(@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="10") int pageSize) { return Result.ok(users.list(page, pageSize)); }

    @PutMapping("/users/{id}/status")
    Result<Profile> status(@PathVariable long id, @Valid @RequestBody Status dto) {
        return Result.ok(users.status(id, dto.status(), SecurityUtils.current().id()));
    }

    @PostMapping("/categories")
    Result<Category> create(@Valid @RequestBody Input dto) { return Result.ok(categories.create(dto)); }

    @PutMapping("/categories/{id}")
    Result<Category> update(@PathVariable long id, @Valid @RequestBody Input dto) {
        return Result.ok(categories.update(id, dto));
    }
}
