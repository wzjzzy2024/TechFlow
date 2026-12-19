package com.techflow.module.ai;

import com.techflow.common.api.*;
import com.techflow.module.ai.KbService.*;
import java.io.IOException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/kb/documents")
public class KbController {
    private final KbService service;

    public KbController(KbService service) { this.service = service; }

    @PostMapping(consumes="multipart/form-data")
    public Result<Uploaded> upload(@RequestParam MultipartFile file,
            @RequestParam(defaultValue="PRIVATE") String scope) throws IOException {
        return Result.ok(service.upload(file, scope));
    }

    @GetMapping
    public Result<PageResult<View>> list(@RequestParam(defaultValue="ALL") String scope,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(service.list(scope,page,pageSize));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable long id) throws IOException {
        service.delete(id);
        return Result.ok(null);
    }
}
