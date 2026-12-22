package io.github.witcheck;

import com.google.gson.*;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

final class Provider {
  final String provider, model, key, billing;
  final int tokens;
  final Config config;
  final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

  Provider(Config c) {
    config = c;
    provider =
        c.choice("generation.provider", "gemini", "openrouter", "openai", "anthropic", "local");
    model =
        provider.equals("gemini")
            ? c.get("generation.model", "gemini-3.5-flash-lite")
            : c.required("generation.model");
    if (!model.matches("[A-Za-z0-9._:/-]+") || model.contains(".."))
      throw new IllegalArgumentException("Invalid model");
    billing = c.required("generation.billing");
    if (!(provider.equals("local")
        ? billing.equals("local")
        : billing.equals("paid")
            || provider.equals("gemini")
                && billing.equals("free")
                && c.enabled("generation.confirm_free_project")))
      throw new IllegalArgumentException("Check billing mode and provider");
    tokens = c.positive("generation.max_output_tokens", 0);
    key =
        provider.equals("local")
            ? ""
            : System.getenv(provider.toUpperCase(Locale.ROOT) + "_API_KEY");
    if (key == null || (!provider.equals("local") && key.isBlank()))
      throw new IllegalArgumentException("Missing API key for " + provider);
  }

  String generate(String prompt, Budget budget, String hash) throws Exception {
    if (billing.equals("paid")) {
      var worst =
          config
              .amount("generation.input_usd_per_million")
              .multiply(
                  BigDecimal.valueOf(
                      prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1024L))
              .add(
                  config
                      .amount("generation.output_usd_per_million")
                      .multiply(BigDecimal.valueOf(tokens)))
              .movePointLeft(6);
      if (worst.compareTo(config.amount("generation.max_cost_per_request_usd")) > 0) return null;
    }
    var request =
        HttpRequest.newBuilder()
            .timeout(Duration.ofSeconds(120))
            .header("Content-Type", "application/json");
    var message = List.of(Map.of("role", "user", "content", prompt));
    Map<String, Object> body =
        new HashMap<>(Map.of("model", model, "messages", message, "max_tokens", tokens));
    switch (provider) {
      case "gemini" -> {
        if (!model.matches("[A-Za-z0-9._-]+"))
          throw new IllegalArgumentException("Invalid Gemini model");
        request
            .uri(
                URI.create(
                    "https://generativelanguage.googleapis.com/v1beta/models/"
                        + model
                        + ":generateContent"))
            .header("x-goog-api-key", key);
        body =
            Map.of(
                "contents",
                List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig",
                Map.of("maxOutputTokens", tokens));
      }
      case "anthropic" ->
          request
              .uri(URI.create("https://api.anthropic.com/v1/messages"))
              .header("x-api-key", key)
              .header("anthropic-version", "2023-06-01");
      case "local" ->
          request.uri(
              URI.create(
                  "http://127.0.0.1:"
                      + config.positive("generation.port", 11434)
                      + "/v1/chat/completions"));
      default -> {
        if (provider.equals("openrouter"))
          body.put(
              "provider",
              Map.of(
                  "max_price",
                  Map.of(
                      "prompt",
                      config.amount("generation.input_usd_per_million"),
                      "completion",
                      config.amount("generation.output_usd_per_million")),
                  "allow_fallbacks",
                  false));
        if (provider.equals("openai")) body.put("max_completion_tokens", body.remove("max_tokens"));
        request
            .uri(
                URI.create(
                    provider.equals("openai")
                        ? "https://api.openai.com/v1/chat/completions"
                        : "https://openrouter.ai/api/v1/chat/completions"))
            .header("Authorization", "Bearer " + key);
      }
    }
    var req = request.POST(HttpRequest.BodyPublishers.ofString(new Gson().toJson(body))).build();
    if (!budget.reserve(hash)) return null;
    var res = client.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200)
      throw new IllegalStateException(provider + " HTTP " + res.statusCode());
    try {
      String answer = text(JsonParser.parseString(res.body()).getAsJsonObject());
      if (answer.isBlank()) throw new IllegalArgumentException("Blank response");
      return answer;
    } catch (RuntimeException e) {
      throw new IllegalStateException(provider + " returned no usable text. Check model, token limit and provider logs.");
    }
  }

  private String text(JsonObject json) {
    if (provider.equals("gemini") || provider.equals("anthropic")) {
      var parts =
          provider.equals("gemini")
              ? json.getAsJsonArray("candidates")
                  .get(0)
                  .getAsJsonObject()
                  .getAsJsonObject("content")
                  .getAsJsonArray("parts")
              : json.getAsJsonArray("content");
      StringBuilder text = new StringBuilder();
      for (var element : parts) {
        var part = element.getAsJsonObject();
        if (!part.has("thought") && part.has("text")) text.append(part.get("text").getAsString());
      }
      return text.toString();
    }
    return json.getAsJsonArray("choices")
        .get(0)
        .getAsJsonObject()
        .getAsJsonObject("message")
        .get("content")
        .getAsString();
  }
}
