package com.chatme.registration.client.hlr;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class HlrClient {

    private final RestClient restClient;
    private final String apiKey;
    private final String apiSecret;
    private final String hlrUrl;
    private final ObjectMapper objectMapper;

    public HlrClient(
            RestClient restClient,
            @Value("${hlr.api-key}") String apiKey,
            @Value("${hlr.api-secret}") String apiSecret,
            @Value("${hlr.url}") String hlrUrl,
            ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.apiKey = apiKey;
        this.apiSecret = apiSecret;
        this.hlrUrl = hlrUrl;
        this.objectMapper = objectMapper;
    }

    public HlrResponse lookup(String phoneNumber) {

        String number = phoneNumber.replaceFirst("^\\+", "");

        JsonNode response = restClient
                .post()
                .uri(hlrUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(buildRequest(phoneNumber))
                .retrieve()
                .body(JsonNode.class);

        return parseResponse(response, number);
    }

    private HlrResponse parseResponse(JsonNode response, String phoneNumber) {
        JsonNode result = response.path("results").path(0);
        if (!result.isObject()) {
            throw new IllegalStateException("Invalid HLR response");
        }

        HlrResponse hlrResponse = objectMapper.treeToValue(response, HlrResponse.class);
        if (!"NONE".equals(hlrResponse.error())) {
            throw new IllegalStateException("HLR lookup failed");
        }

        return hlrResponse;
    }

    private Map<String, Object> buildRequest(String phoneNumber) {
        return Map.of(
                "api_key", apiKey,
                "api_secret", apiSecret,
                "requests",
                        List.of(Map.of(
                                "telephone_number",
                                phoneNumber,
                                "save_to_cache",
                                "NO",
                                "cache_days_global",
                                0,
                                "cache_days_private",
                                0)));
    }
}
