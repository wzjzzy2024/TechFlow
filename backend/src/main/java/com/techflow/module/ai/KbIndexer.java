package com.techflow.module.ai;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.FileSystemResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class KbIndexer {
    private static final Logger log = LoggerFactory.getLogger(KbIndexer.class);
    private final KbMapper mapper;
    private final RagService rag;

    public KbIndexer(KbMapper mapper, RagService rag) {
        this.mapper = mapper;
        this.rag = rag;
    }

    @Async
    public void index(KbMapper.Entry entry, Path path, String requestId) {
        try (var ignored = MDC.putCloseable("requestId", requestId)) {
            if (mapper.start(entry.id) == 0) return;
            log.info("document={} status=INDEXING", entry.id);
            try {
                String text = entry.fileType.equals("PDF")
                    ? new TikaDocumentReader(new FileSystemResource(path)).get().stream()
                        .map(Document::getText).collect(Collectors.joining("\n"))
                    : Files.readString(path);
                var chunks = split(entry, text);
                if (chunks.isEmpty()) throw new IllegalArgumentException("Empty document");
                for (int start = 0; start < chunks.size(); start += 16) {
                    rag.index(chunks.subList(start, Math.min(start + 16, chunks.size())));
                }
                mapper.finish(entry.id, "READY", chunks.size(), null);
                log.info("document={} status=READY chunks={}", entry.id, chunks.size());
            } catch (Exception failure) {
                log.error("Indexing failed document={}", entry.id, failure);
                mapper.finish(entry.id, "FAILED", 0, "解析或向量化失败，请检查文件和向量服务");
            }
        }
    }

    private List<Document> split(KbMapper.Entry entry, String text) {
        var splitter = new TokenTextSplitter(600, 200, 0, 100000, true);
        var encoding = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
        var chunks = new ArrayList<Document>();
        for (String section : text.replaceAll("\\n{3,}", "\n\n").split("(?m)(?=^#{1,6} )")) {
            if (section.isBlank()) continue;
            String heading = section.startsWith("#") ? section.lines().findFirst().orElse("") : "";
            String overlap = "";
            for (Document piece : splitter.split(new Document(section))) {
                String content = piece.getText();
                var metadata = Map.<String,Object>of("document_id", entry.id.toString(),
                    "owner_id", Long.toString(entry.ownerId), "scope", entry.scope, "file_name", entry.fileName,
                    "title", entry.fileName, "section", heading, "chunk_index", chunks.size());
                chunks.add(new Document(overlap + content, metadata));
                var tokens = encoding.encodeOrdinary(content);
                var tail = new IntArrayList();
                for (int i = Math.max(0, tokens.size() - 100); i < tokens.size(); i++) tail.add(tokens.get(i));
                overlap = encoding.decode(tail) + "\n";
            }
        }
        return chunks;
    }
}
