package com.howtosay.business.modules.room.infrastructure.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.modules.room.dto.view.RoomView;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public record RoomCache(StringRedisTemplate redis, ObjectMapper json) {
    /** Caller must first verify membership, dissolution and revision against MySQL. */
    public RoomView.Shared readAuthorized(String roomId, int revision, Supplier<RoomView.Shared> load) {
        String key = "hts:room:" + roomId + ":" + revision;
        try {
            String value = redis.opsForValue().get(key);
            if (value != null) {
                var hit = json.readValue(value, RoomView.Shared.class);
                if (hit != null && roomId.equals(hit.roomId()) && hit.revision() == revision) return hit;
            }
        } catch (DataAccessException | JsonProcessingException ignored) {
            return load.get();
        }
        var data = load.get();
        if (roomId.equals(data.roomId()) && data.revision() == revision) {
            try {
                redis.opsForValue().set(key, json.writeValueAsString(data), Duration.ofSeconds(30));
            } catch (DataAccessException | JsonProcessingException ignored) {
                // Cache writes are best effort. The query result still comes from MySQL.
            }
        }
        return data;
    }
}
