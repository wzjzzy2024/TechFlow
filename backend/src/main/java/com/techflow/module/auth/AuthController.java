package com.techflow.module.auth;

import com.techflow.common.api.Result;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.auth.AuthService.*;
import jakarta.servlet.http.HttpServletRequest;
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
    Result<LoginResult> login(@Valid @RequestBody Login dto, HttpServletRequest request) {
        return Result.ok(auth.login(dto, request.getRemoteAddr()));
    }

    @PostMapping("/refresh")
    Result<Tokens> refresh(@Valid @RequestBody Refresh dto) { return Result.ok(auth.refresh(dto.refreshToken())); }

    @PostMapping("/logout")
    Result<Void> logout() {
        auth.logout(SecurityUtils.current().token());
        return Result.ok(null);
    }
}
