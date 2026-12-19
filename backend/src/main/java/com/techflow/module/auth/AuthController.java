package com.techflow.module.auth;

import com.techflow.common.api.Result;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.auth.AuthService.*;
import com.techflow.common.annotation.RateLimit;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping("/register")
    Result<Registration> register(@Valid @RequestBody Register dto) { return Result.ok(auth.register(dto)); }

    @PostMapping("/login")
    @RateLimit(key="ip", limit=20, windowSeconds=60)
    public Result<LoginResult> login(@Valid @RequestBody Login dto) {
        return Result.ok(auth.login(dto));
    }

    @PostMapping("/refresh")
    Result<Tokens> refresh(@Valid @RequestBody Refresh dto) { return Result.ok(auth.refresh(dto.refreshToken())); }

    @PostMapping("/logout")
    Result<Void> logout() {
        auth.logout(SecurityUtils.current().token());
        return Result.ok(null);
    }
}
