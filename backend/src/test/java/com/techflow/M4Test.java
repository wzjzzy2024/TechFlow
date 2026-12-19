package com.techflow;

import com.techflow.common.util.SecurityUtils;
import com.techflow.module.ai.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class M4Test {
    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void toolsNeverAcceptUserIdentity() {
        var tools = ToolCallbacks.from(new TechFlowTools(null,null,null,null,null,null,null));
        assertThat(tools).hasSize(5);
        for (var tool : tools) {
            assertThat(tool.getToolDefinition().inputSchema()).doesNotContain("userId","user_id");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void privateHitIsRejectedEvenIfVectorStoreReturnsStaleData() {
        var provider = (ObjectProvider<QdrantVectorStore>) mock(ObjectProvider.class);
        var store = mock(QdrantVectorStore.class);
        var mapper = mock(KbMapper.class);
        when(provider.getObject()).thenReturn(store);
        var row = new KbMapper.Entry();
        row.ownerId = 11;
        row.scope = "PRIVATE";
        row.parseStatus = "READY";
        when(mapper.get(7L)).thenReturn(row);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
            new Document("SECRET_ALPHA_2026", Map.of("document_id","7","chunk_index",0))));
        var rag = new RagService(provider,mapper,5);
        login(11);
        assertThat(rag.retrieve("SECRET_ALPHA_2026","ALL",9,null)).hasSize(1);
        login(22);
        assertThat(rag.retrieve("SECRET_ALPHA_2026","ALL",9,null)).isEmpty();
        var request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(store,times(2)).similaritySearch(request.capture());
        var b = new FilterExpressionBuilder();
        assertThat(request.getValue().getFilterExpression()).isEqualTo(
            b.or(b.eq("scope","PUBLIC"),b.eq("owner_id","22")).build());
        assertThat(request.getValue().getTopK()).isEqualTo(5);
    }

    private void login(long id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            new SecurityUtils.Principal(id,false,null), null, List.of()));
    }
}
