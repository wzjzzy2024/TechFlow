package com.techflow.module.interaction;

import com.techflow.common.api.*;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.interaction.InteractionService.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class InteractionController {
    private final InteractionService interactions;

    public InteractionController(InteractionService interactions) { this.interactions = interactions; }

    @PostMapping("/articles/{id}/like")
    Result<Reaction> like(@PathVariable long id) {
        return Result.ok(interactions.react(id, SecurityUtils.current().id(), true, true));
    }

    @DeleteMapping("/articles/{id}/like")
    Result<Reaction> unlike(@PathVariable long id) {
        return Result.ok(interactions.react(id, SecurityUtils.current().id(), true, false));
    }

    @PostMapping("/articles/{id}/favorite")
    Result<Reaction> favorite(@PathVariable long id) {
        return Result.ok(interactions.react(id, SecurityUtils.current().id(), false, true));
    }

    @DeleteMapping("/articles/{id}/favorite")
    Result<Reaction> unfavorite(@PathVariable long id) {
        return Result.ok(interactions.react(id, SecurityUtils.current().id(), false, false));
    }

    @GetMapping("/articles/{id}/comments")
    Result<PageResult<Reply>> list(@PathVariable long id, @RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(interactions.list(id, page, pageSize));
    }

    @PostMapping("/articles/{id}/comments")
    Result<Reply> post(@PathVariable long id, @Valid @RequestBody Input dto) {
        return Result.ok(interactions.post(id, SecurityUtils.current().id(), dto));
    }

    @DeleteMapping("/comments/{id}")
    Result<Void> delete(@PathVariable long id) {
        interactions.delete(id, SecurityUtils.current());
        return Result.ok(null);
    }
}
