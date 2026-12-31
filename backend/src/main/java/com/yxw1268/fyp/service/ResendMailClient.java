package com.yxw1268.fyp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Sends transactional email through the Resend HTTP API.
 */
@Service
public class ResendMailClient {

    private static final Logger LOG = LoggerFactory.getLogger(ResendMailClient.class);

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final ObjectMapper objectMapper;

    private final String apiKey;

    private final String from;

    public ResendMailClient(
        ObjectMapper objectMapper,
        @Value("${RESEND_API_KEY:}") String apiKey,
        @Value("${MAIL_FROM:OnyxFit <system@onyx-fit.app>}") String from
    ) {
        this.from = from;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
    }

    public void send(String toEmail, String subject, String htmlContent) {
        send(toEmail, subject, htmlContent, Map.of(), null);
    }

    /**
     * @param headers extra headers of the email itself
     * @param idempotencyKey a second call with the same key within a day sends nothing; null for none
     * @return whether the mail service took it
     */
    public boolean send(String toEmail, String subject, String htmlContent, Map<String, String> headers, String idempotencyKey) {
        try {
            Map<String, Object> body = new HashMap<>(Map.of("from", from, "to", List.of(toEmail), "subject", subject, "html", htmlContent));
            if (!headers.isEmpty()) body.put("headers", headers);
            String jsonBody = objectMapper.writeValueAsString(body);

            HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
            if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                LOG.warn("Resend API returned {}: {}", response.statusCode(), response.body());
                return false;
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("Interrupted while sending email via Resend", e);
        } catch (Exception e) {
            LOG.error("Failed to send email via Resend", e);
        }
        return false;
    }

    /**
     * Send the standard "here is your verification code" email.
     */
    public void sendOtp(String toEmail, String subject, String intro, String code) {
        String content =
            "<html><body>" +
            "<h3>Hello!</h3>" +
            "<p>" + intro + "</p>" +
            "<h1>" + code + "</h1>" +
            "<p>This code will expire in 10 minutes.</p>" +
            "<p>If you did not request this, please ignore this email.</p>" +
            "</body></html>";
        send(toEmail, subject, content);
    }
}
