package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.service.AuthPendingService;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 待定票据的 Redis 实现。键即票据本身，值为 JSON；
 * GETDEL 保证一次有效，读走即删，不给重放留窗口。
 */
@Service
@RequiredArgsConstructor
public class AuthPendingServiceImpl implements AuthPendingService {

    private static final String IDENTITY_KEY = "lynvora:auth:pending:identity:";
    private static final String EMAIL_KEY = "lynvora:auth:pending:email:";
    private static final String PHONE_KEY = "lynvora:auth:pending:phone:";

    private final StringRedisTemplate redisTemplate;

    @Override
    public String putIdentity(Identity identity) {
        String ticket = randomKey();
        redisTemplate.opsForValue().set(IDENTITY_KEY + ticket, toJson(identity), TTL);
        return ticket;
    }

    @Override
    public Identity takeIdentity(String ticket) {
        String raw = ticket == null ? null : redisTemplate.opsForValue().getAndDelete(IDENTITY_KEY + ticket);
        return raw == null ? null : fromJson(raw);
    }

    @Override
    public String putEmail(String email) {
        String ticket = randomKey();
        redisTemplate.opsForValue().set(EMAIL_KEY + ticket, email, TTL);
        return ticket;
    }

    @Override
    public String takeEmail(String ticket) {
        return ticket == null ? null : redisTemplate.opsForValue().getAndDelete(EMAIL_KEY + ticket);
    }

    @Override
    public String putPhone(String phone) {
        String ticket = randomKey();
        redisTemplate.opsForValue().set(PHONE_KEY + ticket, phone, TTL);
        return ticket;
    }

    @Override
    public String takePhone(String ticket) {
        return ticket == null ? null : redisTemplate.opsForValue().getAndDelete(PHONE_KEY + ticket);
    }

    /* provider|openId 里不会出现竖线，昵称头像放最前但用 JSON 转义更稳：直接用 JSON */

    private static String toJson(Identity identity) {
        return identity.provider() + "\n" + identity.openId() + "\n"
            + orEmpty(identity.nickname()) + "\n" + orEmpty(identity.avatarUrl());
    }

    private static Identity fromJson(String raw) {
        String[] parts = raw.split("\n", -1);
        if (parts.length < 4) {
            return null;
        }
        String nickname = parts[2].isBlank() ? null : parts[2];
        String avatar = parts[3].isBlank() ? null : parts[3];
        return new Identity(parts[0], parts[1], nickname, avatar);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String randomKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
