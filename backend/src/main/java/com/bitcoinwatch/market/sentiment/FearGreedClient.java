package com.bitcoinwatch.market.sentiment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class FearGreedClient {
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    public FearGreedClient(HttpClient marketDataHttpClient, ObjectMapper json, Clock marketDataClock) {
        this.http = marketDataHttpClient; this.json = json; this.clock = marketDataClock;
    }
    public FearGreedSnapshot fetch() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create("https://api.alternative.me/fng/?limit=366&format=json"))
                .timeout(Duration.ofSeconds(20)).header("User-Agent", "BTC-Watch-2028/0.1").GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
        return parse(response.body(), clock.instant());
    }
    FearGreedSnapshot parse(String body, Instant receivedAt) {
        if (body == null || body.length() > 512_000) throw new IllegalArgumentException("Invalid response size");
        var root = json.readTree(body);
        if (!root.path("metadata").isObject() || !root.path("metadata").has("error")
                || !root.path("metadata").path("error").isNull() || !root.path("data").isArray()
                || root.path("data").size() < 1 || root.path("data").size() > 366)
            throw new IllegalArgumentException("Invalid sentiment response");
        var points = new ArrayList<FearGreedSnapshot.Point>();
        for (var row : root.path("data")) {
            String value = row.path("value").asText(), timestamp = row.path("timestamp").asText();
            if (!value.matches("(?:0|[1-9][0-9]{0,2})") || !timestamp.matches("[0-9]{10}"))
                throw new IllegalArgumentException("Invalid sentiment number");
            points.add(new FearGreedSnapshot.Point(Instant.ofEpochSecond(Long.parseLong(timestamp)),
                    Integer.parseInt(value), row.path("value_classification").asText()));
        }
        return new FearGreedSnapshot(receivedAt, points);
    }
}
