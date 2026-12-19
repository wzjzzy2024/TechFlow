package com.techflow.module.notification;

import com.techflow.common.api.*;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.notification.NotificationService.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) { this.service = service; }

    @GetMapping
    Result<PageResult<Notice>> list(@RequestParam(required=false) Integer isRead,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(service.list(SecurityUtils.current().id(), isRead, page, pageSize));
    }

    @GetMapping("/unread-count")
    Result<Unread> unread() { return Result.ok(service.unread(SecurityUtils.current().id())); }

    @PutMapping("/{id}/read")
    Result<Void> read(@PathVariable long id) {
        service.read(SecurityUtils.current().id(), id);
        return Result.ok(null);
    }

    @PutMapping("/read-all")
    Result<Void> readAll() {
        service.readAll(SecurityUtils.current().id());
        return Result.ok(null);
    }
}
