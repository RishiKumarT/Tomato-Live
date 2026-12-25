package com.tomatolive.tracking.config;

import com.tomatolive.location.repository.RiderLocationRepository;
import com.tomatolive.tracking.service.OrderChangePublisher;
import com.tomatolive.tracking.service.TrackingHub;
import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
class TrackingRedisConfig {

    @Bean
    RedisMessageListenerContainer trackingMessages(RedisConnectionFactory connections, TrackingHub hub) {
        var executor = new SimpleAsyncTaskExecutor("tracking-");
        executor.setVirtualThreads(true);
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        container.setTaskExecutor(executor);
        MessageListener pings = (message, pattern) -> hub.onPing(text(message.getBody()));
        MessageListener changes = (message, pattern) -> hub.onOrderChange(text(message.getBody()));
        container.addMessageListener(pings, ChannelTopic.of(RiderLocationRepository.PINGS_CHANNEL));
        container.addMessageListener(changes, ChannelTopic.of(OrderChangePublisher.CHANNEL));
        return container;
    }

    private static String text(byte[] body) {
        return new String(body, StandardCharsets.UTF_8);
    }
}
