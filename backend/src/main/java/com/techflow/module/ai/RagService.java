package com.techflow.module.ai;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import java.util.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class RagService {
    private final ObjectProvider<QdrantVectorStore> stores;
    private final KbMapper mapper;
    private final int topK;

    public RagService(ObjectProvider<QdrantVectorStore> stores, KbMapper mapper,
                      @Value("${techflow.ai.rag-top-k}") int topK) {
        this.stores = stores;
        this.mapper = mapper;
        this.topK = Math.clamp(topK, 1, 5);
    }

    public record Chunk(long documentId, String fileName, int chunkIndex, String text) {}

    public List<Chunk> retrieve(String query, String scope, Integer limit, List<Long> documentIds) {
        long owner = SecurityUtils.getCurrentUserId();
        var b = new FilterExpressionBuilder();
        var visible = b.or(b.eq("scope", "PUBLIC"), b.eq("owner_id", Long.toString(owner)));
        if (scope != null && !scope.equals("ALL")) {
            if (!Set.of("PRIVATE", "PUBLIC").contains(scope)) throw new BizException(ErrorCode.INVALID);
            visible = b.and(visible, b.eq("scope", scope));
        }
        if (documentIds != null && !documentIds.isEmpty()) {
            visible = b.and(visible, b.in("document_id", documentIds.stream().map(String::valueOf).toArray()));
        }
        int size = limit == null ? topK : Math.clamp(limit, 1, topK);
        var request = SearchRequest.builder().query(query).filterExpression(visible.build()).topK(size).build();
        var result = new ArrayList<Chunk>();
        for (Document hit : stores.getObject().similaritySearch(request)) {
            var metadata = hit.getMetadata();
            long id = Long.parseLong(metadata.get("document_id").toString());
            var entry = mapper.get(id);
            if (entry == null || !"READY".equals(entry.parseStatus)) continue;
            if (!"PUBLIC".equals(entry.scope) && entry.ownerId != owner) continue;
            if (documentIds != null && !documentIds.isEmpty() && !documentIds.contains(id)) continue;
            int index = ((Number) metadata.get("chunk_index")).intValue();
            result.add(new Chunk(id, entry.fileName, index, hit.getText()));
        }
        return result;
    }

    void index(List<Document> documents) {
        stores.getObject().add(documents);
    }

    void remove(long id) {
        stores.getObject().delete(new FilterExpressionBuilder().eq("document_id", Long.toString(id)).build());
    }
}
