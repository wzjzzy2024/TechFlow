package com.techflow.config;

import io.qdrant.client.*;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.channel.ChannelOption;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.openai.*;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class SpringAiConfig {
    private OpenAiApi api(String url, String key) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(60000);
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return OpenAiApi.builder().baseUrl(url.replaceFirst("(/v1)?/*$", "")).apiKey(key)
            .restClientBuilder(RestClient.builder().requestFactory(factory))
            .webClientBuilder(WebClient.builder().clientConnector(new JdkClientHttpConnector(http))).build();
    }

    @Bean
    @Lazy
    OpenAiChatModel chatModel(@Value("${spring.ai.openai.base-url}") String url,
                              @Value("${spring.ai.openai.api-key}") String key,
                              @Value("${spring.ai.openai.chat.options.model}") String model,
                              @Value("${spring.ai.openai.chat.options.temperature}") double temperature) {
        return OpenAiChatModel.builder().openAiApi(api(url, key))
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build())
            .defaultOptions(OpenAiChatOptions.builder().model(model).temperature(temperature)
                .internalToolExecutionEnabled(false).build()).build();
    }

    @Bean(destroyMethod="close")
    @Lazy
    QdrantClient qdrant(@Value("${spring.ai.vectorstore.qdrant.host}") String host,
                         @Value("${spring.ai.vectorstore.qdrant.port}") int port,
                         @Value("${spring.ai.vectorstore.qdrant.api-key}") String key) {
        var channel = NettyChannelBuilder.forAddress(host, port).usePlaintext()
            .withOption(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5000).build();
        var builder = QdrantGrpcClient.newBuilder(channel, true).withTimeout(Duration.ofSeconds(60));
        if (!key.isBlank()) builder.withApiKey(key);
        return new QdrantClient(builder.build());
    }

    @Bean
    @Lazy
    QdrantVectorStore vectorStore(QdrantClient client,
            @Value("${spring.ai.vectorstore.qdrant.collection-name}") String collection,
            @Value("${spring.ai.openai.embedding.base-url}") String url,
            @Value("${spring.ai.openai.embedding.api-key}") String key,
            @Value("${spring.ai.openai.embedding.options.model}") String model) {
        var embedding = new OpenAiEmbeddingModel(api(url,key), MetadataMode.NONE,
            OpenAiEmbeddingOptions.builder().model(model).build(), RetryTemplate.builder().maxAttempts(1).build());
        return QdrantVectorStore.builder(client, embedding).collectionName(collection).initializeSchema(true).build();
    }
}
