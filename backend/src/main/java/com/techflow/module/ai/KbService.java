package com.techflow.module.ai;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.user.UserService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.apache.tika.Tika;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class KbService {
    private static final Logger log = LoggerFactory.getLogger(KbService.class);
    private final KbMapper mapper;
    private final KbIndexer indexer;
    private final RagService rag;
    private final Path root;
    private final long maxSize;

    public KbService(KbMapper mapper, KbIndexer indexer, RagService rag,
                     @Value("${techflow.storage.upload-dir}") String directory,
                     @Value("${techflow.storage.max-upload-mb}") int maxMb) {
        this.mapper = mapper;
        this.indexer = indexer;
        this.rag = rag;
        root = Path.of(directory).toAbsolutePath().normalize();
        maxSize = Math.min(maxMb, 20) * 1024L * 1024;
    }

    public record Uploaded(long documentId, String fileName, String parseStatus) {}
    public record View(long documentId, String fileName, String fileType, long fileSize, String scope,
                       String parseStatus, String errorMsg, int chunkCount, Instant createdAt, boolean deletable) {}

    public Uploaded upload(MultipartFile file, String scope) throws IOException {
        var actor = SecurityUtils.current();
        if (!Set.of("PUBLIC","PRIVATE").contains(scope)) throw new BizException(ErrorCode.INVALID);
        if (scope.equals("PUBLIC") && !actor.admin()) throw new BizException(ErrorCode.FORBIDDEN);
        String name = file.getOriginalFilename();
        if (file.isEmpty() || file.getSize() > maxSize || name == null || name.length() > 255
                || name.contains("/") || name.contains("\\") || name.lastIndexOf('.') < 1
                || name.chars().anyMatch(Character::isISOControl)) throw new BizException(ErrorCode.FILE);
        String type = name.substring(name.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        if (!Set.of("PDF", "MD", "TXT").contains(type)) throw new BizException(ErrorCode.FILE);
        byte[] bytes = file.getBytes();
        String mime = new Tika().detect(bytes);
        if (type.equals("PDF")) {
            if (!"application/pdf".equals(mime)) throw new BizException(ErrorCode.FILE);
        } else {
            if (!Set.of("text/plain", "text/markdown").contains(mime)) throw new BizException(ErrorCode.FILE);
            try {
                StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes));
            } catch (java.nio.charset.CharacterCodingException e) {
                throw new BizException(ErrorCode.FILE, "请上传 UTF-8 编码的文本");
            }
        }
        var entry = new KbMapper.Entry();
        entry.ownerId = scope.equals("PUBLIC") ? 0 : actor.id();
        entry.fileName = name;
        entry.scope = scope;
        entry.fileType = type;
        entry.fileSize = bytes.length;
        entry.storagePath = UUID.randomUUID() + "." + type.toLowerCase(Locale.ROOT);
        Files.createDirectories(root);
        Path path = root.resolve(entry.storagePath);
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW);
        try {
            mapper.insert(entry);
        } catch (RuntimeException failure) {
            Files.deleteIfExists(path);
            throw failure;
        }
        log.info("document={} status=PENDING", entry.id);
        try {
            indexer.index(entry, path, MDC.get("requestId"));
        } catch (RuntimeException failure) {
            mapper.finish(entry.id, "FAILED", 0, "无法提交解析任务");
            throw failure;
        }
        return new Uploaded(entry.id, name, "PENDING");
    }

    public PageResult<View> list(String scope, int page, int size) {
        if (!Set.of("ALL", "PRIVATE", "PUBLIC").contains(scope)) throw new BizException(ErrorCode.INVALID);
        var actor = SecurityUtils.current();
        var rows = mapper.list(actor.id(), scope, PageResult.offset(page,size), size);
        var items = rows.stream().map(row -> new View(row.id, row.fileName, row.fileType, row.fileSize, row.scope,
            row.parseStatus, row.errorMsg, row.chunkCount, UserService.utc(row.createdAt),
            row.ownerId == actor.id() || (actor.admin() && row.scope.equals("PUBLIC")))).toList();
        return PageResult.of(items, page, size, mapper.count(actor.id(), scope));
    }

    public void delete(long id) throws IOException {
        var entry = mapper.get(id);
        var actor = SecurityUtils.current();
        if (entry == null || (entry.ownerId != actor.id() && !(actor.admin() && entry.scope.equals("PUBLIC")))) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        Path path = root.resolve(entry.storagePath).normalize();
        if (!root.equals(path.getParent())) throw new BizException(ErrorCode.FILE);
        if (mapper.deleting(id) != 1) throw new BizException(ErrorCode.DUPLICATE, "正在处理，请稍后重试");
        try {
            rag.remove(id);
            Files.deleteIfExists(path);
            mapper.remove(id);
        } catch (RuntimeException | IOException failure) {
            mapper.finish(id, "FAILED", 0, "删除失败，请重试");
            throw failure;
        }
    }
}
