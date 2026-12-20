package com.techflow.module.user;

import com.techflow.common.api.Result;
import com.techflow.common.util.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {
    private final UserService users;

    public UserController(UserService users) { this.users = users; }

    @GetMapping("/library")
    Result<UserService.Library> library() {
        return Result.ok(users.library(SecurityUtils.getCurrentUserId()));
    }

    @GetMapping
    Result<UserService.Profile> get() { return Result.ok(users.get(SecurityUtils.current().id())); }

    @PutMapping
    Result<UserService.Profile> put(@Valid @RequestBody UserService.Update dto) {
        return Result.ok(users.update(SecurityUtils.current().id(), dto));
    }
}
