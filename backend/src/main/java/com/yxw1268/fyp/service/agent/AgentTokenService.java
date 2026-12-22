package com.yxw1268.fyp.service.agent;

import com.yxw1268.fyp.domain.AgentToken;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.AgentTokenRepository;
import com.yxw1268.fyp.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Personal access tokens for AI assistants. A token is "ofx_" and 40 random base62 characters
 * (about 238 bits), shown once; only its SHA-256 is stored, so a leaked database does not leak
 * working tokens. A token works on the MCP endpoint and nowhere else.
 */
@Service
@Transactional
public class AgentTokenService {

    public static final String PREFIX = "ofx_";
    static final int RANDOM_CHARS = 40;
    static final int MAX_TOKENS = 5;
    static final int MAX_NAME = 40;
    /** Last use is written at most this often, so a busy assistant does not write on every call. */
    static final Duration LAST_USED_GRANULARITY = Duration.ofMinutes(10);

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final SecureRandom RANDOM = new SecureRandom();

    public record TokenView(Long id, String name, String hint, Instant createdAt, Instant lastUsedAt) {}

    /** A new token: the only time its value is ever returned. */
    public record Created(TokenView token, String value) {}

    private final AgentTokenRepository tokenRepository;
    private final UserRepository userRepository;

    public AgentTokenService(AgentTokenRepository tokenRepository, UserRepository userRepository) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<TokenView> list(String login) {
        return tokenRepository.findAllByUserLoginOrderByCreatedAtDesc(login).stream().map(AgentTokenService::view).toList();
    }

    public Created create(String login, String name) {
        String clean = name == null ? "" : name.strip();
        if (clean.isEmpty()) {
            clean = "AI assistant";
        }
        if (clean.length() > MAX_NAME) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The name can be at most " + MAX_NAME + " characters.");
        }
        if (tokenRepository.countByUserLogin(login) >= MAX_TOKENS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "At most " + MAX_TOKENS + " tokens: revoke one you no longer use first.");
        }
        User user = userRepository.findOneByLogin(login).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        StringBuilder value = new StringBuilder(PREFIX);
        for (int i = 0; i < RANDOM_CHARS; i++) {
            value.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        AgentToken t = new AgentToken();
        t.setUser(user);
        t.setName(clean);
        t.setTokenHash(hash(value.toString()));
        t.setHint(value.substring(value.length() - 4));
        t.setCreatedAt(Instant.now());
        tokenRepository.save(t);
        return new Created(view(t), value.toString());
    }

    public boolean revoke(String login, Long id) {
        return tokenRepository
            .findOneByIdAndUserLogin(id, login)
            .map(t -> {
                tokenRepository.delete(t);
                return true;
            })
            .orElse(false);
    }

    /** The login a token belongs to, if it is a live token of an active account. */
    public Optional<String> authenticate(String value) {
        if (value == null || !value.startsWith(PREFIX) || value.length() != PREFIX.length() + RANDOM_CHARS) {
            return Optional.empty();
        }
        return tokenRepository
            .findOneByTokenHash(hash(value))
            .filter(t -> t.getUser().isActivated())
            .map(t -> {
                Instant now = Instant.now();
                if (t.getLastUsedAt() == null || t.getLastUsedAt().isBefore(now.minus(LAST_USED_GRANULARITY))) {
                    t.setLastUsedAt(now);
                    tokenRepository.save(t);
                }
                return t.getUser().getLogin();
            });
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TokenView view(AgentToken t) {
        return new TokenView(t.getId(), t.getName(), t.getHint(), t.getCreatedAt(), t.getLastUsedAt());
    }
}
