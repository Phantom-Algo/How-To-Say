package com.howtosay.business.infrastructure.client;

import com.howtosay.agent.v1.DecisionServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentConfig {
    public AgentConfig(@Value("${agent.mode}") String mode) {
        if (!mode.equals("grpc") && !mode.equals("stub")) throw new IllegalArgumentException("invalid AGENT_MODE");
    }

    @Bean(destroyMethod = "shutdownNow")
    @ConditionalOnProperty(name = "agent.mode", havingValue = "grpc")
    ManagedChannel agentChannel(@Value("${agent.grpc-target}") String target) {
        if (!target.matches("127\\.0\\.0\\.1:[1-9][0-9]{0,4}")) {
            throw new IllegalArgumentException("AGENT_GRPC_TARGET must use IPv4 loopback");
        }
        int port = Integer.parseInt(target.substring(target.indexOf(':') + 1));
        if (port > 65535) throw new IllegalArgumentException("invalid gRPC port");
        return ManagedChannelBuilder.forAddress("127.0.0.1", port).usePlaintext()
                .disableRetry().maxInboundMessageSize(4 * 1024 * 1024).build();
    }

    @Bean
    @ConditionalOnProperty(name = "agent.mode", havingValue = "grpc")
    DecisionServiceGrpc.DecisionServiceBlockingStub agentStub(ManagedChannel channel,
            @Value("${agent.token}") String token, @Value("${JWT_SECRET}") String jwt,
            @Value("${ANSWER_REUSE_KEY}") String reuse) {
        if (!token.matches("[!-~]+") || token.equals(jwt) || token.equals(reuse)) {
            throw new IllegalArgumentException("configure an independent SERVICE_TOKEN");
        }
        var headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
        return DecisionServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }
}
